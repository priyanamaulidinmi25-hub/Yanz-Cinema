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
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun BokehControlsPanel(
  blurStrength: Float,
  isCinematic: Boolean,
  onBlurStrengthChanged: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  // Map 1.0 (max blur) -> f/1.4, 0.0 (no blur) -> f/16
  val fStop = 16.0f - (blurStrength.coerceIn(0f, 1f) * 14.6f)
  val fStopText = String.format("f/%.1f", fStop)

  LiquidGlassSurface(
    modifier = modifier.fillMaxWidth().padding(horizontal = 18.dp),
    shape = RoundedCornerShape(24.dp),
    contentPadding = 12.dp,
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text =
            if (isCinematic) "CINEMA BOKEH · 1080p30 · Tap untuk Rack Focus"
            else "POTRET AI · Segmentasi Tepi Halus",
          style = MaterialTheme.typography.labelSmall,
          color = TextSecondary,
        )
        Text(
          text = fStopText,
          style = MaterialTheme.typography.labelMedium,
          color = OpticalCyan,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "f/16",
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
        Slider(
          value = blurStrength,
          onValueChange = onBlurStrengthChanged,
          modifier = Modifier.weight(1f).testTag("bokeh_blur_slider"),
          colors =
            SliderDefaults.colors(
              thumbColor = OpticalCyan,
              activeTrackColor = OpticalCyan,
              inactiveTrackColor = TextMuted.copy(alpha = 0.4f),
            ),
        )
        Text(
          text = "f/1.4",
          style = MaterialTheme.typography.labelSmall,
          color = TextPrimary,
        )
      }
    }
  }
}
