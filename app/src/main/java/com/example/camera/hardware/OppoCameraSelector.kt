package com.example.camera.hardware

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import com.example.camera.model.DeviceCapabilities

object OppoCameraSelector {
  const val TARGET_CAMERA_ID = "0"

  /**
   * Selects strictly Camera ID "0" (primary rear 50MP IMX766 lens on Oppo Find X3 Pro CPH2173).
   * Falls back to default rear camera only if ID "0" does not exist (e.g. generic emulator).
   */
  @OptIn(ExperimentalCamera2Interop::class)
  fun buildMainRearSelector(cameraProvider: ProcessCameraProvider): CameraSelector {
    val hasCamera0 =
      cameraProvider.availableCameraInfos.any { info ->
        runCatching { Camera2CameraInfo.from(info).cameraId == TARGET_CAMERA_ID }.getOrDefault(false)
      }

    return if (hasCamera0) {
      CameraSelector.Builder()
        .addCameraFilter { cameraInfos ->
          cameraInfos.filter { info ->
            runCatching { Camera2CameraInfo.from(info).cameraId == TARGET_CAMERA_ID }
              .getOrDefault(false)
          }
        }
        .build()
    } else {
      CameraSelector.DEFAULT_BACK_CAMERA
    }
  }

  @OptIn(ExperimentalCamera2Interop::class)
  fun inspectCapabilities(cameraInfo: CameraInfo): DeviceCapabilities {
    val cam2Info = Camera2CameraInfo.from(cameraInfo)
    val cameraId = cam2Info.cameraId

    val hwLevel = cam2Info.getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
    val hwLevelLabel =
      when (hwLevel) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        else -> "EXTERNAL"
      }

    val capabilities =
      cam2Info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        ?: IntArray(0)
    val hasRaw =
      capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
    val hasDepth =
      capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT)

    val isoRangeRaw =
      cam2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
    val isoRange =
      if (isoRangeRaw != null) isoRangeRaw.lower..isoRangeRaw.upper else 50..6400

    val expRangeRaw =
      cam2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
    val expRange =
      if (expRangeRaw != null) expRangeRaw.lower..expRangeRaw.upper
      else 20_000L..4_000_000_000L

    val minFocusDiopters =
      cam2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
        ?: 10f

    val stabModes =
      cam2Info.getCameraCharacteristic(
        CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
      ) ?: IntArray(0)
    val hasVideoStab =
      stabModes.any {
        it == CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON ||
          it == CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
      }

    val streamMap =
      cam2Info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
    val maxJpegSize =
      streamMap?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width * it.height }
    val maxMp =
      if (maxJpegSize != null) {
        val mp = (maxJpegSize.width.toLong() * maxJpegSize.height.toLong()) / 1_000_000.0
        String.format("%.1fMP (%dx%d)", mp, maxJpegSize.width, maxJpegSize.height)
      } else {
        "12.5MP (50MP Binned)"
      }

    val videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)
    val supportedQualities = videoCapabilities.getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
    val supports4k = supportedQualities.contains(Quality.UHD)
    val supports1080p = supportedQualities.contains(Quality.FHD)

    val zoomState = cameraInfo.zoomState.value
    val minZoom = zoomState?.minZoomRatio ?: 1.0f
    val maxZoom = (zoomState?.maxZoomRatio ?: 10.0f).coerceAtMost(10.0f)

    val exposureState = cameraInfo.exposureState
    val expCompRange =
      if (exposureState.isExposureCompensationSupported) {
        exposureState.exposureCompensationRange.lower..exposureState.exposureCompensationRange.upper
      } else {
        -12..12
      }
    val expStep =
      if (exposureState.isExposureCompensationSupported) {
        exposureState.exposureCompensationStep.toFloat()
      } else {
        0.25f
      }

    val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    return DeviceCapabilities(
      cameraId = cameraId,
      hardwareLevelLabel = hwLevelLabel,
      modelName = deviceLabel.ifBlank { "Oppo Find X3 Pro (CPH2173)" },
      hasDepthSensor = hasDepth,
      isRawSupported = hasRaw,
      isVideoStabilizationSupported = hasVideoStab,
      maxZoomRatio = maxZoom,
      minZoomRatio = minZoom,
      isoRange = isoRange,
      exposureRangeNs = expRange,
      minFocusDistanceDiopters = minFocusDiopters.coerceAtLeast(1f),
      exposureCompensationRange = expCompRange,
      exposureStepEv = expStep,
      maxPhotoMpLabel = maxMp,
      supports4k30 = supports4k,
      supports1080p60 = supports1080p,
    )
  }
}
