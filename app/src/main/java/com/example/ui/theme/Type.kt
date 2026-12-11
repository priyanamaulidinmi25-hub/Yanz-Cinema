package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val DisplayFontFamily = FontFamily(Font(R.font.space_grotesk, FontWeight.Normal))
val BodyFontFamily = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
val MonoFontFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

val CinemaTypography = Typography(
  displayLarge =
    TextStyle(
      fontFamily = DisplayFontFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 36.sp,
      lineHeight = 42.sp,
      letterSpacing = (-0.5).sp,
    ),
  titleLarge =
    TextStyle(
      fontFamily = DisplayFontFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 20.sp,
      lineHeight = 26.sp,
      letterSpacing = (-0.2).sp,
    ),
  titleMedium =
    TextStyle(
      fontFamily = DisplayFontFamily,
      fontWeight = FontWeight.Medium,
      fontSize = 15.sp,
      lineHeight = 20.sp,
      letterSpacing = 0.2.sp,
    ),
  bodyLarge =
    TextStyle(
      fontFamily = BodyFontFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 15.sp,
      lineHeight = 22.sp,
    ),
  bodyMedium =
    TextStyle(
      fontFamily = BodyFontFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 13.sp,
      lineHeight = 18.sp,
    ),
  labelLarge =
    TextStyle(
      fontFamily = DisplayFontFamily,
      fontWeight = FontWeight.SemiBold,
      fontSize = 13.sp,
      lineHeight = 16.sp,
      letterSpacing = 0.6.sp,
    ),
  labelMedium =
    TextStyle(
      fontFamily = MonoFontFamily,
      fontWeight = FontWeight.Medium,
      fontSize = 12.sp,
      lineHeight = 16.sp,
      letterSpacing = 0.4.sp,
    ),
  labelSmall =
    TextStyle(
      fontFamily = MonoFontFamily,
      fontWeight = FontWeight.Normal,
      fontSize = 10.sp,
      lineHeight = 14.sp,
      letterSpacing = 0.4.sp,
    ),
)
