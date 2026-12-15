package com.auvra.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun style(size: Int, height: Int, weight: FontWeight, spacing: Double) =
    TextStyle(fontSize = size.sp, lineHeight = height.sp, fontWeight = weight, letterSpacing = spacing.sp)

val Typography = Typography(
    displayLarge = style(34, 40, FontWeight.Bold, -0.5),
    headlineLarge = style(30, 36, FontWeight.Bold, -0.4),
    headlineMedium = style(22, 28, FontWeight.SemiBold, -0.25),
    titleLarge = style(20, 26, FontWeight.SemiBold, -0.2),
    titleMedium = style(16, 21, FontWeight.Medium, 0.05),
    bodyLarge = style(16, 21, FontWeight.Normal, 0.2),
    bodyMedium = style(14, 19, FontWeight.Normal, 0.3),
    labelMedium = style(12, 16, FontWeight.Medium, 0.25),
    labelSmall = style(11, 14, FontWeight.Medium, 0.3)
)
