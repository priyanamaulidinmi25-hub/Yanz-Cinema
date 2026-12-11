package com.example.camera.bokeh

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.suspendCancellableCoroutine

data class SegmentationMaskData(
  val width: Int,
  val height: Int,
  val alphaData: ByteArray, // 0..255 alpha per pixel, already rotated upright
  val hasSubject: Boolean,
  val version: Long,
)

data class RackFocusConfig(
  val focusX: Float = 0.5f,
  val focusY: Float = 0.45f,
  val focusBackground: Boolean = false,
  val blurStrength: Float = 0.65f, // 0f..1f
  val updatedAtMs: Long = SystemClock.uptimeMillis(),
)

/**
 * Runs bundled on-device ML Kit Selfie Segmentation on downscaled frames in a background executor.
 * Never blocks CameraX preview; drops incoming analysis frames if a previous frame is still running.
 */
class SegmentationProcessor(private val backgroundExecutor: Executor) {
  private val streamSegmenter: Segmenter =
    Segmentation.getClient(
      SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
        .enableRawSizeMask()
        .build()
    )

  private val stillSegmenter: Segmenter =
    Segmentation.getClient(
      SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
        .enableRawSizeMask()
        .build()
    )

  private val isProcessing = AtomicBoolean(false)
  private val versionCounter = AtomicLong(0L)

  val latestMask = AtomicReference<SegmentationMaskData?>(null)
  val rackFocusConfig = AtomicReference(RackFocusConfig())

  fun updateBlurStrength(strength: Float) {
    val current = rackFocusConfig.get()
    rackFocusConfig.set(current.copy(blurStrength = strength.coerceIn(0f, 1f)))
  }

  /**
   * Tap-to-rack-focus: inspects latest mask at normalized (x, y) to decide whether user focused
   * on the foreground subject or the background, then triggers smooth shader rack transition.
   */
  fun onTapRackFocus(normX: Float, normY: Float) {
    val clampedX = normX.coerceIn(0f, 1f)
    val clampedY = normY.coerceIn(0f, 1f)
    val mask = latestMask.get()
    val focusBg =
      if (mask != null && mask.hasSubject && mask.width > 0 && mask.height > 0) {
        val mx = (clampedX * (mask.width - 1)).toInt().coerceIn(0, mask.width - 1)
        val my = (clampedY * (mask.height - 1)).toInt().coerceIn(0, mask.height - 1)
        val alpha = (mask.alphaData[my * mask.width + mx].toInt() and 0xFF) / 255f
        alpha < 0.35f
      } else {
        false
      }

    val current = rackFocusConfig.get()
    rackFocusConfig.set(
      current.copy(
        focusX = clampedX,
        focusY = clampedY,
        focusBackground = focusBg,
        updatedAtMs = SystemClock.uptimeMillis(),
      )
    )
  }

  @OptIn(ExperimentalGetImage::class)
  fun analyzeFrame(imageProxy: ImageProxy) {
    if (!isProcessing.compareAndSet(false, true)) {
      imageProxy.close()
      return
    }
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
      isProcessing.set(false)
      imageProxy.close()
      return
    }

    val rotation = imageProxy.imageInfo.rotationDegrees
    val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

