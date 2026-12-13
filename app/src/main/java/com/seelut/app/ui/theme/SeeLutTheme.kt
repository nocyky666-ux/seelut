package com.seelut.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class SeeLutColors(
    val baseBackground: Color,
    val elevatedSurface: Color,
    val secondarySurface: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val hairline: Color,
    val accent: Color,
    val destructive: Color,
    val neutralMatteCanvas: Color,
    val isColorAccurate: Boolean
)

val DarkStudioColors = SeeLutColors(
    baseBackground = Color(0xFF0A0A0C),
    elevatedSurface = Color(0xFF161619),
    secondarySurface = Color(0xFF202024),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0xFFB8B8C0),
    labelTertiary = Color(0xFF808088),
    hairline = Color.White.copy(alpha = 0.12f),
    accent = Color(0xFF0A84FF),
    destructive = Color(0xFFFF453A),
    neutralMatteCanvas = Color(0xFF0A0A0C),
    isColorAccurate = false
)

val ColorAccurateColors = SeeLutColors(
    baseBackground = Color(0xFF7F7F7F),
    elevatedSurface = Color(0xFF2B2B2D),
    secondarySurface = Color(0xFF363638),
    labelPrimary = Color(0xFFF5F5F5),
    labelSecondary = Color(0xFFD0D0D4),
    labelTertiary = Color(0xFFA0A0A6),
    hairline = Color.White.copy(alpha = 0.14f),
    accent = Color(0xFF0A84FF),
    destructive = Color(0xFFFF453A),
    neutralMatteCanvas = Color(0xFF808080),
    isColorAccurate = true
)

val LocalSeeLutColors = staticCompositionLocalOf { DarkStudioColors }

object SeeLutType {
    val LargeTitle = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
    val Title = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
    val Headline = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
    val Callout = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    val Footnote = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    val Caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun SeeLutTheme(
    colorAccurateMode: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (colorAccurateMode) ColorAccurateColors else DarkStudioColors
    CompositionLocalProvider(LocalSeeLutColors provides palette) {
        content()
    }
}
