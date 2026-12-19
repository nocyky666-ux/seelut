package com.seelut.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.seelut.app.R
import com.seelut.app.color.*
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import java.util.Locale
import kotlin.math.hypot

@Composable
fun PeekLutCurvesPanel(
    grade: ColorGradeParams,
    scopes: ScopesData,
    onGradeChange: (ColorGradeParams) -> Unit,
    onShowInfo: (String, String) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig
) {
    val palette = LocalSeeLutColors.current
    var curveMode by remember { mutableStateOf(CurveMode.CUSTOM) }
    var channel by remember { mutableStateOf(CurveChannel.MASTER) }
    var selectedPtIdx by remember { mutableIntStateOf(0) }

    val activePoints = if (curveMode == CurveMode.CUSTOM) {
        grade.curveFor(channel)
    } else {
        grade.secondaryCurveFor(curveMode)
    }
    val safeIdx = selectedPtIdx.coerceIn(0, (activePoints.size - 1).coerceAtLeast(0))
    val currentPt = activePoints.getOrNull(safeIdx) ?: CurvePoint(0f, 0f)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Header: Title + Eye bypass + Reset + Info
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = "Curves",
                style = SeeLutType.Headline.copy(color = Color.White)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (grade.curvesBypassed) palette.destructive.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f))
                        .clickable { onGradeChange(grade.copy(curvesBypassed = !grade.curvesBypassed)) },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_eye),
                        contentDescription = "Toggle Curves",
                        colorFilter = ColorFilter.tint(if (grade.curvesBypassed) palette.labelTertiary else Color.White),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable {
                            onGradeChange(
                                grade.copy(
                                    masterCurve = ColorGradeParams.defaultCurve(),
                                    redCurve = ColorGradeParams.defaultCurve(),
                                    greenCurve = ColorGradeParams.defaultCurve(),
                                    blueCurve = ColorGradeParams.defaultCurve(),
                                    hueVsHueCurve = ColorGradeParams.defaultSecondaryCurve(),
                                    hueVsSatCurve = ColorGradeParams.defaultSecondaryCurve(),
                                    hueVsLumCurve = ColorGradeParams.defaultSecondaryCurve(),
                                    lumVsSatCurve = ColorGradeParams.defaultSecondaryCurve(),
                                    curvesBypassed = false
                                )
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_reset),
                        contentDescription = "Reset Curves",
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable {
                            onShowInfo(
                                "Curves",
                                "Custom curves adjust tonal response per channel (Y/R/G/B). Secondary curves (Hue Vs Hue/Sat/Lum, Lum Vs Sat) sculpt specific color ranges with smooth spline control."
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_info),
                        contentDescription = "Curves Info",
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Mode Pills: Custom | Hue Vs Hue | Hue Vs Sat | Hue Vs Lum | Lum Vs Sat
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CurveMode.entries.forEach { mode ->
                val selected = mode == curveMode
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
                        .border(
                            0.6.dp,
                            if (selected) Color.White.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.1f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable {
                            curveMode = mode
                            selectedPtIdx = 0
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    BasicText(
                        text = mode.label,
                        style = SeeLutType.Caption.copy(
                            color = if (selected) Color.White else palette.labelSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                }
            }
        }

        // Sub-row for Custom channels & Splines +/-
        if (curveMode == CurveMode.CUSTOM) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CurveChannel.entries.forEach { ch ->
                        val active = ch == channel
                        val chColor = when (ch) {
                            CurveChannel.MASTER -> Color.White.copy(alpha = 0.22f)
                            CurveChannel.RED -> Color(0xFFB33834)
                            CurveChannel.GREEN -> Color(0xFF2E8D46)
                            CurveChannel.BLUE -> Color(0xFF2860B8)
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) chColor else Color.White.copy(alpha = 0.07f))
                                .border(
                                    0.8.dp,
                                    if (active) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    channel = ch
                                    selectedPtIdx = 0
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            BasicText(
                                text = ch.label,
                                style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("Splines", style = SeeLutType.Caption.copy(color = palette.labelTertiary))
                    BasicText(
                        text = "+",
                        style = SeeLutType.Headline.copy(color = palette.accent),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                if (activePoints.size >= 2) {
                                    var bestSeg = 0
                                    var bestGap = 0f
                                    for (i in 0 until activePoints.lastIndex) {
                                        val gap = activePoints[i + 1].x - activePoints[i].x
                                        if (gap > bestGap) {
                                            bestGap = gap
                                            bestSeg = i
                                        }
                                    }
                                    if (bestGap > 0.04f) {
                                        val mx = (activePoints[bestSeg].x + activePoints[bestSeg + 1].x) * 0.5f
                                        val my = (activePoints[bestSeg].y + activePoints[bestSeg + 1].y) * 0.5f
                                        val next = (activePoints + CurvePoint(mx, my)).sortedBy { it.x }
                                        onGradeChange(grade.withCurve(channel, next))
                                        selectedPtIdx = next.indexOfFirst { kotlin.math.abs(it.x - mx) < 1e-4f }.coerceAtLeast(0)
                                    }
                                }
                            }
                            .padding(horizontal = 6.dp)
                    )
                    BasicText(
                        text = "-",
                        style = SeeLutType.Headline.copy(color = if (activePoints.size > 2) Color.White else palette.labelTertiary),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = activePoints.size > 2 && safeIdx in 1 until activePoints.lastIndex) {
                                val next = activePoints.toMutableList().apply { removeAt(safeIdx) }
                                onGradeChange(grade.withCurve(channel, next))
                                selectedPtIdx = (safeIdx - 1).coerceAtLeast(0)
                            }
                            .padding(horizontal = 6.dp)
                    )
                }
            }
        }

        // Curve Graph + Right Input/Output numeric cards (matching PeekLUT 205631)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurveEditorCanvas(
                mode = curveMode,
                channel = channel,
                points = activePoints,
                scopes = scopes,
                onPointsChange = { pts ->
                    if (curveMode == CurveMode.CUSTOM) {
                        onGradeChange(grade.withCurve(channel, pts))
                    } else {
                        onGradeChange(grade.withSecondaryCurve(curveMode, pts))
                    }
                },
                onPointSelected = { idx -> selectedPtIdx = idx },
                modifier = Modifier
                    .weight(1f)
                    .height(152.dp)
            )
            Column(
                modifier = Modifier.width(68.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText("Input", style = SeeLutType.Caption.copy(color = palette.labelSecondary, fontSize = 11.sp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            String.format(Locale.US, "%.2f", currentPt.x),
                            style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText("Output", style = SeeLutType.Caption.copy(color = palette.labelSecondary, fontSize = 11.sp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            String.format(Locale.US, "%.2f", currentPt.y),
                            style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CurveEditorCanvas(
    channel: CurveChannel,
    points: List<CurvePoint>,
    onPointsChange: (List<CurvePoint>) -> Unit,
    modifier: Modifier = Modifier,
    mode: CurveMode = CurveMode.CUSTOM,
    scopes: ScopesData? = null,
    onPointSelected: (Int) -> Unit = {}
) {
    val palette = LocalSeeLutColors.current
    val strokeColor = if (mode != CurveMode.CUSTOM) Color.White else when (channel) {
        CurveChannel.MASTER -> Color.White
        CurveChannel.RED -> Color(0xFFFF453A)
        CurveChannel.GREEN -> Color(0xFF32D74B)
        CurveChannel.BLUE -> Color(0xFF0A84FF)
    }
    var activeIndex by remember { mutableIntStateOf(-1) }
    val latestPoints by rememberUpdatedState(points)
    val latestOnChange by rememberUpdatedState(onPointsChange)
    val latestOnSelect by rememberUpdatedState(onPointSelected)
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF0A0B0E))
            .border(0.6.dp, palette.hairline, shape)
            .pointerInput(channel, mode) {
                detectTapGestures(
                    onDoubleTap = { pos ->
                        val cur = latestPoints
                        val nx = (pos.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - pos.y / size.height).coerceIn(0f, 1f)
                        val hit = findNearestPoint(cur, nx, ny, 0.08f)
                        if (mode == CurveMode.CUSTOM) {
                            if (hit > 0 && hit < cur.lastIndex) {
                                latestOnChange(cur.toMutableList().apply { removeAt(hit) })
                            } else if (hit == -1) {
                                latestOnChange((cur + CurvePoint(nx, ny)).sortedBy { it.x })
                            }
                        } else if (hit >= 0) {
                            latestOnChange(cur.toMutableList().apply { this[hit] = this[hit].copy(y = 0.5f) })
                        }
                    },
                    onTap = { pos ->
                        val cur = latestPoints
                        val nx = (pos.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - pos.y / size.height).coerceIn(0f, 1f)
                        val hit = findNearestPoint(cur, nx, ny, 0.09f)
                        if (hit >= 0) {
                            latestOnSelect(hit)
                        } else if (mode == CurveMode.CUSTOM) {
                            val next = (cur + CurvePoint(nx, ny)).sortedBy { it.x }
                            latestOnChange(next)
                            latestOnSelect(next.indexOfFirst { kotlin.math.abs(it.x - nx) < 1e-3f }.coerceAtLeast(0))
                        }
                    }
                )
            }
            .pointerInput(channel, mode) {
                var current = mutableListOf<CurvePoint>()
                detectDragGestures(
                    onDragStart = { start ->
                        current = latestPoints.toMutableList()
                        val nx = (start.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - start.y / size.height).coerceIn(0f, 1f)
                        val nearest = findNearestPoint(current, nx, ny, 0.14f)
                        if (nearest >= 0) {
                            activeIndex = nearest
                            latestOnSelect(nearest)
                        } else if (mode == CurveMode.CUSTOM) {
                            current.add(CurvePoint(nx, ny))
                            current.sortBy { it.x }
                            activeIndex = current.indexOfFirst { it.x == nx && it.y == ny }
                            latestOnSelect(activeIndex.coerceAtLeast(0))
                            latestOnChange(current.toList())
                        }
                    },
                    onDragEnd = { activeIndex = -1 },
                    onDragCancel = { activeIndex = -1 },
                    onDrag = { change, _ ->
                        change.consume()
                        val idx = activeIndex
                        if (idx !in current.indices) return@detectDragGestures
                        val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        if (mode != CurveMode.CUSTOM) {
                            current[idx] = current[idx].copy(y = ny)
                        } else {
                            val minX = if (idx == 0) 0f else current[idx - 1].x + 0.02f
                            val maxX = if (idx == current.lastIndex) 1f else current[idx + 1].x - 0.02f
                            val clampedX = when (idx) {
                                0 -> nx.coerceIn(0f, (current[1].x - 0.05f).coerceAtLeast(0.02f))
                                current.lastIndex -> nx.coerceIn((current[idx - 1].x + 0.05f).coerceAtMost(0.98f), 1f)
                                else -> nx.coerceIn(minX, maxX)
                            }
                            current[idx] = CurvePoint(clampedX, ny)
                        }
                        latestOnChange(current.toList())
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Spectral Hue or Luma background for secondary curves
            if (mode == CurveMode.HUE_VS_HUE || mode == CurveMode.HUE_VS_SAT || mode == CurveMode.HUE_VS_LUM) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color(0xFFFF3B30).copy(alpha = 0.24f),
                            Color(0xFFFFCC00).copy(alpha = 0.24f),
                            Color(0xFF34C759).copy(alpha = 0.24f),
                            Color(0xFF00C7BE).copy(alpha = 0.24f),
                            Color(0xFF0A84FF).copy(alpha = 0.24f),
                            Color(0xFFAF52DE).copy(alpha = 0.24f),
                            Color(0xFFFF3B30).copy(alpha = 0.24f)
                        )
                    )
                )
            } else if (mode == CurveMode.LUM_VS_SAT) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Black.copy(alpha = 0.5f), Color.White.copy(alpha = 0.25f))
                    )
                )
            }

            // Live RGB histogram underlay behind Custom curves
            if (mode == CurveMode.CUSTOM && scopes != null) {
                fun drawFill(bins: FloatArray, c: Color) {
                    val p = Path()
                    p.moveTo(0f, h)
                    for (i in bins.indices) {
                        val x = i / (bins.size - 1f) * w
                        val y = h - bins[i].coerceIn(0f, 1f) * h * 0.78f
                        p.lineTo(x, y)
                    }
                    p.lineTo(w, h)
                    p.close()
                    drawPath(p, c)
                }
                drawFill(scopes.histRed, Color(0xFFFF453A).copy(alpha = 0.16f))
                drawFill(scopes.histGreen, Color(0xFF32D74B).copy(alpha = 0.16f))
                drawFill(scopes.histBlue, Color(0xFF0A84FF).copy(alpha = 0.16f))
            }

            for (i in 1..3) {
                val x = w * (i / 4f)
                val y = h * (i / 4f)
                drawLine(Color.White.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, h), strokeWidth = 0.8f)
                drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, y), Offset(w, y), strokeWidth = 0.8f)
            }

            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            if (mode == CurveMode.CUSTOM) {
                drawLine(Color.White.copy(alpha = 0.18f), Offset(0f, h), Offset(w, 0f), strokeWidth = 1f, pathEffect = dash)
            } else {
                drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f, pathEffect = dash)
            }

            val table = if (mode == CurveMode.CUSTOM) {
                ColorGradeParams.evaluateMonotoneCurve256(points)
            } else {
                ColorGradeParams.evaluateSecondaryCurve256(points)
            }
            val curvePath = Path()
            for (i in 0 until 256) {
                val x = (i / 255f) * w
                val yNorm = (table[i].toInt() and 0xFF) / 255f
                val y = h - yNorm * h
                if (i == 0) curvePath.moveTo(x, y) else curvePath.lineTo(x, y)
            }
            drawPath(curvePath, strokeColor, style = Stroke(width = 2.4.dp.toPx()))

            points.forEachIndexed { idx, pt ->
                val center = Offset(pt.x * w, (1f - pt.y) * h)
                val isSelected = idx == activeIndex
                drawCircle(strokeColor.copy(alpha = 0.3f), radius = if (isSelected) 11.dp.toPx() else 7.dp.toPx(), center = center)
                drawCircle(Color.White, radius = if (isSelected) 5.5.dp.toPx() else 4.2.dp.toPx(), center = center)
            }
        }
    }
}

private fun findNearestPoint(points: List<CurvePoint>, x: Float, y: Float, maxDist: Float): Int {
    var bestIdx = -1
    var bestDist = maxDist
    points.forEachIndexed { idx, pt ->
        val d = hypot(pt.x - x, pt.y - y)
        if (d < bestDist) {
            bestDist = d
            bestIdx = idx
        }
    }
    return bestIdx
}
