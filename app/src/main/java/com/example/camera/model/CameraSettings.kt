package com.example.camera.model

import android.util.Size

enum class PhotoResolutionOption(val label: String, val targetSize: Size) {
  MAX_SENSOR("Maksimal Sensor (12.5MP / 4K+)", Size(4096, 3072)),
  UHD_4K("UHD 4:3 (3840x2880)", Size(3840, 2880)),
  FHD_16_9("16:9 Sinema (3840x2160)", Size(3840, 2160)),
}

enum class VideoResolutionOption(val label: String) {
  UHD_4K("4K UHD (2160p)"),
  FHD_1080P("Full HD (1080p)"),
  HD_720P("HD (720p)"),
}

enum class VideoFpsOption(val fps: Int, val label: String) {
  FPS_24(24, "24 fps"),
  FPS_30(30, "30 fps"),
  FPS_60(60, "60 fps"),
}

enum class GridOverlayOption(val label: String) {
  OFF("Mati"),
  RULE_OF_THIRDS("3x3"),
  GOLDEN_RATIO("Golden"),
  DIAGONAL("Diagonal"),
}

enum class FlashModeOption(val label: String) {
  OFF("Mati"),
  AUTO("Auto"),
  ON("Nyala"),
  TORCH("Obor"),
}

enum class TimerDurationOption(val seconds: Int, val label: String) {
  OFF(0, "Mati"),
  THREE_SEC(3, "3 dtk"),
  TEN_SEC(10, "10 dtk"),
}

enum class SaveFolderOption(val relativePictures: String, val relativeMovies: String, val label: String) {
  XIAOYANZ("Pictures/XiaoYanzCinema", "Movies/XiaoYanzCinema", "Pictures/XiaoYanzCinema"),
  DCIM("DCIM/XiaoYanzCinema", "DCIM/XiaoYanzCinema", "DCIM/XiaoYanzCinema"),
}

data class CameraSettings(
  val photoResolution: PhotoResolutionOption = PhotoResolutionOption.MAX_SENSOR,
  val videoResolution: VideoResolutionOption = VideoResolutionOption.UHD_4K,
  val videoFps: VideoFpsOption = VideoFpsOption.FPS_30,
  val videoStabilization: Boolean = true,
  val gridOverlay: GridOverlayOption = GridOverlayOption.RULE_OF_THIRDS,
  val showHorizonLevel: Boolean = true,
  val flashMode: FlashModeOption = FlashModeOption.AUTO,
  val timerDuration: TimerDurationOption = TimerDurationOption.OFF,
  val locationTagging: Boolean = false,
  val saveFolder: SaveFolderOption = SaveFolderOption.XIAOYANZ,
  val jpegQuality: Int = 95,
  val showProHistogram: Boolean = true,
)
