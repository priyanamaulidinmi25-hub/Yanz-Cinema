package com.example.camera.bokeh

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * High-precision Portrait post-capture processor.
 * Runs ML Kit SINGLE_IMAGE_MODE segmentation on background threads, blurs the background using a
 * multi-pass stack blur for smooth bokeh, and composites sharp hair/contour edges cleanly.
 */
object PortraitCaptureProcessor {

  suspend fun applyPortraitBokeh(
    source: Bitmap,
    blurStrength: Float,
    segmentationProcessor: SegmentationProcessor,
  ): Bitmap =
    withContext(Dispatchers.Default) {
      if (blurStrength <= 0.05f) return@withContext source

      // Downscale analysis input to max 720px for rapid high-precision ML Kit segmentation
      val scaleFactor = min(1f, 720f / max(source.width, source.height))
      val segInput =
        if (scaleFactor < 0.99f) {
          Bitmap.createScaledBitmap(
            source,
            (source.width * scaleFactor).toInt().coerceAtLeast(1),
            (source.height * scaleFactor).toInt().coerceAtLeast(1),
            true,
          )
        } else {
          source
        }

      val maskResult = segmentationProcessor.segmentStillBitmap(segInput)
      if (segInput !== source) segInput.recycle()

      if (maskResult == null) return@withContext source
      val (maskW, maskAlpha) = maskResult
      val maskH = maskAlpha.size / maskW.coerceAtLeast(1)
      if (maskW <= 0 || maskH <= 0) return@withContext source

      // Create downscaled background copy for creamy bokeh blur
      val bgScale = 0.25f
      val bgW = (source.width * bgScale).toInt().coerceAtLeast(8)
      val bgH = (source.height * bgScale).toInt().coerceAtLeast(8)
      val smallBg = Bitmap.createScaledBitmap(source, bgW, bgH, true)
      val radius = (6 + (blurStrength * 26f)).toInt().coerceIn(4, 34)
      fastStackBlur(smallBg, radius)

      val blurredFull = Bitmap.createScaledBitmap(smallBg, source.width, source.height, true)
      smallBg.recycle()

      // Build alpha mask bitmap (ALPHA_8 or ARGB_8888) and upscale smoothly for hair/contours
      val maskPixels = IntArray(maskW * maskH)
      for (i in maskPixels.indices) {
        val a = maskAlpha[i].coerceIn(0, 255)
        maskPixels[i] = (a shl 24) or 0x00FFFFFF
      }
      val smallMaskBmp = Bitmap.createBitmap(maskPixels, maskW, maskH, Bitmap.Config.ARGB_8888)
      val fullMaskBmp =
        Bitmap.createScaledBitmap(smallMaskBmp, source.width, source.height, true)
      smallMaskBmp.recycle()

      // Composite: foreground masked by alpha over blurred background
      val fgLayer =
        Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
      val fgCanvas = Canvas(fgLayer)
      val srcRect = Rect(0, 0, source.width, source.height)
      fgCanvas.drawBitmap(source, srcRect, srcRect, null)
      val maskPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
          xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
      fgCanvas.drawBitmap(fullMaskBmp, srcRect, srcRect, maskPaint)
      fullMaskBmp.recycle()

      val out = blurredFull.copy(Bitmap.Config.ARGB_8888, true)
      blurredFull.recycle()
      val outCanvas = Canvas(out)
      outCanvas.drawBitmap(fgLayer, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
      fgLayer.recycle()

      out
    }

  private fun fastStackBlur(bitmap: Bitmap, radius: Int) {
    if (radius < 1) return
    val w = bitmap.width
    val h = bitmap.height
    val pix = IntArray(w * h)
    bitmap.getPixels(pix, 0, w, 0, 0, w, h)

    val wm = w - 1
    val hm = h - 1
    val wh = w * h
    val div = radius + radius + 1

    val r = IntArray(wh)
    val g = IntArray(wh)
    val b = IntArray(wh)
    var rsum: Int
    var gsum: Int
    var bsum: Int
    var x: Int
    var y: Int
    var i: Int
    var p: Int
    var yp: Int
    var yi: Int
    var yw: Int
    val vmin = IntArray(max(w, h))

    var divsum = (div + 1) shr 1
    divsum *= divsum
    val dv = IntArray(256 * divsum)
    i = 0
    while (i < 256 * divsum) {
      dv[i] = i / divsum
      i++
    }

    yw = 0
    yi = 0

    val stack = Array(div) { IntArray(3) }
    var stackpointer: Int
    var stackstart: Int
    var sir: IntArray
    var rbs: Int
    val r1 = radius + 1
    var routsum: Int
    var goutsum: Int
    var boutsum: Int
    var rinsum: Int
    var ginsum: Int
    var binsum: Int

    y = 0
    while (y < h) {
      rinsum = 0
      ginsum = 0
      binsum = 0
      routsum = 0
      goutsum = 0
      boutsum = 0
      rsum = 0
      gsum = 0
      bsum = 0
      i = -radius
      while (i <= radius) {
        p = pix[yi + min(wm, max(i, 0))]
        sir = stack[i + radius]
        sir[0] = (p and 0xff0000) shr 16
        sir[1] = (p and 0x00ff00) shr 8
        sir[2] = p and 0x0000ff
        rbs = r1 - kotlin.math.abs(i)
        rsum += sir[0] * rbs
        gsum += sir[1] * rbs
        bsum += sir[2] * rbs
        if (i > 0) {
          rinsum += sir[0]
          ginsum += sir[1]
          binsum += sir[2]
        } else {
          routsum += sir[0]
          goutsum += sir[1]
          boutsum += sir[2]
        }
        i++
      }
      stackpointer = radius
      x = 0
      while (x < w) {
        r[yi] = dv[rsum]
        g[yi] = dv[gsum]
        b[yi] = dv[bsum]
        rsum -= routsum
        gsum -= goutsum
        bsum -= boutsum
        stackstart = stackpointer - radius + div
        sir = stack[stackstart % div]
        routsum -= sir[0]
        goutsum -= sir[1]
        boutsum -= sir[2]
        if (y == 0) vmin[x] = min(x + radius + 1, wm)
        p = pix[yw + vmin[x]]
        sir[0] = (p and 0xff0000) shr 16
        sir[1] = (p and 0x00ff00) shr 8
        sir[2] = p and 0x0000ff
        rinsum += sir[0]
        ginsum += sir[1]
        binsum += sir[2]
        rsum += rinsum
        gsum += ginsum
        bsum += binsum
        stackpointer = (stackpointer + 1) % div
        sir = stack[stackpointer % div]
        routsum += sir[0]
        goutsum += sir[1]
        boutsum += sir[2]
        rinsum -= sir[0]
        ginsum -= sir[1]
        binsum -= sir[2]
        yi++
        x++
      }
      yw += w
      y++
    }

    x = 0
    while (x < w) {
      rinsum = 0
      ginsum = 0
      binsum = 0
      routsum = 0
      goutsum = 0
      boutsum = 0
      rsum = 0
      gsum = 0
      bsum = 0
      yp = -radius * w
      i = -radius
      while (i <= radius) {
        yi = max(0, yp) + x
        sir = stack[i + radius]
        sir[0] = r[yi]
        sir[1] = g[yi]
        sir[2] = b[yi]
        rbs = r1 - kotlin.math.abs(i)
        rsum += r[yi] * rbs
        gsum += g[yi] * rbs
        bsum += b[yi] * rbs
        if (i > 0) {
          rinsum += sir[0]
          ginsum += sir[1]
          binsum += sir[2]
        } else {
          routsum += sir[0]
          goutsum += sir[1]
          boutsum += sir[2]
        }
        if (i < hm) yp += w
        i++
      }
      yi = x
      stackpointer = radius
      y = 0
      while (y < h) {
        pix[yi] = (0xff000000.toInt()) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
        rsum -= routsum
        gsum -= goutsum
        bsum -= boutsum
        stackstart = stackpointer - radius + div
        sir = stack[stackstart % div]
        routsum -= sir[0]
        goutsum -= sir[1]
        boutsum -= sir[2]
        if (x == 0) vmin[y] = min(y + r1, hm) * w
        p = x + vmin[y]
        sir[0] = r[p]
        sir[1] = g[p]
        sir[2] = b[p]
        rinsum += sir[0]
        ginsum += sir[1]
        binsum += sir[2]
        rsum += rinsum
        gsum += ginsum
        bsum += binsum
        stackpointer = (stackpointer + 1) % div
        sir = stack[stackpointer]
        routsum += sir[0]
        goutsum += sir[1]
        boutsum += sir[2]
        rinsum -= sir[0]
        ginsum -= sir[1]
        binsum -= sir[2]
        yi += w
        y++
      }
      x++
    }
    bitmap.setPixels(pix, 0, w, 0, 0, w, h)
  }
}
