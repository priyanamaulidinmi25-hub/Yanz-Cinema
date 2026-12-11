package com.example.camera.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.camera.model.DeviceCapabilities
import com.example.camera.model.ProControlTab
import com.example.camera.model.ProControlsState
import com.example.camera.model.ProOutputFormat
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

@Composable
fun ProControlsPanel(
  proState: ProControlsState,
  capabilities: DeviceCapabilities,
  onSelectTab: (ProControlTab) -> Unit,
  onUpdateIso: (Int, Boolean) -> Unit,
  onUpdateShutter: (Long, Boolean) -> Unit,
  onUpdateWb: (Int, Boolean) -> Unit,
  onUpdateFocus: (Float, Boolean) -> Unit,
  onUpdateEv: (Int) -> Unit,
  onToggleFormat: () -> Unit,
  modifier: Modifier = Modifier,
) {
  LiquidGlassSurface(
    modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp),
    shape = RoundedCornerShape(24.dp),
    contentPadding = 12.dp,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      // Top telemetry + Format switcher
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text =
            "ISO ${if (proState.isAutoIso) "A" else proState.iso} · ${proState.formattedShutter()} · ${if (proState.isAutoWb) "AWB" else "${proState.whiteBalanceKelvin}K"}",
          style = MaterialTheme.typography.labelMedium,
          color = CinemaAmber,
        )

        LiquidGlassPill(
          onClick = onToggleFormat,
          testTag = "pro_format_button",
          isActive = proState.outputFormat == ProOutputFormat.RAW_JPEG,
          activeColor = OpticalCyan,
          contentPadding = 8.dp,
        ) {
          Text(
            text =
              if (proState.outputFormat == ProOutputFormat.RAW_JPEG) "RAW (DNG)"
              else "JPEG",
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
          )
        }
      }

      // Active Slider Row
      when (proState.selectedTab) {
        ProControlTab.ISO -> {
          val minIso = capabilities.isoRange.first.toFloat()
          val maxIso = capabilities.isoRange.last.toFloat()
          ProSliderRow(
            title = "ISO",
            valueLabel = if (proState.isAutoIso) "AUTO" else "${proState.iso}",
            isAuto = proState.isAutoIso,
            onToggleAuto = { onUpdateIso(proState.iso, !proState.isAutoIso) },
            sliderValue = ((proState.iso - minIso) / (maxIso - minIso)).coerceIn(0f, 1f),
            onValueChange = { frac ->
              val v = (minIso + frac * (maxIso - minIso)).roundToInt()
              onUpdateIso(v, false)
            },
          )
        }

        ProControlTab.SHUTTER -> {
          // Logarithmic shutter scale between 1/4000s (250_000ns) and 2s (2_000_000_000ns)
          val minNs = capabilities.exposureRangeNs.first.coerceAtLeast(25_000L).toDouble()
          val maxNs = capabilities.exposureRangeNs.last.coerceAtMost(2_000_000_000L).toDouble()
          val logMin = ln(minNs)
          val logMax = ln(maxNs)
          val curFrac = ((ln(proState.shutterSpeedNs.toDouble().coerceIn(minNs, maxNs)) - logMin) / (logMax - logMin)).toFloat()

          ProSliderRow(
            title = "SHUTTER",
            valueLabel = proState.formattedShutter(),
            isAuto = proState.isAutoShutter,
            onToggleAuto = { onUpdateShutter(proState.shutterSpeedNs, !proState.isAutoShutter) },
            sliderValue = curFrac.coerceIn(0f, 1f),
            onValueChange = { frac ->
              val ns = exp(logMin + frac * (logMax - logMin)).toLong()
              onUpdateShutter(ns, false)
            },
          )
        }

        ProControlTab.WB -> {
          ProSliderRow(
            title = "WB",
            valueLabel = if (proState.isAutoWb) "AUTO" else "${proState.whiteBalanceKelvin}K",
            isAuto = proState.isAutoWb,
            onToggleAuto = { onUpdateWb(proState.whiteBalanceKelvin, !proState.isAutoWb) },
            sliderValue = ((proState.whiteBalanceKelvin - 2400f) / (7800f - 2400f)).coerceIn(0f, 1f),
            onValueChange = { frac ->
              val k = (2400 + (frac * 5400)).roundToInt()
              onUpdateWb(k, false)
            },
          )
        }

        ProControlTab.FOCUS -> {
          val maxD = capabilities.minFocusDistanceDiopters.coerceAtLeast(2f)
          ProSliderRow(
            title = "FOKUS",
            valueLabel =
              if (proState.isAutoFocus) "AF"
              else if (proState.focusDistanceDiopters < 0.25f) "∞"
              else String.format("%.1f D", proState.focusDistanceDiopters),
            isAuto = proState.isAutoFocus,
            onToggleAuto = { onUpdateFocus(proState.focusDistanceDiopters, !proState.isAutoFocus) },
            sliderValue = (proState.focusDistanceDiopters / maxD).coerceIn(0f, 1f),
            onValueChange = { frac ->
              onUpdateFocus(frac * maxD, false)
            },
          )
        }

        ProControlTab.EV -> {
          val minEv = capabilities.exposureCompensationRange.first
          val maxEv = capabilities.exposureCompensationRange.last
          val span = (maxEv - minEv).coerceAtLeast(1)
          ProSliderRow(
            title = "EV",
            valueLabel = String.format("%+.1f", proState.evSteps * capabilities.exposureStepEv),
            isAuto = proState.evSteps == 0,
            autoButtonText = "0.0",
            onToggleAuto = { onUpdateEv(0) },
            sliderValue = ((proState.evSteps - minEv).toFloat() / span.toFloat()).coerceIn(0f, 1f),
            onValueChange = { frac ->
              val step = (minEv + frac * span).roundToInt()
              onUpdateEv(step)
            },
          )
        }
      }

      // Tab selector row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        ProControlTab.entries.forEach { tab ->
          val selected = tab == proState.selectedTab
          LiquidGlassPill(
            onClick = { onSelectTab(tab) },
            testTag = "pro_tab_${tab.name.lowercase()}",
            isActive = selected,
            activeColor = CinemaAmber,
            contentPadding = 6.dp,
          ) {
            Text(
              text = tab.label,
              style = MaterialTheme.typography.labelSmall,
              color = if (selected) CinemaAmber else TextSecondary,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ProSliderRow(
  title: String,
  valueLabel: String,
  isAuto: Boolean,
  autoButtonText: String = "AUTO",
  onToggleAuto: () -> Unit,
  sliderValue: Float,
  onValueChange: (Float) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    LiquidGlassPill(
      onClick = onToggleAuto,
      isActive = isAuto,
      activeColor = OpticalCyan,
      contentPadding = 6.dp,
    ) {
      Text(
        text = autoButtonText,
        style = MaterialTheme.typography.labelSmall,
        color = if (isAuto) OpticalCyan else TextMuted,
      )
    }

    Slider(
      value = sliderValue,
      onValueChange = onValueChange,
      modifier = Modifier.weight(1f).testTag("pro_slider_${title.lowercase()}"),
      colors =
        SliderDefaults.colors(
          thumbColor = CinemaAmber,
          activeTrackColor = CinemaAmber,
          inactiveTrackColor = TextMuted.copy(alpha = 0.4f),
        ),
    )

    Text(
      text = valueLabel,
      style = MaterialTheme.typography.labelMedium,
      color = TextPrimary,
    )
  }
}
