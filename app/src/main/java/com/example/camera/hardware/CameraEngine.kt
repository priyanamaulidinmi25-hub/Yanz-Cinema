package com.example.camera.hardware

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.RggbChannelVector
import android.net.Uri
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.camera.bokeh.BokehCameraEffect
import com.example.camera.bokeh.BokehSurfaceProcessor
import com.example.camera.bokeh.PortraitCaptureProcessor
import com.example.camera.bokeh.SegmentationProcessor
import com.example.camera.data.MediaRepository
import com.example.camera.livephoto.LivePhotoEncoder
import com.example.camera.livephoto.LivePhotoRingBuffer
import com.example.camera.model.CameraMode
import com.example.camera.model.CameraSettings
import com.example.camera.model.DeviceCapabilities
import com.example.camera.model.FlashModeOption
import com.example.camera.model.HistogramData
import com.example.camera.model.ProControlsState
import com.example.camera.model.ProOutputFormat
import com.example.camera.model.VideoResolutionOption
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Central CameraX + Camera2Interop orchestrator locked to Oppo Find X3 Pro Camera ID 0.
 * Manages clean mode binding/unbinding, Pro manual controls, Portrait/Cinematic GPU bokeh,
 * and Live Photo ring-buffer capture without blocking the main thread.
 */
