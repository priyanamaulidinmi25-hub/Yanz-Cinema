package com.example.camera.livephoto

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BufferedVideoFrame(
  val jpegBytes: ByteArray,
  val width: Int,
  val height: Int,
  val rotationDegrees: Int,
  val timestampMs: Long,
)

/**
 * Bounded circular buffer holding the last ~2.5 seconds of frames in Live Photo mode.
 * Rate-limited to ~20 fps (~50ms interval) and JPEG-compressed on the background analyzer thread
 * to keep memory footprint under ~10 MB and avoid preview frame drops.
 */
class LivePhotoRingBuffer(
  private val preCaptureWindowMs: Long = 2_500L,
  private val minFrameIntervalMs: Long = 50L,
  private val maxFrames: Int = 55,
) {
  private val lock = Any()
  private val frames = ArrayDeque<BufferedVideoFrame>()
  private var lastPushMs = 0L

  private var postCaptureActive = false
  private var postCaptureFrames = mutableListOf<BufferedVideoFrame>()
  private var postCaptureEndMs = 0L
  private var onPostCaptureComplete: ((List<BufferedVideoFrame>) -> Unit)? = null

  private val _bufferedSeconds = MutableStateFlow(0f)
  val bufferedSeconds: StateFlow<Float> = _bufferedSeconds.asStateFlow()

  fun pushFrame(image: ImageProxy) {
    val nowMs = SystemClock.uptimeMillis()
    if (nowMs - lastPushMs < minFrameIntervalMs) {
      return
    }
    lastPushMs = nowMs

    val jpegBytes = yuv420ToJpeg(image, quality = 76) ?: return
    val frame =
      BufferedVideoFrame(
        jpegBytes = jpegBytes,
        width = image.width,
        height = image.height,
        rotationDegrees = image.imageInfo.rotationDegrees,
        timestampMs = nowMs,
      )

    var callbackToInvoke: ((List<BufferedVideoFrame>) -> Unit)? = null
    var capturedList: List<BufferedVideoFrame>? = null

    synchronized(lock) {
      frames.addLast(frame)
      val cutoff = nowMs - preCaptureWindowMs
      while (frames.size > maxFrames || (frames.isNotEmpty() && frames.first().timestampMs < cutoff)) {
        frames.removeFirst()
      }

      val spanMs =
        if (frames.size >= 2) (frames.last().timestampMs - frames.first().timestampMs).coerceAtLeast(0L)
        else 0L
      _bufferedSeconds.value = (spanMs / 1000f).coerceIn(0f, 2.5f)

      if (postCaptureActive) {
        postCaptureFrames.add(frame)
        if (nowMs >= postCaptureEndMs) {
          postCaptureActive = false
          capturedList = postCaptureFrames.toList()
          postCaptureFrames.clear()
          callbackToInvoke = onPostCaptureComplete
          onPostCaptureComplete = null
        }
      }
    }

    if (callbackToInvoke != null && capturedList != null) {
      callbackToInvoke?.invoke(capturedList!!)
    }
  }

  /**
   * Snapshots the pre-capture ~2.5s buffer and registers a callback for when the ~2.5s post-capture
   * frames finish arriving.
   */
  fun captureLiveWindow(
    postDurationMs: Long = 2_500L,
    onReady: (preFrames: List<BufferedVideoFrame>, postFrames: List<BufferedVideoFrame>) -> Unit,
  ) {
    val preSnapshot: List<BufferedVideoFrame>
    synchronized(lock) {
      preSnapshot = frames.toList()
      postCaptureFrames.clear()
      postCaptureActive = true
      postCaptureEndMs = SystemClock.uptimeMillis() + postDurationMs
      onPostCaptureComplete = { post ->
        onReady(preSnapshot, post)
      }
    }
  }

  fun clear() {
    synchronized(lock) {
      frames.clear()
      postCaptureFrames.clear()
      postCaptureActive = false
      onPostCaptureComplete = null
      _bufferedSeconds.value = 0f
    }
  }

  private fun yuv420ToJpeg(image: ImageProxy, quality: Int): ByteArray? {
    val planes = image.planes
    if (planes.size < 3) return null
    val w = image.width
    val h = image.height
    val nv21 = ByteArray(w * h * 3 / 2)

    val yBuf = planes[0].buffer
    val uBuf = planes[1].buffer
    val vBuf = planes[2].buffer

    val yRowStride = planes[0].rowStride
    val yPixelStride = planes[0].pixelStride
    var pos = 0
    if (yPixelStride == 1 && yRowStride == w) {
      yBuf.rewind()
      yBuf.get(nv21, 0, w * h)
      pos = w * h
    } else {
      for (row in 0 until h) {
        val rowStart = row * yRowStride
        for (col in 0 until w) {
          nv21[pos++] = yBuf.get(rowStart + col * yPixelStride)
        }
      }
    }

    val uvRowStride = planes[1].rowStride
    val uvPixelStride = planes[1].pixelStride
    val uvHeight = h / 2
    val uvWidth = w / 2
    for (row in 0 until uvHeight) {
      val rowStart = row * uvRowStride
      for (col in 0 until uvWidth) {
        val idx = rowStart + col * uvPixelStride
        // NV21 expects V then U
        nv21[pos++] = vBuf.get(idx)
        nv21[pos++] = uBuf.get(idx)
      }
    }

    val out = ByteArrayOutputStream()
    val yuv = YuvImage(nv21, ImageFormat.NV21, w, h, null)
    yuv.compressToJpeg(Rect(0, 0, w, h), quality, out)
    return out.toByteArray()
  }
}
