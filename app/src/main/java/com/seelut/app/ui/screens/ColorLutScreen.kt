package com.seelut.app.ui.screens

import android.graphics.Bitmap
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.seelut.app.color.Lut3D
import com.seelut.app.project.HistogramData
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassButton
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlin.math.roundToInt

@Composable
fun ColorLutScreen(
    previewBitmap: Bitmap?,
    histogram: HistogramData?,
    grade: ColorGradeParams,
    luts: List<Lut3D>,
    selectedLut: Lut3D?,
    onSelectLut: (Lut3D?) -> Unit,
    onLutIntensityChange: (Float) -> Unit,
    onMaskCenterChange: (Float, Float) -> Unit,
    onImportLutClick: () -> Unit,
    onExportCubeLut: (Int) -> Unit,
    showHistogram: Boolean,
    onToggleHistogram: () -> Unit,
    splitEnabled: Boolean,
    splitPosition: Float,
    onToggleSplit: () -> Unit,
    onSplitPositionChange: (Float) -> Unit,
    onPickPhoto: () -> Unit,
    onToggleColorAccurate: () -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean,
    statusMessage: String?,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val panelBackdrop = rememberCanvasBackdrop { drawRect(palette.elevatedSurface) }
    var showMakeLutDialog by remember { mutableStateOf(false) }
    var selectedCubeSize by remember { mutableIntStateOf(33) }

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
            onPickMedia = onPickPhoto,
            onToggleSplit = onToggleSplit,
            onToggleHistogram = onToggleHistogram,
            onToggleColorAccurate = onToggleColorAccurate,
            onExportClick = { showMakeLutDialog = true },
            pickButtonLabel = "Foto",
            mask = grade.mask,
            onMaskCenterChange = onMaskCenterChange,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.46f)
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.54f)
                .background(palette.elevatedSurface)
                .border(0.5.dp, palette.hairline, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        BasicText(
                            text = "LUT Engine",
                            style = SeeLutType.Title.copy(color = palette.labelPrimary)
                        )
                        BasicText(
                            text = "Format .cube, .3dl, .look, Hald PNG",
                            style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            label = "Import",
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            onClick = onImportLutClick,
                            iconRes = R.drawable.ic_add,
                            colorAccurateMode = colorAccurateMode,
                            reduceMotion = reduceMotion
                        )
                        LiquidGlassButton(
                            label = "Make LUT",
                            backdrop = panelBackdrop,
                            config = glassConfig,
                            onClick = { showMakeLutDialog = true },
                            isPrimaryAccent = true,
                            colorAccurateMode = colorAccurateMode,
                            reduceMotion = reduceMotion
                        )
                    }
                }
            }

            if (statusMessage != null) {
                item {
                    BasicText(
                        text = statusMessage,
                        style = SeeLutType.Caption.copy(color = palette.accent)
                    )
                }
            }

            if (showMakeLutDialog) {
                item {
                    StudioCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            BasicText(
                                text = "Export Grade ke File .cube",
                                style = SeeLutType.Headline.copy(color = palette.labelPrimary)
                            )
                            BasicText(
                                text = "Batas teknis: mask, blur, grain, sharpen, vignette, halation, dan noise reduction tidak dapat dimasukkan ke dalam LUT 3D.",
                                style = SeeLutType.Footnote.copy(color = Color(0xFFFFD60A))
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(17, 33, 65).forEach { sz ->
                                    val active = sz == selectedCubeSize
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (active) palette.accent else palette.secondarySurface)
                                            .clickable { selectedCubeSize = sz },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        BasicText(
                                            text = "${sz}x${sz}x${sz}",
                                            style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LiquidGlassButton(
                                    label = "Batal",
                                    backdrop = panelBackdrop,
                                    config = glassConfig,
                                    onClick = { showMakeLutDialog = false },
                                    colorAccurateMode = colorAccurateMode,
                                    reduceMotion = reduceMotion,
                                    modifier = Modifier.weight(1f)
                                )
                                LiquidGlassButton(
                                    label = "Simpan .cube",
                                    backdrop = panelBackdrop,
                                    config = glassConfig,
                                    onClick = {
                                        showMakeLutDialog = false
                                        onExportCubeLut(selectedCubeSize)
                                    },
                                    isPrimaryAccent = true,
                                    colorAccurateMode = colorAccurateMode,
                                    reduceMotion = reduceMotion,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            item {
                LiquidGlassSlider(
                    label = "Intensitas LUT",
                    value = grade.lutIntensity,
                    defaultValue = 1f,
                    valueRange = 0f..1f,
                    onValueChange = onLutIntensityChange,
                    backdrop = panelBackdrop,
                    config = glassConfig,
                    valueFormatter = { "${(it * 100).roundToInt()}%" },
                    colorAccurateMode = colorAccurateMode
                )
            }

            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        val isNone = selectedLut == null
                        LutCard(
                            title = "Tanpa LUT",
                            category = "Original",
                            sizeLabel = "Pass-through",
                            selected = isNone,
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

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
fun LutCard(
    title: String,
    category: String,
    sizeLabel: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalSeeLutColors.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .size(width = 136.dp, height = 92.dp)
            .clip(shape)
            .background(if (selected) palette.accent.copy(alpha = 0.24f) else palette.secondarySurface)
            .border(
                if (selected) 1.2.dp else 0.5.dp,
                if (selected) palette.accent else palette.hairline,
                shape
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = category,
                style = SeeLutType.Caption.copy(color = if (selected) palette.accent else palette.labelSecondary)
            )
            if (selected) {
                Image(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = "Aktif",
                    colorFilter = ColorFilter.tint(palette.accent),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Column {
            BasicText(
                text = title,
                style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                maxLines = 1
            )
            BasicText(
                text = sizeLabel,
                style = SeeLutType.Caption.copy(color = palette.labelTertiary)
            )
        }
    }
}
