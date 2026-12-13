package com.seelut.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.seelut.app.R
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.GlassPreset
import com.seelut.app.ui.glass.LiquidGlassButton
import com.seelut.app.ui.glass.LiquidGlassCircleButton
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.glass.liquidGlassSurface
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlin.math.roundToInt

@Composable
fun GlassSettingsScreen(
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean,
    onConfigChange: (GlassConfig) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val previewBackdrop = rememberLayerBackdrop()
    val panelBackdrop = rememberCanvasBackdrop { drawRect(palette.baseBackground) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.baseBackground)
            .statusBarsPadding()
    ) {
        // Live glass comparison preview over vivid backdrop matching Reference Image 1 & 2
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(22.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(previewBackdrop)
            ) {
                Image(
                    painter = painterResource(R.drawable.sample_scene),
                    contentDescription = "Latar preview kaca",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Live adjustable card matching Reference Image 1
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(132.dp)
                        .liquidGlassSurface(
                            backdrop = previewBackdrop,
                            config = glassConfig,
                            shape = { RoundedCornerShape(glassConfig.cornerRadiusDp.dp) },
                            colorAccurateMode = colorAccurateMode
                        )
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    BasicText(
                        text = glassConfig.preset.label,
                        style = SeeLutType.Title.copy(color = Color.White)
                    )
                    BasicText(
                        text = "${(glassConfig.transparency * 100).roundToInt()}% · ${glassConfig.blurDp.roundToInt()}dp · Ref ${glassConfig.refraction.roundToInt()}",
                        style = SeeLutType.Caption.copy(color = Color.White.copy(alpha = 0.85f))
                    )
                }

                LiquidGlassCircleButton(
                    iconRes = R.drawable.ic_glass,
                    label = glassConfig.preset.label,
                    backdrop = previewBackdrop,
                    config = glassConfig,
                    onClick = {
                        val nextPreset = when (glassConfig.preset) {
                            GlassPreset.CLEAR -> GlassPreset.FROSTED
                            GlassPreset.FROSTED -> GlassPreset.BLUR
                            GlassPreset.BLUR, GlassPreset.CUSTOM -> GlassPreset.CLEAR
                        }
                        onConfigChange(GlassConfig.fromPreset(nextPreset))
                    },
                    sizeDp = 82.dp,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion
                )
            }
        }

        // Controls panel
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(
                        text = "Tampilan Kaca",
                        style = SeeLutType.Title.copy(color = palette.labelPrimary)
                    )
                    LiquidGlassButton(
                        label = "Reset",
                        backdrop = panelBackdrop,
                        config = glassConfig,
                        onClick = onReset,
                        iconRes = R.drawable.ic_reset,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(GlassPreset.CLEAR, GlassPreset.FROSTED, GlassPreset.BLUR).forEach { preset ->
                        val active = glassConfig.preset == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) palette.accent else palette.elevatedSurface)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
                                .clickable { onConfigChange(GlassConfig.fromPreset(preset)) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                BasicText(
                                    text = preset.label,
                                    style = SeeLutType.Callout.copy(
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                                BasicText(
                                    text = preset.subtitle,
                                    style = SeeLutType.Caption.copy(color = Color.White.copy(alpha = 0.78f))
                                )
                            }
                        }
                    }
                }
            }

            item {
                StudioCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LiquidGlassSlider(
                            label = "Transparansi",
                            value = glassConfig.transparency,
                            defaultValue = GlassConfig.Clear.transparency,
                            valueRange = 0f..1f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, transparency = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Blur",
                            value = glassConfig.blurDp,
                            defaultValue = GlassConfig.Clear.blurDp,
                            valueRange = 0f..40f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, blurDp = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${it.roundToInt()} dp" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Refraksi lensa",
                            value = glassConfig.refraction,
                            defaultValue = GlassConfig.Clear.refraction,
                            valueRange = 0f..100f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, refraction = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${it.roundToInt()}" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Lebar tepi",
                            value = glassConfig.rimWidthDp,
                            defaultValue = GlassConfig.Clear.rimWidthDp,
                            valueRange = 0f..3f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, rimWidthDp = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { String.format(java.util.Locale.US, "%.1f dp", it) },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Kilau tepi",
                            value = glassConfig.rimShine,
                            defaultValue = GlassConfig.Clear.rimShine,
                            valueRange = 0f..1f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, rimShine = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Dispersi warna",
                            value = glassConfig.chromaticDispersion,
                            defaultValue = GlassConfig.Clear.chromaticDispersion,
                            valueRange = 0f..1f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, chromaticDispersion = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                    }
                }
            }

            item {
                StudioCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(
                            text = "Warna tint",
                            style = SeeLutType.Footnote.copy(color = palette.labelPrimary, fontWeight = FontWeight.Medium)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val tints = listOf(
                                "Netral" to 0xFFFFFFFF.toInt(),
                                "Es" to 0xFF8CD3FF.toInt(),
                                "Amber" to 0xFFFFB76B.toInt(),
                                "Grafit" to 0xFF181A20.toInt()
                            )
                            tints.forEach { (name, argb) ->
                                val selected = glassConfig.tintColorArgb == argb
                                Row(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) palette.accent.copy(alpha = 0.25f) else palette.secondarySurface)
                                        .border(
                                            if (selected) 1.dp else 0.5.dp,
                                            if (selected) palette.accent else palette.hairline,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable {
                                            onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, tintColorArgb = argb))
                                        }
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(0.5.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                                    )
                                    BasicText(
                                        text = name,
                                        style = SeeLutType.Caption.copy(color = palette.labelPrimary)
                                    )
                                }
                            }
                        }

                        LiquidGlassSlider(
                            label = "Kekuatan tint",
                            value = glassConfig.tintStrength,
                            defaultValue = GlassConfig.Clear.tintStrength,
                            valueRange = 0f..0.6f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, tintStrength = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Saturasi latar",
                            value = glassConfig.backdropSaturation,
                            defaultValue = GlassConfig.Clear.backdropSaturation,
                            valueRange = 0.5f..2.0f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, backdropSaturation = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Radius sudut",
                            value = glassConfig.cornerRadiusDp,
                            defaultValue = GlassConfig.Clear.cornerRadiusDp,
                            valueRange = 4f..40f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, cornerRadiusDp = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${it.roundToInt()} dp" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Bayangan",
                            value = glassConfig.shadowStrength,
                            defaultValue = GlassConfig.Clear.shadowStrength,
                            valueRange = 0f..0.6f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, shadowStrength = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Kecepatan animasi",
                            value = glassConfig.animationSpeed,
                            defaultValue = GlassConfig.Clear.animationSpeed,
                            valueRange = 0.5f..1.5f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, animationSpeed = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { String.format(java.util.Locale.US, "%.2fx", it) },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Kelenturan",
                            value = glassConfig.springFlexibility,
                            defaultValue = GlassConfig.Clear.springFlexibility,
                            valueRange = 0.2f..1.0f,
                            onValueChange = { onConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, springFlexibility = it)) },
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
