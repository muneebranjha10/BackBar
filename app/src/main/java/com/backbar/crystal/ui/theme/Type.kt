package com.backbar.crystal.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) =
    TextStyle(fontFamily = FontFamily.SansSerif, fontSize = size.sp, lineHeight = line.sp,
        fontWeight = weight, letterSpacing = tracking.sp)

val Typography = Typography(
    displayLarge = text(38, 44, FontWeight.Medium, -1f),
    headlineLarge = text(30, 36, FontWeight.Medium, -.8f),
    headlineMedium = text(26, 32, FontWeight.Medium, -.5f),
    headlineSmall = text(23, 29, FontWeight.SemiBold, -.5f),
    titleLarge = text(19, 25, FontWeight.Medium),
    titleMedium = text(16, 22, FontWeight.Medium, -.15f),
    titleSmall = text(15, 20, FontWeight.Medium),
    bodyLarge = text(16, 23),
    bodyMedium = text(14, 20),
    bodySmall = text(12, 17),
    labelLarge = text(14, 20, FontWeight.Medium),
    labelMedium = text(12, 17, FontWeight.Medium),
    labelSmall = text(11, 15, FontWeight.Medium, .7f)
)
