package com.seelut.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.seelut.app.R
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.CurveChannel
import com.seelut.app.color.HslBandAdjustment
import com.seelut.app.color.HslBandName
import com.seelut.app.project.ExportImageFormat
import com.seelut.app.project.HistogramData
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassButton
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import java.util.Locale
import kotlin.math.roundToInt

private enum class PhotoToolSection(val label: String, val iconRes: Int) {
    BASIC("Dasar", R.drawable.ic_sliders),
    CURVES("Kurva", R.drawable.ic_curve),
    HSL("HSL", R.drawable.ic_hsl)
}

@Composable
fun PhotoEditorScreen(
    previewBitmap: Bitmap?,
    histogram: HistogramData?,
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    onResetAll: () -> Unit,
    onSaveProject: () -> Unit,
    onExportImage: (ExportImageFormat) -> Unit,
    showHistogram: Boolean,
    onToggleHistogram: () -> Unit,
    splitEnabled: Boolean,
    splitPosition: Float,
    onToggleSplit: () -> Unit,
    onSplitPositionChange: (Float) -> Unit,
    onPickPhoto: () -> Unit,
    onToggleColorAccurate: () -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean,
    exportMessage: String?,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    var activeSection by remember { mutableStateOf(PhotoToolSection.BASIC) }
    var activeCurveChannel by remember { mutableStateOf(CurveChannel.MASTER) }
    var activeHslBandIndex by remember { mutableIntStateOf(0) }
    var showExportPanel by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.baseBackground)
    ) {
        PhotoPreviewStage(
            previewBitmap = previewBitmap,
            histogram = histogram,
            showHistogram = showHistogram,
            splitEnabled = splitEnabled,
            splitPosition = splitPosition,
            onSplitPositionChange = onSplitPositionChange,
            backdrop = backdrop,
            glassConfig = glassConfig,
            colorAccurateMode = colorAccurateMode,
            reduceMotion = reduceMotion,
            onPickPhoto = onPickPhoto,
            onToggleSplit = onToggleSplit,
            onToggleHistogram = onToggleHistogram,
            onToggleColorAccurate = onToggleColorAccurate,
            onExportClick = { showExportPanel = !showExportPanel },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.47f)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.53f)
                .background(palette.elevatedSurface)
                .border(0.5.dp, palette.hairline, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        ) {
            // Section selector + Reset / Save actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PhotoToolSection.entries.forEach { section ->
                        val selected = section == activeSection
                        Row(
                            modifier = Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (selected) palette.accent else Color.Transparent)
                                .clickable { activeSection = section }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Image(
                                painter = painterResource(section.iconRes),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(Color.White),
                                modifier = Modifier.size(14.dp)
                            )
                            BasicText(
                                text = section.label,
                                style = SeeLutType.Caption.copy(
                                    color = Color.White,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.secondarySurface)
                            .clickable(onClick = onSaveProject)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText("Simpan", style = SeeLutType.Caption.copy(color = Color.White))
                    }
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.secondarySurface)
                            .clickable(onClick = onResetAll)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText("Reset", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                    }
                }
            }

            if (showExportPanel) {
                StudioCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText(
                            text = "Export foto resolusi penuh (shader yang sama)",
                            style = SeeLutType.Callout.copy(color = palette.labelPrimary, fontWeight = FontWeight.SemiBold)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportImageFormat.entries.forEach { fmt ->
                                LiquidGlassButton(
                                    label = fmt.ext.uppercase(Locale.US),
                                    backdrop = backdrop,
                                    config = glassConfig,
                                    onClick = {
                                        showExportPanel = false
                                        onExportImage(fmt)
                                    },
                                    isPrimaryAccent = fmt == ExportImageFormat.JPG,
                                    colorAccurateMode = colorAccurateMode,
                                    reduceMotion = reduceMotion,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            if (exportMessage != null) {
                BasicText(
                    text = exportMessage,
                    style = SeeLutType.Caption.copy(color = palette.accent),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            when (activeSection) {
                PhotoToolSection.BASIC -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item {
                            LiquidGlassSlider(
                                label = "Exposure",
                                value = grade.exposure,
                                defaultValue = 0f,
                                valueRange = -3f..3f,
                                onValueChange = { onGradeChange(grade.copy(exposure = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { String.format(Locale.US, "%+.2f EV", it) },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Brightness",
                                value = grade.brightness,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(brightness = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Contrast",
                                value = grade.contrast,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(contrast = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Highlights",
                                value = grade.highlights,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(highlights = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Shadows",
                                value = grade.shadows,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(shadows = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Whites",
                                value = grade.whites,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(whites = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Blacks",
                                value = grade.blacks,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(blacks = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Temperature",
                                value = grade.temperature,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(temperature = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Tint",
                                value = grade.tint,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(tint = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Saturation",
                                value = grade.saturation,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(saturation = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Vibrance",
                                value = grade.vibrance,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { onGradeChange(grade.copy(vibrance = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Fade",
                                value = grade.fade,
                                defaultValue = 0f,
                                valueRange = 0f..1f,
                                onValueChange = { onGradeChange(grade.copy(fade = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}%" },
                                colorAccurateMode = colorAccurateMode
                            )
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
                }

                PhotoToolSection.CURVES -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CurveChannel.entries.forEach { ch ->
                                        val selected = ch == activeCurveChannel
                                        Box(
                                            modifier = Modifier
                                                .height(40.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (selected) palette.accent else palette.secondarySurface)
                                                .clickable { activeCurveChannel = ch }
                                                .padding(horizontal = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            BasicText(ch.label, style = SeeLutType.Caption.copy(color = Color.White))
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.secondarySurface)
                                        .clickable {
                                            onGradeChange(
                                                grade.withCurve(activeCurveChannel, ColorGradeParams.defaultCurve())
                                            )
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicText("Reset", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                                }
                            }
                        }

                        item {
                            CurveEditorCanvas(
                                channel = activeCurveChannel,
                                points = grade.curveFor(activeCurveChannel),
                                onPointsChange = { updated ->
                                    onGradeChange(grade.withCurve(activeCurveChannel, updated))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                            )
                        }

                        item {
                            BasicText(
                                text = "Ketuk untuk tambah titik, geser untuk atur kurva, ketuk dua kali titik untuk hapus.",
                                style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                            )
                        }
                    }
                }

                PhotoToolSection.HSL -> {
                    val bands = HslBandName.entries
                    val currentBand = grade.hslBands.getOrElse(activeHslBandIndex) { HslBandAdjustment() }
                    val bandColors = listOf(
                        Color(0xFFFF3B30),
                        Color(0xFFFF9500),
                        Color(0xFFFFCC00),
                        Color(0xFF34C759),
                        Color(0xFF32ADE6),
                        Color(0xFF0A84FF),
                        Color(0xFFAF52DE),
                        Color(0xFFFF2D55)
                    )

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                bands.forEachIndexed { idx, band ->
                                    val selected = idx == activeHslBandIndex
                                    Row(
                                        modifier = Modifier
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) palette.accent.copy(alpha = 0.28f) else palette.secondarySurface)
                                            .border(
                                                if (selected) 1.dp else 0.5.dp,
                                                if (selected) palette.accent else palette.hairline,
                                                RoundedCornerShape(12.dp)
                                            )
                                            .clickable { activeHslBandIndex = idx }
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(bandColors[idx])
                                        )
                                        BasicText(
                                            text = band.label,
                                            style = SeeLutType.Caption.copy(color = Color.White)
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            val updateBand: (HslBandAdjustment) -> Unit = { next ->
                                val list = grade.hslBands.toMutableList()
                                list[activeHslBandIndex] = next
                                onGradeChange(grade.copy(hslBands = list))
                            }
                            LiquidGlassSlider(
                                label = "Hue (${bands[activeHslBandIndex].label})",
                                value = currentBand.hueShift,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { updateBand(currentBand.copy(hueShift = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 30).roundToInt()}°" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Saturation",
                                value = currentBand.satShift,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { updateBand(currentBand.copy(satShift = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                            LiquidGlassSlider(
                                label = "Luminance",
                                value = currentBand.lumShift,
                                defaultValue = 0f,
                                valueRange = -1f..1f,
                                onValueChange = { updateBand(currentBand.copy(lumShift = it)) },
                                backdrop = backdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}" },
                                colorAccurateMode = colorAccurateMode
                            )
                        }
                    }
                }
            }
        }
    }
}