class CameraEngine(
  private val context: Context,
  private val scope: CoroutineScope,
  private val onCapabilitiesDetected: (DeviceCapabilities) -> Unit,
  private val onHistogramUpdated: (HistogramData) -> Unit,
  private val onMediaSaved: (Uri, String) -> Unit,
  private val onRecordingStateChanged: (Boolean, Long) -> Unit,
  private val onError: (String) -> Unit,
) {
  private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
  private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor()

  val segmentationProcessor = SegmentationProcessor(analysisExecutor)
  val livePhotoRingBuffer = LivePhotoRingBuffer()

  private var cameraProvider: ProcessCameraProvider? = null
  private var boundCamera: Camera? = null
  private var previewUseCase: Preview? = null
  private var imageCapture: ImageCapture? = null
  private var videoCapture: VideoCapture<Recorder>? = null
  private var imageAnalysis: ImageAnalysis? = null
  private var activeBokehProcessor: BokehSurfaceProcessor? = null
  private var activeRecording: Recording? = null

  private var currentCapabilities = DeviceCapabilities()
  private var lastBoundRawMode = false

  fun bindCamera(
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    mode: CameraMode,
    settings: CameraSettings,
    proState: ProControlsState,
    bokehBlurStrength: Float,
  ) {
    val providerFuture = ProcessCameraProvider.getInstance(context)
    providerFuture.addListener(
      {
        try {
          val provider = providerFuture.get()
          cameraProvider = provider
          bindUseCasesInternal(
            provider = provider,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            mode = mode,
            settings = settings,
            proState = proState,
            bokehBlurStrength = bokehBlurStrength,
          )
        } catch (e: Exception) {
          Log.e(TAG, "Failed to get ProcessCameraProvider", e)
          onError("Gagal menginisialisasi kamera: ${e.localizedMessage ?: "error"}")
        }
      },
      ContextCompat.getMainExecutor(context),
    )
  }

  private fun bindUseCasesInternal(
    provider: ProcessCameraProvider,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    mode: CameraMode,
    settings: CameraSettings,
    proState: ProControlsState,
    bokehBlurStrength: Float,
  ) {
    // Stop active recording before switching modes
    if (activeRecording != null) {
      activeRecording?.stop()
      activeRecording = null
      onRecordingStateChanged(false, 0L)
    }

    // Release heavy mode-specific resources when switching
    provider.unbindAll()
    activeBokehProcessor?.release()
    activeBokehProcessor = null
    if (!mode.usesBokehPipeline) {
      segmentationProcessor.clearMask()
    }
    if (mode != CameraMode.LIVE_PHOTO) {
      livePhotoRingBuffer.clear()
    }

    val selector: CameraSelector = OppoCameraSelector.buildMainRearSelector(provider)
    val preview =
      Preview.Builder()
        .apply {
          if (mode == CameraMode.VIDEO || mode == CameraMode.CINEMATIC) {
            setTargetFrameRate(Range(settings.videoFps.fps, settings.videoFps.fps))
          }
        }
        .build()
        .also { it.surfaceProvider = previewView.surfaceProvider }
    previewUseCase = preview

    val groupBuilder = UseCaseGroup.Builder().addUseCase(preview)
    previewView.viewPort?.let { groupBuilder.setViewPort(it) }

    // Configure ImageAnalysis when needed (Pro histogram, Bokeh segmentation, Live Photo buffer)
    val needsAnalysis =
      mode == CameraMode.PORTRAIT ||
        mode == CameraMode.CINEMATIC ||
        mode == CameraMode.LIVE_PHOTO ||
        (mode == CameraMode.PRO && settings.showProHistogram)

    if (needsAnalysis) {
      val targetAnalysisSize =
        when (mode) {
          CameraMode.PORTRAIT, CameraMode.CINEMATIC -> Size(480, 640)
          CameraMode.LIVE_PHOTO -> Size(720, 960)
          else -> Size(320, 240)
        }
      val analysis =
        ImageAnalysis.Builder()
          .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
          .setResolutionSelector(
            ResolutionSelector.Builder()
              .setResolutionStrategy(
                ResolutionStrategy(
                  targetAnalysisSize,
                  ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                )
              )
              .build()
          )
          .build()

      analysis.setAnalyzer(analysisExecutor) { imageProxy ->
        when (mode) {
          CameraMode.PORTRAIT, CameraMode.CINEMATIC -> {
            segmentationProcessor.analyzeFrame(imageProxy)
          }
          CameraMode.LIVE_PHOTO -> {
            try {
              livePhotoRingBuffer.pushFrame(imageProxy)
            } finally {
              imageProxy.close()
            }
          }
          CameraMode.PRO -> {
            try {
              val hist = HistogramAnalyzer.analyze(imageProxy)
              onHistogramUpdated(hist)
            } finally {
              imageProxy.close()
            }
          }
          else -> imageProxy.close()
        }
      }
      imageAnalysis = analysis
      groupBuilder.addUseCase(analysis)
    } else {
      imageAnalysis = null
    }

    // Configure ImageCapture for still modes
    if (!mode.isVideoMode) {
      val photoResSelector =
        ResolutionSelector.Builder()
          .setResolutionStrategy(
            ResolutionStrategy(
              settings.photoResolution.targetSize,
              ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
            )
          )
          .build()

      val wantRaw = mode == CameraMode.PRO && proState.outputFormat == ProOutputFormat.RAW_JPEG
      lastBoundRawMode = wantRaw

      val imgBuilder =
        ImageCapture.Builder()
          .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
          .setJpegQuality(settings.jpegQuality)
          .setResolutionSelector(photoResSelector)
          .setFlashMode(mapFlashMode(settings.flashMode))

      if (wantRaw && currentCapabilities.isRawSupported) {
        imgBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW)
      }

      val ic = imgBuilder.build()
      imageCapture = ic
      groupBuilder.addUseCase(ic)
      videoCapture = null
    } else {
      imageCapture = null
      val quality =
        if (mode == CameraMode.CINEMATIC) {
          Quality.FHD // Cinematic Mode fixed at 1080p30 for sustained thermal & GPU bokeh perf
        } else {
          when (settings.videoResolution) {
            VideoResolutionOption.UHD_4K -> Quality.UHD
            VideoResolutionOption.FHD_1080P -> Quality.FHD
            VideoResolutionOption.HD_720P -> Quality.HD
          }
        }

      val qualitySelector =
        QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD))
      val recorder = Recorder.Builder().setQualitySelector(qualitySelector).build()

      val fps = if (mode == CameraMode.CINEMATIC) 30 else settings.videoFps.fps
      val vc =
        VideoCapture.Builder(recorder)
          .setTargetFrameRate(Range(fps, fps))
          .setVideoStabilizationEnabled(settings.videoStabilization && mode != CameraMode.CINEMATIC)
          .build()

      videoCapture = vc
      groupBuilder.addUseCase(vc)
    }

    // Attach GPU OpenGL Bokeh SurfaceProcessor for Portrait preview & Cinematic 1080p30 recording
    if (mode.usesBokehPipeline) {
      segmentationProcessor.updateBlurStrength(bokehBlurStrength)
      val bokehProc = BokehSurfaceProcessor(segmentationProcessor)
      activeBokehProcessor = bokehProc
      val targets =
        if (mode == CameraMode.CINEMATIC) {
          CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE
        } else {
          CameraEffect.PREVIEW
        }
      val effect =
        BokehCameraEffect(
          targets = targets,
          executor = bokehProc.glExecutor,
          processor = bokehProc,
          errorListener = { err -> Log.e(TAG, "Bokeh effect error", err) },
        )
      groupBuilder.addEffect(effect)
    }

    try {
      val camera = provider.bindToLifecycle(lifecycleOwner, selector, groupBuilder.build())
      boundCamera = camera
      val caps = OppoCameraSelector.inspectCapabilities(camera.cameraInfo)
      currentCapabilities = caps
      onCapabilitiesDetected(caps)

      // Apply Torch if selected
      camera.cameraControl.enableTorch(settings.flashMode == FlashModeOption.TORCH && !mode.isVideoMode)

      // Apply Pro manual controls if in Pro mode
      if (mode == CameraMode.PRO) {
        applyProControls(proState)
      } else {
        resetAutoControls()
      }
    } catch (e: Exception) {
      Log.e(TAG, "UseCaseGroup bind failed", e)
      onError("Konfigurasi kamera tidak didukung pada mode ini: ${e.localizedMessage ?: "error"}")
    }
  }

  fun setZoomRatio(ratio: Float) {
    val cam = boundCamera ?: return
    val clamped = ratio.coerceIn(currentCapabilities.minZoomRatio, currentCapabilities.maxZoomRatio)
    cam.cameraControl.setZoomRatio(clamped)
  }

  fun setExposureCompensationIndex(index: Int) {
    val cam = boundCamera ?: return
    val clamped = index.coerceIn(currentCapabilities.exposureCompensationRange)
    cam.cameraControl.setExposureCompensationIndex(clamped)
  }

  fun updateFlashMode(flashMode: FlashModeOption, isVideoMode: Boolean) {
    imageCapture?.flashMode = mapFlashMode(flashMode)
    boundCamera?.cameraControl?.enableTorch(flashMode == FlashModeOption.TORCH || (isVideoMode && flashMode == FlashModeOption.ON))
  }

  fun tapToFocus(
    previewView: PreviewView,
    x: Float,
    y: Float,
    mode: CameraMode,
  ) {
    val cam = boundCamera ?: return
    val point = previewView.meteringPointFactory.createPoint(x, y)
    val action =
      FocusMeteringAction.Builder(
          point,
          FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
        .setAutoCancelDuration(3, TimeUnit.SECONDS)
        .build()
    cam.cameraControl.startFocusAndMetering(action)

    if (mode.usesBokehPipeline && previewView.width > 0 && previewView.height > 0) {
      segmentationProcessor.onTapRackFocus(x / previewView.width, y / previewView.height)
    }
  }

  fun updateBokehBlur(strength: Float) {
    segmentationProcessor.updateBlurStrength(strength)
  }

  @OptIn(ExperimentalCamera2Interop::class)
  fun applyProControls(proState: ProControlsState) {
    val cam = boundCamera ?: return
    val cam2Control = Camera2CameraControl.from(cam.cameraControl)
    val builder = CaptureRequestOptions.Builder()

    if (proState.isManualExposureActive) {
      builder.setCaptureRequestOption(
        CaptureRequest.CONTROL_AE_MODE,
        CaptureRequest.CONTROL_AE_MODE_OFF,
      )
      builder.setCaptureRequestOption(
        CaptureRequest.SENSOR_SENSITIVITY,
        proState.iso.coerceIn(currentCapabilities.isoRange),
      )
      builder.setCaptureRequestOption(
        CaptureRequest.SENSOR_EXPOSURE_TIME,
        proState.shutterSpeedNs.coerceIn(currentCapabilities.exposureRangeNs),
      )
    } else {
      builder.setCaptureRequestOption(
        CaptureRequest.CONTROL_AE_MODE,
        CaptureRequest.CONTROL_AE_MODE_ON,
      )
      cam.cameraControl.setExposureCompensationIndex(
        proState.evSteps.coerceIn(currentCapabilities.exposureCompensationRange)
      )
    }

    if (!proState.isAutoWb) {
      builder.setCaptureRequestOption(
        CaptureRequest.CONTROL_AWB_MODE,
        CaptureRequest.CONTROL_AWB_MODE_OFF,
      )
      builder.setCaptureRequestOption(
        CaptureRequest.COLOR_CORRECTION_MODE,
        CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX,
      )
      builder.setCaptureRequestOption(
        CaptureRequest.COLOR_CORRECTION_GAINS,
        kelvinToRggbGains(proState.whiteBalanceKelvin),
      )
    } else {
      builder.setCaptureRequestOption(
        CaptureRequest.CONTROL_AWB_MODE,
        CaptureRequest.CONTROL_AWB_MODE_AUTO,
      )
    }

    if (!proState.isAutoFocus) {
      builder.setCaptureRequestOption(
        CaptureRequest.CONTROL_AF_MODE,
        CaptureRequest.CONTROL_AF_MODE_OFF,
      )
      builder.setCaptureRequestOption(
        CaptureRequest.LENS_FOCUS_DISTANCE,
        proState.focusDistanceDiopters.coerceIn(0f, currentCapabilities.minFocusDistanceDiopters),
      )
    } else {
      builder.setCaptureRequestOption(
        CaptureRequest.CONTROL_AF_MODE,
        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
      )
    }

    cam2Control.setCaptureRequestOptions(builder.build())
  }

  @OptIn(ExperimentalCamera2Interop::class)
  private fun resetAutoControls() {
    val cam = boundCamera ?: return
    val cam2Control = Camera2CameraControl.from(cam.cameraControl)
    val builder =
      CaptureRequestOptions.Builder()
        .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        .setCaptureRequestOption(
          CaptureRequest.CONTROL_AWB_MODE,
          CaptureRequest.CONTROL_AWB_MODE_AUTO,
        )
        .setCaptureRequestOption(
          CaptureRequest.CONTROL_AF_MODE,
          CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
        )
    cam2Control.setCaptureRequestOptions(builder.build())
  }

  fun captureStill(
    mode: CameraMode,
    settings: CameraSettings,
    proState: ProControlsState,
    bokehBlurStrength: Float,
  ) {
    val ic = imageCapture ?: return
    val location = MediaRepository.getBestLocationIfPermitted(context, settings.locationTagging)

    when (mode) {
      CameraMode.PORTRAIT -> {
        // Capture in memory, run high-precision AI portrait bokeh on background thread, save JPEG
        ic.takePicture(
          ioExecutor,
          object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
              scope.launch(Dispatchers.Default) {
                try {
                  val bmp = decodeRotatedBitmap(image) ?: return@launch
                  val processed =
                    PortraitCaptureProcessor.applyPortraitBokeh(
                      source = bmp,
                      blurStrength = bokehBlurStrength,
                      segmentationProcessor = segmentationProcessor,
                    )
                  val baos = ByteArrayOutputStream()
                  processed.compress(Bitmap.CompressFormat.JPEG, settings.jpegQuality, baos)
                  if (processed !== bmp) processed.recycle()
                  bmp.recycle()

                  val uri =
                    MediaRepository.saveBytesToMediaStore(
                      context = context,
                      bytes = baos.toByteArray(),
                      prefix = "IMG_PORTRAIT",
                      folder = settings.saveFolder,
                      location = location,
                    )
                  if (uri != null) {
                    withContext(Dispatchers.Main) {
                      onMediaSaved(uri, "Foto Potret AI tersimpan")
                    }
                  }
                } finally {
                  image.close()
                }
              }
            }

            override fun onError(exception: ImageCaptureException) {
              onError("Gagal memotret Potret: ${exception.localizedMessage}")
            }
          },
        )
      }

      CameraMode.LIVE_PHOTO -> {
        // Snapshot 2.5s pre + 2.5s post frames AND capture full-res still
        livePhotoRingBuffer.captureLiveWindow(postDurationMs = 2_500L) { pre, post ->
          // Encode MP4 after post window completes
          scope.launch(Dispatchers.Default) {
            val allFrames = pre + post
            val mp4File = LivePhotoEncoder.encodeFramesToMp4(context, allFrames)
            val mp4Bytes = mp4File?.readBytes()
            mp4File?.delete()

            // Wait/capture still JPEG via callback stored or direct capture
            ic.takePicture(
              ioExecutor,
              object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                  scope.launch(Dispatchers.IO) {
                    try {
                      val buffer = image.planes[0].buffer
                      val jpegBytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
                      val finalBytes =
                        if (mp4Bytes != null && mp4Bytes.isNotEmpty()) {
                          LivePhotoEncoder.buildMotionPhotoBytes(jpegBytes, mp4Bytes)
                        } else {
                          jpegBytes
                        }
                      val uri =
                        MediaRepository.saveBytesToMediaStore(
                          context = context,
                          bytes = finalBytes,
                          prefix = "IMG_LIVE",
                          folder = settings.saveFolder,
                          location = location,
                        )
                      if (uri != null) {
                        withContext(Dispatchers.Main) {
                          onMediaSaved(uri, "Live Photo (Motion Photo) tersimpan")
                        }
                      }
                    } finally {
                      image.close()
                    }
                  }
                }

                override fun onError(exception: ImageCaptureException) {
                  onError("Gagal mengambil Live Photo: ${exception.localizedMessage}")
                }
              },
            )
          }
        }
      }

      CameraMode.PRO -> {
        val wantRaw = proState.outputFormat == ProOutputFormat.RAW_JPEG && currentCapabilities.isRawSupported
        if (wantRaw) {
          val rawValues =
            MediaRepository.buildPhotoContentValues(
              prefix = "RAW_PRO",
              folder = settings.saveFolder,
              mimeType = "image/x-adobe-dng",
              extension = "dng",
            )
          val rawOpts =
            ImageCapture.OutputFileOptions.Builder(
                context.contentResolver,
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                rawValues,
              )
              .build()
          ic.takePicture(
            rawOpts,
            ioExecutor,
            object : ImageCapture.OnImageSavedCallback {
              override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                outputFileResults.savedUri?.let { uri ->
                  onMediaSaved(uri, "RAW DNG tersimpan")
                }
              }

              override fun onError(exception: ImageCaptureException) {
                onError("Gagal menyimpan RAW DNG: ${exception.localizedMessage}")
              }
            },
          )
        } else {
          saveStandardJpeg(ic, settings, location, prefix = "IMG_PRO", label = "Foto Pro tersimpan")
        }
      }

      else -> {
        saveStandardJpeg(ic, settings, location, prefix = "IMG_XZ", label = "Foto tersimpan")
      }
    }
  }

  private fun saveStandardJpeg(
    ic: ImageCapture,
    settings: CameraSettings,
    location: android.location.Location?,
    prefix: String,
    label: String,
  ) {
    val values = MediaRepository.buildPhotoContentValues(prefix, settings.saveFolder)
    val metadata = ImageCapture.Metadata().apply { this.location = location }
    val options =
      ImageCapture.OutputFileOptions.Builder(
          context.contentResolver,
          android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
          values,
        )
        .setMetadata(metadata)
        .build()

    ic.takePicture(
      options,
      ioExecutor,
      object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
          outputFileResults.savedUri?.let { uri ->
            scope.launch {
              MediaRepository.attachLocationExifIfPossible(context, uri, location)
              withContext(Dispatchers.Main) { onMediaSaved(uri, label) }
            }
          }
        }

        override fun onError(exception: ImageCaptureException) {
          onError("Gagal menyimpan foto: ${exception.localizedMessage}")
        }
      },
    )
  }

  @SuppressLint("MissingPermission")
  fun toggleVideoRecording(
    mode: CameraMode,
    settings: CameraSettings,
    hasAudioPermission: Boolean,
  ) {
    val existing = activeRecording
    if (existing != null) {
      existing.stop()
      activeRecording = null
      return
    }

    val vc = videoCapture ?: return
    val prefix = if (mode == CameraMode.CINEMATIC) "VID_CINEMA" else "VID_XZ"
    val contentValues = MediaRepository.buildVideoContentValues(prefix, settings.saveFolder)
    val mediaStoreOutput =
      MediaStoreOutputOptions.Builder(
          context.contentResolver,
          android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        )
        .setContentValues(contentValues)
        .build()

    var pending = vc.output.prepareRecording(context, mediaStoreOutput)
    if (hasAudioPermission) {
      pending = pending.withAudioEnabled()
    }

    activeRecording =
      pending.start(ContextCompat.getMainExecutor(context)) { event ->
        when (event) {
          is VideoRecordEvent.Start -> onRecordingStateChanged(true, 0L)
          is VideoRecordEvent.Status -> {
            val sec = event.recordingStats.recordedDurationNanos / 1_000_000_000L
            onRecordingStateChanged(true, sec)
          }
          is VideoRecordEvent.Finalize -> {
            activeRecording = null
            onRecordingStateChanged(false, 0L)
            if (!event.hasError()) {
              val uri = event.outputResults.outputUri
              val msg =
                if (mode == CameraMode.CINEMATIC) "Video Sinematik 1080p30 tersimpan"
                else "Video tersimpan"
              onMediaSaved(uri, msg)
            } else {
              onError("Rekaman video berhenti: error ${event.error}")
            }
          }
        }
      }
  }

  fun release() {
    activeRecording?.stop()
    activeRecording = null
    cameraProvider?.unbindAll()
    activeBokehProcessor?.release()
    activeBokehProcessor = null
    segmentationProcessor.close()
    livePhotoRingBuffer.clear()
    analysisExecutor.shutdown()
    ioExecutor.shutdown()
  }

  private fun mapFlashMode(option: FlashModeOption): Int =
    when (option) {
      FlashModeOption.OFF -> ImageCapture.FLASH_MODE_OFF
      FlashModeOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
      FlashModeOption.ON, FlashModeOption.TORCH -> ImageCapture.FLASH_MODE_ON
    }

  private fun decodeRotatedBitmap(image: ImageProxy): Bitmap? {
    val buffer = image.planes[0].buffer
    val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val rot = image.imageInfo.rotationDegrees
    if (rot == 0) return raw
    val matrix = Matrix().apply { postRotate(rot.toFloat()) }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also { raw.recycle() }
  }

  private fun kelvinToRggbGains(kelvin: Int): RggbChannelVector {
    // Approximate Tanner Helland white-balance gain mapping for Camera2 COLOR_CORRECTION_GAINS
    val temp = (kelvin / 100.0).coerceIn(20.0, 100.0)
    val r: Float
    val g: Float
    val b: Float

    if (temp <= 66.0) {
      r = 1.0f
      g = ((99.4708 * kotlin.math.ln(temp) - 161.1196) / 255.0).toFloat().coerceIn(0.4f, 1.4f)
      b =
        if (temp <= 19.0) 0.4f
        else ((138.5177 * kotlin.math.ln(temp - 10.0) - 305.0448) / 255.0).toFloat().coerceIn(0.3f, 1.4f)
    } else {
      r = ((329.6987 * (temp - 60.0).pow(-0.1332)) / 255.0).toFloat().coerceIn(0.4f, 1.4f)
      g = ((288.1221 * (temp - 60.0).pow(-0.0755)) / 255.0).toFloat().coerceIn(0.4f, 1.4f)
      b = 1.0f
    }

    // Normalize relative to green and boost warm/cool balance naturally
    val redGain = (1.8f / r.coerceAtLeast(0.4f)).coerceIn(1.0f, 3.2f)
    val blueGain = (1.8f / b.coerceAtLeast(0.4f)).coerceIn(1.0f, 3.2f)
    return RggbChannelVector(redGain, 1.0f, 1.0f, blueGain)
  }

  companion object {
    private const val TAG = "CameraEngine"
  }
}