    streamSegmenter
      .process(inputImage)
      .addOnSuccessListener(backgroundExecutor) { mask ->
        val rawW = mask.width
        val rawH = mask.height
        val buffer = mask.buffer
        buffer.rewind()

        val rawFloats = FloatArray(rawW * rawH)
        for (i in rawFloats.indices) {
          rawFloats[i] = buffer.float
        }

        val (rotW, rotH, rotated) = rotateAndFeatherMask(rawFloats, rawW, rawH, rotation)
        var fgPixels = 0
        for (b in rotated) {
          if ((b.toInt() and 0xFF) > 128) fgPixels++
        }
        val hasSubject = fgPixels > (rotated.size * 0.02f)

        latestMask.set(
          SegmentationMaskData(
            width = rotW,
            height = rotH,
            alphaData = rotated,
            hasSubject = hasSubject,
            version = versionCounter.incrementAndGet(),
          )
        )
      }
      .addOnFailureListener { e ->
        Log.w(TAG, "Stream segmentation error", e)
      }
      .addOnCompleteListener {
        isProcessing.set(false)
        imageProxy.close()
      }
  }

  suspend fun segmentStillBitmap(bitmap: Bitmap): Pair<Int, IntArray>? =
    suspendCancellableCoroutine { cont ->
      val input = InputImage.fromBitmap(bitmap, 0)
      stillSegmenter
        .process(input)
        .addOnSuccessListener(backgroundExecutor) { mask ->
          val w = mask.width
          val h = mask.height
          val buf: ByteBuffer = mask.buffer
          buf.rewind()
          val alpha = IntArray(w * h)
          for (i in alpha.indices) {
            alpha[i] = (buf.float.coerceIn(0f, 1f) * 255f).toInt()
          }
          // Soft edge feathering for hair and contours
          val feathered = featherIntMask(alpha, w, h)
          if (cont.isActive) cont.resume(w to feathered)
        }
        .addOnFailureListener { e ->
          Log.w(TAG, "Still segmentation error", e)
          if (cont.isActive) cont.resume(null)
        }
    }

  fun clearMask() {
    latestMask.set(null)
  }

  fun close() {
    runCatching { streamSegmenter.close() }
    runCatching { stillSegmenter.close() }
  }

  private fun rotateAndFeatherMask(
    src: FloatArray,
    w: Int,
    h: Int,
    rotationDegrees: Int,
  ): Triple<Int, Int, ByteArray> {
    // ML Kit raw mask matches buffer orientation; rotate to match upright display UV
    val outW: Int
    val outH: Int
    val rotatedFloats: FloatArray

    when (rotationDegrees) {
      90 -> {
        outW = h
        outH = w
        rotatedFloats = FloatArray(outW * outH)
        for (y in 0 until h) {
          for (x in 0 until w) {
            val nx = h - 1 - y
            val ny = x
            rotatedFloats[ny * outW + nx] = src[y * w + x]
          }
        }
      }
      180 -> {
        outW = w
        outH = h
        rotatedFloats = FloatArray(outW * outH)
        for (y in 0 until h) {
          for (x in 0 until w) {
            val nx = w - 1 - x
            val ny = h - 1 - y
            rotatedFloats[ny * outW + nx] = src[y * w + x]
          }
        }
      }
      270 -> {
        outW = h
        outH = w
        rotatedFloats = FloatArray(outW * outH)
        for (y in 0 until h) {
          for (x in 0 until w) {
            val nx = y
            val ny = w - 1 - x
            rotatedFloats[ny * outW + nx] = src[y * w + x]
          }
        }
      }
      else -> {
        outW = w
        outH = h
        rotatedFloats = src
      }
    }

    // 3x3 edge-preserving feather pass for smooth hair & shoulder contours
    val bytes = ByteArray(outW * outH)
    for (y in 0 until outH) {
      for (x in 0 until outW) {
        val center = rotatedFloats[y * outW + x]
        var sum = center * 2f
        var weight = 2f
        for (dy in -1..1) {
          val yy = (y + dy).coerceIn(0, outH - 1)
          for (dx in -1..1) {
            if (dx == 0 && dy == 0) continue
            val xx = (x + dx).coerceIn(0, outW - 1)
            val neighbor = rotatedFloats[yy * outW + xx]
            val edgeWeight = if (abs(neighbor - center) < 0.35f) 1.0f else 0.35f
            sum += neighbor * edgeWeight
            weight += edgeWeight
          }
        }
        val smoothed = (sum / weight).coerceIn(0f, 1f)
        bytes[y * outW + x] = (smoothed * 255f).toInt().toByte()
      }
    }
    return Triple(outW, outH, bytes)
  }

  private fun featherIntMask(src: IntArray, w: Int, h: Int): IntArray {
    val out = IntArray(w * h)
    for (y in 0 until h) {
      for (x in 0 until w) {
        val c = src[y * w + x]
        var sum = c * 3
        var count = 3
        for (dy in -1..1) {
          val yy = (y + dy).coerceIn(0, h - 1)
          for (dx in -1..1) {
            if (dx == 0 && dy == 0) continue
            val xx = (x + dx).coerceIn(0, w - 1)
            val n = src[yy * w + xx]
            val wgt = if (abs(n - c) < 90) 2 else 1
            sum += n * wgt
            count += wgt
          }
        }
        out[y * w + x] = (sum / count).coerceIn(0, 255)
      }
    }
    return out
  }

  companion object {
    private const val TAG = "SegmentationProcessor"
  }
}
