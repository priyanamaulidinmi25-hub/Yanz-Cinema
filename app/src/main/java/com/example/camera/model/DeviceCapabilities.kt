package com.example.camera.model

data class DeviceCapabilities(
  val cameraId: String = "0",
  val hardwareLevelLabel: String = "LEVEL_3",
  val modelName: String = "Oppo Find X3 Pro (CPH2173)",
  val hasDepthSensor: Boolean = false,
  val isRawSupported: Boolean = false,
  val isVideoStabilizationSupported: Boolean = true,
  val maxZoomRatio: Float = 10f,
  val minZoomRatio: Float = 1f,
  val isoRange: IntRange = 50..6400,
  val exposureRangeNs: LongRange = 20_000L..4_000_000_000L,
  val minFocusDistanceDiopters: Float = 10f,
  val exposureCompensationRange: IntRange = -12..12,
  val exposureStepEv: Float = 0.25f,
  val maxPhotoMpLabel: String = "12.5MP (50MP Quad-Bayer Binned)",
  val supports4k30: Boolean = true,
  val supports1080p60: Boolean = true,
)
