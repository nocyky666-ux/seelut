package com.seelut.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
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
    val coralAccent: Color,
    val brassAmber: Color,
    val cinemaRed: Color,
    val positive: Color,
    val destructive: Color,
    val neutralMatteCanvas: Color,
    val isColorAccurate: Boolean
)

val DarkStudioColors = SeeLutColors(
    baseBackground = Color(0xFF000000),
    elevatedSurface = Color(0xFF131418),
    secondarySurface = Color(0xFF1D1F25),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0xFFAEB4C0),
    labelTertiary = Color(0xFF727885),
    hairline = Color.White.copy(alpha = 0.14f),
    accent = Color(0xFF1FB6FF),
    coralAccent = Color(0xFFE05263),
    brassAmber = Color(0xFFF5B041),
    cinemaRed = Color(0xFFE03E36),
    positive = Color(0xFF34C759),
    destructive = Color(0xFFFF453A),
    neutralMatteCanvas = Color(0xFF000000),
    isColorAccurate = false
)

val ColorAccurateColors = SeeLutColors(
    baseBackground = Color(0xFF7F7F7F),
    elevatedSurface = Color(0xFF2B2B2D),
    secondarySurface = Color(0xFF363638),
    labelPrimary = Color(0xFFF5F5F5),
    labelSecondary = Color(0xFFD0D0D4),
    labelTertiary = Color(0xFFA0A0A6),
    hairline = Color.White.copy(alpha = 0.16f),
    accent = Color(0xFF1FB6FF),
    coralAccent = Color(0xFFE05263),
    brassAmber = Color(0xFFF5B041),
    cinemaRed = Color(0xFFE03E36),
    positive = Color(0xFF34C759),
    destructive = Color(0xFFFF453A),
    neutralMatteCanvas = Color(0xFF808080),
    isColorAccurate = true
)

val LocalSeeLutColors = staticCompositionLocalOf { DarkStudioColors }

object SeeLutType {
    val LargeTitle = TextStyle(fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
    val Title = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
    val Headline = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal)
    val Callout = TextStyle(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val Footnote = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
    val Caption = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    val MonoTelemetry = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium)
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
