package com.example.camera.livephoto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Encodes pre + post buffered Live Photo frames into an H.264 MP4 clip on a background thread
 * using MediaCodec Surface input, and packages JPEG + XMP Motion Photo metadata + MP4 payload.
 */
object LivePhotoEncoder {
  private const val TAG = "LivePhotoEncoder"
  private const val MIME_AVC = MediaFormat.MIMETYPE_VIDEO_AVC
  private const val FRAME_RATE = 20

  suspend fun encodeFramesToMp4(
    context: Context,
    frames: List<BufferedVideoFrame>,
  ): File? =
    withContext(Dispatchers.Default) {
      if (frames.size < 2) return@withContext null

      val first = frames.first()
      val isRotated90 = first.rotationDegrees == 90 || first.rotationDegrees == 270
      val rawW = if (isRotated90) first.height else first.width
      val rawH = if (isRotated90) first.width else first.height
      // Ensure dimensions are even multiples of 16 for hardware H.264 encoder compatibility
      val targetW = ((rawW.coerceAtMost(720)) / 16) * 16
      val targetH = ((rawH.coerceAtMost(960)) / 16) * 16
      if (targetW < 64 || targetH < 64) return@withContext null

      val outFile = File(context.cacheDir, "live_clip_${System.currentTimeMillis()}.mp4")
      var encoder: MediaCodec? = null
      var muxer: MediaMuxer? = null
      var muxerStarted = false

      try {
        val format =
          MediaFormat.createVideoFormat(MIME_AVC, targetW, targetH).apply {
            setInteger(
              MediaFormat.KEY_COLOR_FORMAT,
              MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 3_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
          }

        encoder = MediaCodec.createEncoderByType(MIME_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        val bufferInfo = MediaCodec.BufferInfo()
        val baseTimeMs = frames.first().timestampMs

        fun drainEncoder(endOfStream: Boolean) {
          if (endOfStream) {
            encoder.signalEndOfInputStream()
          }
          while (true) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            if (status == MediaCodec.INFO_TRY_AGAIN_LATER) {
              if (!endOfStream) break
            } else if (status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
              if (!muxerStarted) {
                trackIndex = muxer.addTrack(encoder.outputFormat)
                muxer.start()
                muxerStarted = true
              }
            } else if (status >= 0) {
              val encodedData = encoder.getOutputBuffer(status) ?: continue
              if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                bufferInfo.size = 0
              }
              if (bufferInfo.size != 0 && muxerStarted) {
                encodedData.position(bufferInfo.offset)
                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
              }
              encoder.releaseOutputBuffer(status, false)
              if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                break
              }
            }
          }
        }

        val dstRect = Rect(0, 0, targetW, targetH)
        val matrix = Matrix()

        for ((index, frame) in frames.withIndex()) {
          val decoded =
            BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size) ?: continue
          val rotated =
            if (frame.rotationDegrees != 0) {
              matrix.reset()
              matrix.postRotate(frame.rotationDegrees.toFloat())
              Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { decoded.recycle() }
            } else {
              decoded
            }

          val canvas: Canvas = inputSurface.lockCanvas(null)
          try {
            canvas.drawBitmap(rotated, null, dstRect, null)
          } finally {
            inputSurface.unlockCanvasAndPost(canvas)
            rotated.recycle()
          }

          // Pace frames consistently for smooth playback
          val ptsUs = (frame.timestampMs - baseTimeMs).coerceAtLeast(index * 45L) * 1000L
          drainEncoder(endOfStream = false)
          if (ptsUs < 0) break
        }

        drainEncoder(endOfStream = true)
        inputSurface.release()
        outFile
      } catch (e: Exception) {
        Log.e(TAG, "Failed encoding Live Photo MP4", e)
        outFile.delete()
        null
      } finally {
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        if (muxerStarted) {
          runCatching { muxer?.stop() }
        }
        runCatching { muxer?.release() }
      }
    }

  /**
   * Builds a Motion Photo JPEG by inserting an APP1 XMP segment describing GCamera:MotionPhoto
   * and appending the MP4 bytes directly after the JPEG EOI marker.
   */
  fun buildMotionPhotoBytes(jpegBytes: ByteArray, mp4Bytes: ByteArray): ByteArray {
    if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
      return jpegBytes
    }

    val xmpXml =
      """
      <x:xmpmeta xmlns:x="adobe:ns:meta/">
        <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
          <rdf:Description rdf:about=""
            xmlns:GCamera="http://ns.google.com/cameras/1.0/camera/"
            xmlns:Container="http://ns.google.com/photos/1.0/container/"
            xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
            GCamera:MotionPhoto="1"
            GCamera:MotionPhotoVersion="1"
            GCamera:MotionPhotoPresentationTimestampUs="2500000">
            <Container:Directory>
              <rdf:Seq>
                <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/>
                </rdf:li>
                <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${mp4Bytes.size}" Item:Padding="0"/>
                </rdf:li>
              </rdf:Seq>
            </Container:Directory>
          </rdf:Description>
        </rdf:RDF>
      </x:xmpmeta>
      """.trimIndent()

    val headerBytes = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.UTF_8)
    val payloadBytes = xmpXml.toByteArray(StandardCharsets.UTF_8)
    val segmentLength = 2 + headerBytes.size + payloadBytes.size

    val out = ByteArrayOutputStream(jpegBytes.size + segmentLength + mp4Bytes.size + 4)
    // SOI
    out.write(0xFF)
    out.write(0xD8)
    // APP1 XMP marker
    if (segmentLength <= 65535) {
      out.write(0xFF)
      out.write(0xE1)
      out.write((segmentLength shr 8) and 0xFF)
      out.write(segmentLength and 0xFF)
      out.write(headerBytes)
      out.write(payloadBytes)
    }
    // Rest of JPEG after SOI
    out.write(jpegBytes, 2, jpegBytes.size - 2)
    // Appended Motion Photo MP4 container
    out.write(mp4Bytes)
    return out.toByteArray()
  }
}
