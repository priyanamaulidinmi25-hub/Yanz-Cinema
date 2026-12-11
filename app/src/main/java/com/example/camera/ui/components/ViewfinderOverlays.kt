package com.example.camera.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.camera.model.GridOverlayOption
import com.example.camera.model.HistogramData
import com.example.camera.ui.FocusRingState
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.HorizonEmerald
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TextPrimary
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun GridOverlayCanvas(
  option: GridOverlayOption,
  modifier: Modifier = Modifier,
) {
  if (option == GridOverlayOption.OFF) return
  Canvas(modifier = modifier.fillMaxSize()) {
    val lineColor = Color.White.copy(alpha = 0.24f)
    val stroke = 1.dp.toPx()
    val w = size.width
    val h = size.height

    when (option) {
      GridOverlayOption.RULE_OF_THIRDS -> {
        for (i in 1..2) {
          val x = w * i / 3f
          val y = h * i / 3f
          drawLine(lineColor, Offset(x, 0f), Offset(x, h), strokeWidth = stroke)
          drawLine(lineColor, Offset(0f, y), Offset(w, y), strokeWidth = stroke)
        }
      }
      GridOverlayOption.GOLDEN_RATIO -> {
        val phi1 = 0.382f
        val phi2 = 0.618f
        drawLine(lineColor, Offset(w * phi1, 0f), Offset(w * phi1, h), strokeWidth = stroke)
        drawLine(lineColor, Offset(w * phi2, 0f), Offset(w * phi2, h), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, h * phi1), Offset(w, h * phi1), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, h * phi2), Offset(w, h * phi2), strokeWidth = stroke)
      }
      GridOverlayOption.DIAGONAL -> {
        drawLine(lineColor, Offset(0f, 0f), Offset(w, h), strokeWidth = stroke)
        drawLine(lineColor, Offset(w, 0f), Offset(0f, h), strokeWidth = stroke)
      }
      GridOverlayOption.OFF -> Unit
    }
  }
}

@Composable
fun HorizonLevelIndicator(
  rollDegrees: Float,
  modifier: Modifier = Modifier,
) {
  val isLevel = abs(rollDegrees) < 1.3f
  val color = if (isLevel) HorizonEmerald else Color.White.copy(alpha = 0.65f)

  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    Canvas(
      modifier =
        Modifier.size(width = 136.dp, height = 28.dp).graphicsLayer {
          rotationZ = -rollDegrees.coerceIn(-45f, 45f)
        }
    ) {
      val cy = size.height / 2f
      val cx = size.width / 2f
      val stroke = if (isLevel) 2.2.dp.toPx() else 1.4.dp.toPx()
      drawLine(color, Offset(8f, cy), Offset(cx - 18f, cy), strokeWidth = stroke, cap = StrokeCap.Round)
      drawLine(color, Offset(cx + 18f, cy), Offset(size.width - 8f, cy), strokeWidth = stroke, cap = StrokeCap.Round)
      drawCircle(color, radius = 3.dp.toPx(), center = Offset(cx, cy), style = Stroke(stroke))
    }
  }
}

@Composable
fun TapFocusRing(
  focusRing: FocusRingState?,
  isBokehMode: Boolean,
) {
  AnimatedVisibility(
    visible = focusRing != null,
    enter = fadeIn(),
    exit = fadeOut(),
  ) {
    focusRing?.let { ring ->
      val scale = remember(ring.timestampMs) { Animatable(1.45f) }
      LaunchedEffect(ring.timestampMs) {
        scale.animateTo(
          targetValue = 1.0f,
          animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        )
      }

      val ringSizePx = with(LocalDensity.current) { 76.dp.toPx() }
      val ringColor =
        when {
          isBokehMode && ring.isRackFocusBg -> CinemaAmber
          isBokehMode -> OpticalCyan
          else -> CinemaAmber
        }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
          Modifier.offset {
            IntOffset(
              (ring.x - ringSizePx / 2f).roundToInt(),
              (ring.y - ringSizePx / 2f).roundToInt(),
            )
          },
      ) {
        Box(
          modifier =
            Modifier.size(76.dp)
              .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
              }
              .border(2.dp, ringColor, CircleShape)
              .padding(6.dp)
              .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape)
        )
        if (isBokehMode) {
          Text(
            text = if (ring.isRackFocusBg) "FOKUS LATAR" else "FOKUS SUBJEK",
            style = MaterialTheme.typography.labelSmall,
            color = ringColor,
            modifier = Modifier.padding(top = 4.dp),
          )
        }
      }
    }
  }
}

@Composable
fun ProHistogramCard(
  histogram: HistogramData,
  modifier: Modifier = Modifier,
) {
  if (histogram.lumaBins.isEmpty()) return

  LiquidGlassSurface(
    modifier = modifier.width(138.dp).height(62.dp),
    shape = RoundedCornerShape(16.dp),
    contentPadding = 8.dp,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      fun drawChannel(bins: List<Float>, color: Color, strokeWidth: Float) {
        if (bins.size < 2) return
        val path = Path()
        val dx = size.width / (bins.size - 1).toFloat()
        bins.forEachIndexed { idx, value ->
          val x = idx * dx
          val y = size.height * (1f - value.coerceIn(0f, 1f))
          if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = color, style = Stroke(width = strokeWidth))
      }

      drawChannel(histogram.redBins, Color(0xAAFF453A), 1.3.dp.toPx())
      drawChannel(histogram.greenBins, Color(0xAA32D74B), 1.3.dp.toPx())
      drawChannel(histogram.blueBins, Color(0xAA64D2FF), 1.3.dp.toPx())
      drawChannel(histogram.lumaBins, TextPrimary.copy(alpha = 0.9f), 1.6.dp.toPx())
    }
  }
}
