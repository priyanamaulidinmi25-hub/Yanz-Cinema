package com.example.camera.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.camera.model.CameraMode
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.GlassDarkFill
import com.example.ui.theme.GlassInnerGlow
import com.example.ui.theme.GlassSpecularBottom
import com.example.ui.theme.GlassSpecularTop
import com.example.ui.theme.GlassSubtleFill
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.RecordCrimson
import com.example.ui.theme.TextPrimary

/**
 * Liquid Glass container inspired by modern iOS optical glass:
 * uses RenderEffect blur on the frosted backdrop layer (Android 12+), translucent tint,
 * diagonal specular border highlight, and soft ambient elevation.
 */
@Composable
fun LiquidGlassSurface(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(28.dp),
  tintColor: Color = GlassDarkFill,
  highlightColor: Color = GlassSpecularTop,
  blurRadiusPx: Float = 24f,
  contentPadding: Dp = 0.dp,
  content: @Composable BoxScope.() -> Unit,
) {
  val specularBrush = remember(highlightColor) {
    Brush.linearGradient(
      colors = listOf(highlightColor, GlassInnerGlow.copy(alpha = 0.25f), GlassSpecularBottom)
    )
  }

  Box(
    modifier =
      modifier
        .shadow(elevation = 14.dp, shape = shape, ambientColor = Color.Black, spotColor = Color.Black)
        .clip(shape)
        .background(tintColor)
        .border(BorderStroke(0.9.dp, specularBrush), shape)
  ) {
    // Dedicated frosted glass refraction layer blurred via RenderEffect on API 31+
    Box(
      modifier =
        Modifier.matchParentSize()
          .graphicsLayer {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRadiusPx > 0f) {
              renderEffect =
                RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP)
                  .asComposeRenderEffect()
            }
          }
          .background(
            Brush.verticalGradient(
              colors = listOf(GlassSubtleFill, Color.Transparent, Color(0x22000000))
            )
          )
    )

    Box(modifier = Modifier.padding(contentPadding), content = content)
  }
}

@Composable
fun LiquidGlassPill(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String? = null,
  isActive: Boolean = false,
  activeColor: Color = CinemaAmber,
  contentPadding: Dp = 10.dp,
  content: @Composable BoxScope.() -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.92f else 1f,
      animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
      label = "pillScale",
    )
  val tint by
    animateColorAsState(
      targetValue = if (isActive) activeColor.copy(alpha = 0.28f) else GlassDarkFill,
      label = "pillTint",
    )
  val borderCol by
    animateColorAsState(
      targetValue = if (isActive) activeColor.copy(alpha = 0.85f) else GlassSpecularTop,
      label = "pillBorder",
    )

  LiquidGlassSurface(
    modifier =
      modifier
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
        .graphicsLayer {
          scaleX = scale
          scaleY = scale
        }
        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        .clip(CircleShape)
        .clickable(
          interactionSource = interactionSource,
          indication = ripple(color = TextPrimary),
          role = Role.Button,
          onClick = onClick,
        ),
    shape = CircleShape,
    tintColor = tint,
    highlightColor = borderCol,
    contentPadding = contentPadding,
    contentAlignment = Alignment.Center,
    content = content,
  )
}

@Composable
private fun LiquidGlassSurface(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(28.dp),
  tintColor: Color = GlassDarkFill,
  highlightColor: Color = GlassSpecularTop,
  blurRadiusPx: Float = 24f,
  contentPadding: Dp = 0.dp,
  contentAlignment: Alignment = Alignment.TopStart,
  content: @Composable BoxScope.() -> Unit,
) {
  val specularBrush = remember(highlightColor) {
    Brush.linearGradient(
      colors = listOf(highlightColor, GlassInnerGlow.copy(alpha = 0.25f), GlassSpecularBottom)
    )
  }

  Box(
    modifier =
      modifier
        .shadow(elevation = 14.dp, shape = shape, ambientColor = Color.Black, spotColor = Color.Black)
        .clip(shape)
        .background(tintColor)
        .border(BorderStroke(0.9.dp, specularBrush), shape),
    contentAlignment = contentAlignment,
  ) {
    Box(
      modifier =
        Modifier.matchParentSize()
          .graphicsLayer {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRadiusPx > 0f) {
              renderEffect =
                RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP)
                  .asComposeRenderEffect()
            }
          }
          .background(
            Brush.verticalGradient(
              colors = listOf(GlassSubtleFill, Color.Transparent, Color(0x22000000))
            )
          )
    )
    Box(
      modifier = Modifier.padding(contentPadding),
      contentAlignment = contentAlignment,
      content = content,
    )
  }
}

@Composable
fun LiquidGlassShutterButton(
  mode: CameraMode,
  isRecording: Boolean,
  isCapturing: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()

  val outerScale by
    animateFloatAsState(
      targetValue = if (pressed) 0.90f else 1f,
      animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
      label = "shutterScale",
    )

  val innerSize by
    animateDpAsState(
      targetValue =
        when {
          isRecording -> 30.dp
          isCapturing -> 52.dp
          else -> 60.dp
        },
      animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
      label = "shutterInnerSize",
    )

  val innerCorner by
    animateDpAsState(
      targetValue = if (isRecording) 8.dp else 30.dp,
      animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
      label = "shutterCorner",
    )

  val ringColor by
    animateColorAsState(
      targetValue =
        when {
          mode == CameraMode.CINEMATIC || mode == CameraMode.PORTRAIT -> OpticalCyan
          mode == CameraMode.PRO -> CinemaAmber
          mode == CameraMode.LIVE_PHOTO -> CinemaAmber
          else -> TextPrimary
        },
      label = "shutterRingColor",
    )

  val coreColor by
    animateColorAsState(
      targetValue =
        when {
          mode.isVideoMode -> RecordCrimson
          mode == CameraMode.LIVE_PHOTO -> CinemaAmber
          else -> TextPrimary
        },
      label = "shutterCoreColor",
    )

  Box(
    modifier =
      modifier
        .testTag("shutter_button")
        .size(82.dp)
        .graphicsLayer {
          scaleX = outerScale
          scaleY = outerScale
        }
        .clip(CircleShape)
        .background(Color(0x36FFFFFF))
        .border(3.dp, ringColor.copy(alpha = 0.92f), CircleShape)
        .clickable(
          interactionSource = interactionSource,
          indication = ripple(color = TextPrimary),
          role = Role.Button,
          onClick = onClick,
        ),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier.size(innerSize)
          .clip(RoundedCornerShape(innerCorner))
          .background(
            Brush.linearGradient(
              colors = listOf(coreColor, coreColor.copy(alpha = 0.82f))
            )
          )
          .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(innerCorner))
    )
  }
}
