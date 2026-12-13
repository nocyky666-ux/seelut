package com.seelut.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.seelut.app.R
import com.seelut.app.color.MaskParams
import com.seelut.app.color.MaskShapeType
import com.seelut.app.project.HistogramData
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassCircleButton
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType

@Composable
fun PhotoPreviewStage(
    previewBitmap: Bitmap?,
    histogram: HistogramData?,
    showHistogram: Boolean,
    splitEnabled: Boolean,
    splitPosition: Float,
    onSplitPositionChange: (Float) -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean,
    onPickMedia: () -> Unit,
    onToggleSplit: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleColorAccurate: () -> Unit,
    onExportClick: () -> Unit,
    modifier: Modifier = Modifier,
    pickButtonLabel: String = "Foto",
    mask: MaskParams = MaskParams(),
    onMaskCenterChange: ((Float, Float) -> Unit)? = null
) {
    val palette = LocalSeeLutColors.current
    val stageBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(if (colorAccurateMode) palette.neutralMatteCanvas else Color(0xFF060608))
            .statusBarsPadding()
    ) {
        // Pure unobstructed photo/video canvas recorded into stageBackdrop (glass bar sits OUTSIDE as sibling)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(stageBackdrop)
                .padding(top = 66.dp, bottom = 8.dp, start = 10.dp, end = 10.dp)
                .then(
                    if (splitEnabled) {
                        Modifier.pointerInput(splitEnabled) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val frac = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                                onSplitPositionChange(frac)
                            }
                        }
                    } else if (mask.type != MaskShapeType.NONE && onMaskCenterChange != null) {
                        Modifier.pointerInput(mask.type, onMaskCenterChange) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val nx = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                                val ny = (change.position.y / size.height.toFloat()).coerceIn(0.05f, 0.95f)
                                onMaskCenterChange(nx, ny)
                            }
                        }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            val imageBitmap = remember(previewBitmap) { previewBitmap?.asImageBitmap() }
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Preview media",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (mask.type != MaskShapeType.NONE && mask.showOverlay && !splitEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * mask.centerX
                    val cy = size.height * mask.centerY
                    drawCircle(
                        color = Color.White.copy(alpha = 0.9f),
                        radius = 8f,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2f)
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.7f),
                        start = Offset(cx - 16f, cy),
                        end = Offset(cx + 16f, cy),
                        strokeWidth = 1.5f
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.7f),
                        start = Offset(cx, cy - 16f),
                        end = Offset(cx, cy + 16f),
                        strokeWidth = 1.5f
                    )
                }
            }

            if (splitEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val x = size.width * splitPosition
                    drawLine(
                        color = Color.White.copy(alpha = 0.88f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 2f
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .clip(Capsule())
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BasicText("Asli", style = SeeLutType.Caption.copy(color = Color.White))
                    BasicText("Hasil", style = SeeLutType.Caption.copy(color = palette.accent))
                }
            }

            if (showHistogram && histogram != null) {
                HistogramOverlay(
                    histogram = histogram,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .width(148.dp)
                        .height(64.dp)
                )
            }
        }

        // Top floating functional bar (sibling outside stageBackdrop)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidGlassCircleButton(
                    iconRes = R.drawable.ic_add,
                    label = pickButtonLabel,
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    onClick = onPickMedia,
                    sizeDp = 54.dp,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion
                )
                LiquidGlassCircleButton(
                    iconRes = R.drawable.ic_compare,
                    label = "Banding",
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    onClick = onToggleSplit,
                    sizeDp = 54.dp,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion,
                    isAccent = splitEnabled
                )
                LiquidGlassCircleButton(
                    iconRes = R.drawable.ic_hsl,
                    label = "Scope",
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    onClick = onToggleHistogram,
                    sizeDp = 54.dp,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion,
                    isAccent = showHistogram
                )
                LiquidGlassCircleButton(
                    iconRes = R.drawable.ic_eye,
                    label = "Akurat",
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    onClick = onToggleColorAccurate,
                    sizeDp = 54.dp,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion,
                    isAccent = colorAccurateMode
                )
            }

            LiquidGlassCircleButton(
                iconRes = R.drawable.ic_export,
                label = "Export",
                backdrop = stageBackdrop,
                config = glassConfig,
                onClick = onExportClick,
                sizeDp = 54.dp,
                colorAccurateMode = colorAccurateMode,
                reduceMotion = reduceMotion,
                isAccent = true
            )
        }
    }
}

@Composable
private fun HistogramOverlay(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.65f))
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), shape)
            .padding(6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            fun drawChannel(bins: FloatArray, color: Color) {
                val path = Path()
                for (i in 0 until 256 step 2) {
                    val x = (i / 255f) * size.width
                    val y = size.height * (1f - bins[i].coerceIn(0f, 1f))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = color, style = Stroke(width = 1.6f))
            }
            drawChannel(histogram.luma, Color.White.copy(alpha = 0.65f))
            drawChannel(histogram.r, Color(0xFFFF453A).copy(alpha = 0.85f))
            drawChannel(histogram.g, Color(0xFF32D74B).copy(alpha = 0.85f))
            drawChannel(histogram.b, Color(0xFF0A84FF).copy(alpha = 0.85f))
        }
    }
}
