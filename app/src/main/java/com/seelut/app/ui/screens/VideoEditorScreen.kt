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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.seelut.app.R
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.CurveChannel
import com.seelut.app.color.Lut3D
import com.seelut.app.project.HistogramData
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassButton
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import java.util.Locale
import kotlin.math.roundToInt

private enum class VideoGradeTab(val label: String, val iconRes: Int) {
    WHEELS("Roda", R.drawable.ic_color),
    MASK("Mask", R.drawable.ic_mask),
    BASIC("Dasar", R.drawable.ic_sliders),
    CURVES("Kurva", R.drawable.ic_curve),
    HSL("HSL", R.drawable.ic_hsl),
    LUT("LUT", R.drawable.ic_photo)
}

@Composable
fun VideoEditorScreen(
    previewBitmap: Bitmap?,
    histogram: HistogramData?,
    videoDurationMs: Long,
    positionMs: Long,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onPickVideo: () -> Unit,
    onUseSampleVideo: () -> Unit,
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    luts: List<Lut3D>,
    selectedLut: Lut3D?,
    onSelectLut: (Lut3D?) -> Unit,
    onResetAll: () -> Unit,
    onExportVideo: () -> Unit,
    exportProgress: Float?,
    statusMessage: String?,
    showHistogram: Boolean,
    onToggleHistogram: () -> Unit,
    splitEnabled: Boolean,
    splitPosition: Float,
    onToggleSplit: () -> Unit,
    onSplitPositionChange: (Float) -> Unit,
    onToggleColorAccurate: () -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val panelBackdrop = rememberCanvasBackdrop { drawRect(palette.elevatedSurface) }
    var activeTab by remember { mutableStateOf(VideoGradeTab.WHEELS) }
    var activeCurveChannel by remember { mutableStateOf(CurveChannel.MASTER) }
    var activeHslBandIndex by remember { mutableIntStateOf(0) }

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
            glassConfig = glassConfig,
            colorAccurateMode = colorAccurateMode,
            reduceMotion = reduceMotion,
            onPickMedia = onPickVideo,
            onToggleSplit = onToggleSplit,
            onToggleHistogram = onToggleHistogram,
            onToggleColorAccurate = onToggleColorAccurate,
            onExportClick = onExportVideo,
            pickButtonLabel = "Video",
            mask = grade.mask,
            onMaskCenterChange = { cx, cy ->
                onGradeChange(grade.copy(mask = grade.mask.copy(centerX = cx, centerY = cy)))
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.42f)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.58f)
                .background(palette.elevatedSurface)
                .border(0.5.dp, palette.hairline, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        ) {
            // Transport + Timeline scrubber bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = if (isPlaying) "Jeda" else "Putar",
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    LiquidGlassSlider(
                        label = "Timeline Video",
                        value = positionMs.toFloat(),
                        defaultValue = 0f,
                        valueRange = 0f..videoDurationMs.coerceAtLeast(100L).toFloat(),
                        onValueChange = { onSeekMs(it.toLong()) },
                        backdrop = panelBackdrop,
                        config = glassConfig,
                        valueFormatter = {
                            String.format(
                                Locale.US,
                                "%.2fs / %.2fs",
                                it / 1000f,
                                videoDurationMs / 1000f
                            )
                        },
                        colorAccurateMode = colorAccurateMode
                    )
                }

                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.secondarySurface)
                        .clickable(onClick = onUseSampleVideo)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("Sampel", style = SeeLutType.Caption.copy(color = Color.White))
                }
            }

            if (exportProgress != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        text = "Merender MP4 + Audio...",
                        style = SeeLutType.Caption.copy(color = palette.accent)
                    )
                    BasicText(
                        text = "${(exportProgress * 100).roundToInt()}%",
                        style = SeeLutType.Caption.copy(color = palette.accent, fontWeight = FontWeight.SemiBold)
                    )
                }
            } else if (statusMessage != null) {
                BasicText(
                    text = statusMessage,
                    style = SeeLutType.Caption.copy(color = palette.accent),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            // Grading tool tabs: Roda, Mask, Dasar, Kurva, HSL, LUT
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VideoGradeTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (selected) palette.accent else Color.Transparent)
                                .clickable { activeTab = tab }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Image(
                                painter = painterResource(tab.iconRes),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(Color.White),
                                modifier = Modifier.size(14.dp)
                            )
                            BasicText(
                                text = tab.label,
                                style = SeeLutType.Caption.copy(
                                    color = Color.White,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .height(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(palette.secondarySurface)
                        .clickable(onClick = onResetAll)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("Reset", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                }
            }

            when (activeTab) {
                VideoGradeTab.WHEELS -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp)
                    ) {
                        item {
                            ColorWheelPanel(
                                grade = grade,
                                onGradeChange = onGradeChange,
                                backdrop = panelBackdrop,
                                glassConfig = glassConfig,
                                colorAccurateMode = colorAccurateMode
                            )
                        }
                    }
                }

                VideoGradeTab.MASK -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp)
                    ) {
                        item {
                            MaskEditorPanel(
                                mask = grade.mask,
                                onMaskChange = { nextMask -> onGradeChange(grade.copy(mask = nextMask)) },
                                backdrop = panelBackdrop,
                                glassConfig = glassConfig,
                                colorAccurateMode = colorAccurateMode
                            )
                        }
                    }
                }

                VideoGradeTab.BASIC -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp)
                    ) {
                        item {
                            BasicAdjustmentsSliders(
                                grade = grade,
                                onGradeChange = onGradeChange,
                                backdrop = panelBackdrop,
                                glassConfig = glassConfig,
                                colorAccurateMode = colorAccurateMode
                            )
                        }
                    }
                }

                VideoGradeTab.CURVES -> {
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
                                                .height(38.dp)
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
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.secondarySurface)
                                        .clickable {
                                            onGradeChange(grade.withCurve(activeCurveChannel, ColorGradeParams.defaultCurve()))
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
                                    .height(190.dp)
                            )
                        }
                    }
                }

                VideoGradeTab.HSL -> {
                    HslMixerSection(
                        grade = grade,
                        activeBandIndex = activeHslBandIndex,
                        onSelectBand = { activeHslBandIndex = it },
                        onGradeChange = onGradeChange,
                        backdrop = panelBackdrop,
                        glassConfig = glassConfig,
                        colorAccurateMode = colorAccurateMode
                    )
                }

                VideoGradeTab.LUT -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            LiquidGlassSlider(
                                label = "Intensitas LUT Video",
                                value = grade.lutIntensity,
                                defaultValue = 1f,
                                valueRange = 0f..1f,
                                onValueChange = { onGradeChange(grade.copy(lutIntensity = it)) },
                                backdrop = panelBackdrop,
                                config = glassConfig,
                                valueFormatter = { "${(it * 100).roundToInt()}%" },
                                colorAccurateMode = colorAccurateMode
                            )
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                item {
                                    LutCard(
                                        title = "Tanpa LUT",
                                        category = "Original",
                                        sizeLabel = "Pass-through",
                                        selected = selectedLut == null,
                                        onClick = { onSelectLut(null) }
                                    )
                                }
                                items(luts, key = { it.id }) { lut ->
                                    LutCard(
                                        title = lut.title,
                                        category = lut.category,
                                        sizeLabel = "${lut.size}³",
                                        selected = selectedLut?.id == lut.id,
                                        onClick = { onSelectLut(lut) }
                                    )
                                }
                            }
                        }
                        item {
                            StudioCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BasicText(
                                        text = "Export Video H.264 MP4 + Mask",
                                        style = SeeLutType.Footnote.copy(color = palette.labelPrimary)
                                    )
                                    LiquidGlassButton(
                                        label = "Render MP4",
                                        backdrop = panelBackdrop,
                                        config = glassConfig,
                                        onClick = onExportVideo,
                                        isPrimaryAccent = true,
                                        colorAccurateMode = colorAccurateMode,
                                        reduceMotion = reduceMotion
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
    }
}
