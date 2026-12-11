package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val CinemaDarkColorScheme =
  darkColorScheme(
    primary = CinemaAmber,
    onPrimary = ObsidianBlack,
    primaryContainer = CinemaAmberDim,
    onPrimaryContainer = TextPrimary,
    secondary = OpticalCyan,
    onSecondary = ObsidianBlack,
    secondaryContainer = OpticalCyanDim,
    onSecondaryContainer = TextPrimary,
    tertiary = HorizonEmerald,
    error = RecordCrimson,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DeepSlate,
    onSurface = TextPrimary,
    surfaceVariant = GlassDarkFill,
    onSurfaceVariant = TextSecondary,
    outline = GlassSpecularTop,
  )

private val CinemaShapes =
  Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(38.dp),
  )

@Composable
fun XiaoYanzCinemaTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = CinemaDarkColorScheme,
    typography = CinemaTypography,
    shapes = CinemaShapes,
    content = content,
  )
}
