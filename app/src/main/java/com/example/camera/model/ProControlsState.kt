package com.example.camera.model

enum class ProControlTab(val label: String) {
  ISO("ISO"),
  SHUTTER("SHUTTER"),
  WB("WB"),
  FOCUS("FOKUS"),
  EV("EV"),
}

enum class ProOutputFormat(val label: String) {
  JPEG("JPEG"),
  RAW_JPEG("RAW + JPEG"),
}

data class HistogramData(
  val lumaBins: List<Float> = emptyList(),
  val redBins: List<Float> = emptyList(),
  val greenBins: List<Float> = emptyList(),
  val blueBins: List<Float> = emptyList(),
)

data class ProControlsState(
  val selectedTab: ProControlTab = ProControlTab.ISO,
  val isAutoIso: Boolean = true,
  val iso: Int = 200,
  val isAutoShutter: Boolean = true,
  val shutterSpeedNs: Long = 8_333_333L, // 1/120s
  val isAutoWb: Boolean = true,
  val whiteBalanceKelvin: Int = 5200,
  val isAutoFocus: Boolean = true,
  val focusDistanceDiopters: Float = 0.0f, // 0f = infinity
  val evSteps: Int = 0,
  val outputFormat: ProOutputFormat = ProOutputFormat.JPEG,
) {
  val isManualExposureActive: Boolean
    get() = !isAutoIso || !isAutoShutter

  fun formattedShutter(): String {
    if (isAutoShutter) return "AUTO"
    val seconds = shutterSpeedNs / 1_000_000_000.0
    return if (seconds >= 0.5) {
      String.format("%.1fs", seconds)
    } else {
      val denom = (1_000_000_000.0 / shutterSpeedNs).toInt().coerceAtLeast(1)
      "1/${denom}s"
    }
  }
}
