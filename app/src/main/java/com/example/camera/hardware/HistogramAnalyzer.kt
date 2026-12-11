package com.example.camera.hardware

import androidx.camera.core.ImageProxy
import com.example.camera.model.HistogramData
import kotlin.math.max

/**
 * Fast strided YUV_420_888 histogram sampler for Pro Mode.
 * Computes 48-bin luma + RGB histograms in < 1 ms on a background thread.
 */
object HistogramAnalyzer {
  private const val BINS = 48

  fun analyze(image: ImageProxy): HistogramData {
    val planes = image.planes
    if (planes.size < 3) return HistogramData()

    val yPlane = planes[0]
    val uPlane = planes[1]
    val vPlane = planes[2]

    val yBuffer = yPlane.buffer
    val uBuffer = uPlane.buffer
    val vBuffer = vPlane.buffer

    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    val uvRowStride = uPlane.rowStride
    val uvPixelStride = uPlane.pixelStride

    val width = image.width
    val height = image.height

    val lumaCounts = IntArray(BINS)
    val rCounts = IntArray(BINS)
    val gCounts = IntArray(BINS)
    val bCounts = IntArray(BINS)

    val step = max(4, minOf(width, height) / 48)
    var samples = 0

    var y = 0
    while (y < height) {
      val uvY = y / 2
      var x = 0
      while (x < width) {
        val yIdx = y * yRowStride + x * yPixelStride
        val uvIdx = uvY * uvRowStride + (x / 2) * uvPixelStride

        if (yIdx < yBuffer.limit() && uvIdx < uBuffer.limit() && uvIdx < vBuffer.limit()) {
          val yVal = yBuffer.get(yIdx).toInt() and 0xFF
          val uVal = (uBuffer.get(uvIdx).toInt() and 0xFF) - 128
          val vVal = (vBuffer.get(uvIdx).toInt() and 0xFF) - 128

          val r = (yVal + (1.370705f * vVal)).toInt().coerceIn(0, 255)
          val g = (yVal - (0.337633f * uVal) - (0.698001f * vVal)).toInt().coerceIn(0, 255)
          val b = (yVal + (1.732446f * uVal)).toInt().coerceIn(0, 255)

          lumaCounts[(yVal * (BINS - 1)) / 255]++
          rCounts[(r * (BINS - 1)) / 255]++
          gCounts[(g * (BINS - 1)) / 255]++
          bCounts[(b * (BINS - 1)) / 255]++
          samples++
        }
        x += step
      }
      y += step
    }

    if (samples == 0) return HistogramData()

    val maxLuma = lumaCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
    val maxRgb = maxOf(rCounts.maxOrNull() ?: 1, gCounts.maxOrNull() ?: 1, bCounts.maxOrNull() ?: 1).coerceAtLeast(1)

    return HistogramData(
      lumaBins = lumaCounts.map { (it.toFloat() / maxLuma).coerceIn(0f, 1f) },
      redBins = rCounts.map { (it.toFloat() / maxRgb).coerceIn(0f, 1f) },
      greenBins = gCounts.map { (it.toFloat() / maxRgb).coerceIn(0f, 1f) },
      blueBins = bCounts.map { (it.toFloat() / maxRgb).coerceIn(0f, 1f) },
    )
  }
}
