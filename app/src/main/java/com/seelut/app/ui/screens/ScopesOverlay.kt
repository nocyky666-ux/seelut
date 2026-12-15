package com.seelut.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seelut.app.color.ScopeMode
import com.seelut.app.color.ScopesData

@Composable
fun FloatingScopeWidget(
    scopes: ScopesData,
    mode: ScopeMode,
    onCycleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (mode == ScopeMode.HIDDEN) return

    Box(
        modifier = modifier
            .width(148.dp)
            .height(66.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.42f))
            .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
            .clickable(onClick = onCycleMode)
            .padding(4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
            for (frac in listOf(0.25f, 0.5f, 0.75f)) {
                drawLine(
                    Color.White.copy(alpha = 0.16f),
                    Offset(w * frac, 0f),
                    Offset(w * frac, h),
                    strokeWidth = 0.8.dp.toPx(),
                    pathEffect = dash
                )
            }
            when (mode) {
                ScopeMode.HISTOGRAM -> {
                    fun drawCurve(bins: FloatArray, stroke: Color, fill: Color?) {
                        val n = bins.size
                        val path = Path()
                        val strokePath = Path()
                        path.moveTo(0f, h)
                        for (i in 0 until n) {
                            val x = i / (n - 1f) * w
                            val y = h - bins[i].coerceIn(0f, 1f) * (h * 0.92f)
                            path.lineTo(x, y)
                            if (i == 0) strokePath.moveTo(x, y) else strokePath.lineTo(x, y)
                        }
                        path.lineTo(w, h)
                        path.close()
                        if (fill != null) drawPath(path, fill)
                        drawPath(strokePath, stroke, style = Stroke(width = 1.2.dp.toPx()))
                    }
                    drawCurve(scopes.histLuma, Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.18f))
                    drawCurve(scopes.histRed, Color(0xFFFF4D4D), null)
                    drawCurve(scopes.histGreen, Color(0xFF3FD968), null)
                    drawCurve(scopes.histBlue, Color(0xFF4C8DFF), null)
                }

                ScopeMode.WAVEFORM -> {
                    val cols = 48
                    val rows = 32
                    val cellW = w / cols
                    val cellH = h / rows
                    for (c in 0 until cols) {
                        for (r in 0 until rows) {
                            val v = scopes.waveLuma[c * rows + r]
                            if (v > 0.05f) {
                                drawRect(
                                    color = Color(0xFFE8F6FF).copy(alpha = v.coerceIn(0.12f, 0.9f)),
                                    topLeft = Offset(c * cellW, h - (r + 1) * cellH),
                                    size = Size(cellW + 0.5f, cellH + 0.5f)
                                )
                            }
                        }
                    }
                }

                ScopeMode.PARADE -> {
                    val chW = w / 3f
                    val cols = 24
                    val rows = 32
                    val cellW = chW / cols
                    val cellH = h / rows
                    val channels = listOf(
                        Triple(scopes.paradeRed, Color(0xFFFF5555), 0f),
                        Triple(scopes.paradeGreen, Color(0xFF42E66C), chW),
                        Triple(scopes.paradeBlue, Color(0xFF4D94FF), chW * 2f)
                    )
                    for ((arr, colr, startX) in channels) {
                        for (c in 0 until cols) {
                            for (r in 0 until rows) {
                                val v = arr[c * rows + r]
                                if (v > 0.05f) {
                                    drawRect(
                                        color = colr.copy(alpha = v.coerceIn(0.15f, 0.9f)),
                                        topLeft = Offset(startX + c * cellW, h - (r + 1) * cellH),
                                        size = Size(cellW + 0.5f, cellH + 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }

                ScopeMode.VECTORSCOPE -> {
                    val radius = minOf(w, h) * 0.45f
                    val center = Offset(w * 0.5f, h * 0.5f)
                    drawCircle(
                        Color.White.copy(alpha = 0.25f),
                        radius = radius,
                        center = center,
                        style = Stroke(0.8.dp.toPx())
                    )
                    // Skin-tone I-line reticle
                    drawLine(
                        Color(0xFFFFB74D).copy(alpha = 0.45f),
                        center,
                        Offset(center.x + radius * 0.48f, center.y - radius * 0.85f),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    val dim = 48
                    val dotW = (radius * 2f) / dim
                    for (py in 0 until dim) {
                        for (px in 0 until dim) {
                            val v = scopes.vectorscope[py * dim + px]
                            if (v > 0.04f) {
                                val nx = px / (dim - 1f) * 2f - 1f
                                val ny = py / (dim - 1f) * 2f - 1f
                                drawRect(
                                    color = Color(0xFF4BE0FF).copy(alpha = v.coerceIn(0.18f, 0.95f)),
                                    topLeft = Offset(center.x + nx * radius - dotW * 0.5f, center.y + ny * radius - dotW * 0.5f),
                                    size = Size(dotW + 0.8f, dotW + 0.8f)
                                )
                            }
                        }
                    }
                }

                ScopeMode.HIDDEN -> Unit
            }
        }
        BasicText(
            text = mode.label,
            style = androidx.compose.ui.text.TextStyle(
                color = Color.White.copy(alpha = 0.60f),
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium
            ),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 3.dp)
        )
    }
}
