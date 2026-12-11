package com.example

import com.example.camera.livephoto.LivePhotoEncoder
import com.example.camera.model.ProControlsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun proControls_shutterFormatting_handlesFractionsAndSeconds() {
    val fast = ProControlsState(isAutoShutter = false, shutterSpeedNs = 1_000_000L) // 1/1000s
    assertEquals("1/1000s", fast.formattedShutter())

    val slow = ProControlsState(isAutoShutter = false, shutterSpeedNs = 1_500_000_000L) // 1.5s
    assertEquals("1.5s", slow.formattedShutter())

    val auto = ProControlsState(isAutoShutter = true)
    assertEquals("AUTO", auto.formattedShutter())
  }

  @Test
  fun livePhotoEncoder_buildMotionPhotoBytes_embedsXmpAndMp4Tail() {
    val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
    val fakeMp4 = byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())

    val merged = LivePhotoEncoder.buildMotionPhotoBytes(fakeJpeg, fakeMp4)
    val asText = String(merged, Charsets.UTF_8)

    assertTrue(merged.size > fakeJpeg.size + fakeMp4.size)
    assertTrue(asText.contains("GCamera:MotionPhoto=\"1\""))
    assertTrue(asText.contains("ftyp"))
  }
}
