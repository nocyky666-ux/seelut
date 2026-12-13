package com.seelut.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.CurveChannel
import com.seelut.app.color.CurvePoint
import com.seelut.app.ui.theme.LocalSeeLutColors
import kotlin.math.hypot

@Composable
fun CurveEditorCanvas(
    channel: CurveChannel,
    points: List<CurvePoint>,
    onPointsChange: (List<CurvePoint>) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val strokeColor = when (channel) {
        CurveChannel.MASTER -> Color.White
        CurveChannel.RED -> Color(0xFFFF453A)
        CurveChannel.GREEN -> Color(0xFF32D74B)
        CurveChannel.BLUE -> Color(0xFF0A84FF)
    }
    var activeIndex by remember { mutableIntStateOf(-1) }
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF0D0D10))
            .border(0.5.dp, palette.hairline, shape)
            .pointerInput(channel, points) {
                detectTapGestures(
                    onDoubleTap = { pos ->
                        val nx = (pos.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - pos.y / size.height).coerceIn(0f, 1f)
                        val hit = findNearestPoint(points, nx, ny, 0.08f)
                        if (hit > 0 && hit < points.lastIndex) {
                            onPointsChange(points.toMutableList().apply { removeAt(hit) })
                        }
                    },
                    onTap = { pos ->
                        val nx = (pos.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - pos.y / size.height).coerceIn(0f, 1f)
                        val hit = findNearestPoint(points, nx, ny, 0.07f)
                        if (hit == -1 && points.size < 12) {
                            val updated = (points + CurvePoint(nx, ny)).sortedBy { it.x }
                            onPointsChange(updated)
                        }
                    }
                )
            }
            .pointerInput(channel, points) {
                detectDragGestures(
                    onDragStart = { start ->
                        val nx = (start.x / size.width).coerceIn(0f, 1f)
                        val ny = (1f - start.y / size.height).coerceIn(0f, 1f)
                        activeIndex = findNearestPoint(points, nx, ny, 0.12f)
                        if (activeIndex == -1 && points.size < 12) {
                            val inserted = (points + CurvePoint(nx, ny)).sortedBy { it.x }
                            onPointsChange(inserted)
                            activeIndex = inserted.indexOfFirst { it.x == nx && it.y == ny }
                        }
                    },
                    onDragEnd = { activeIndex = -1 },
                    onDragCancel = { activeIndex = -1 },
                    onDrag = { change, _ ->
                        change.consume()
                        val idx = activeIndex
                        if (idx in points.indices) {
                            val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                            val ny = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                            val minX = if (idx == 0) 0f else points[idx - 1].x + 0.02f
                            val maxX = if (idx == points.lastIndex) 1f else points[idx + 1].x - 0.02f
                            val clampedX = if (idx == 0) 0f else if (idx == points.lastIndex) 1f else nx.coerceIn(minX, maxX)
                            val mutable = points.toMutableList()
                            mutable[idx] = CurvePoint(clampedX, ny)
                            onPointsChange(mutable)
                        }
                    }
                )
            }
    ) {
        val lutBytes = remember(points) { ColorGradeParams.evaluateMonotoneCurve256(points) }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 4x4 subtle reference grid
            val gridColor = Color.White.copy(alpha = 0.09f)
            for (i in 1..3) {
                val x = w * (i / 4f)
                val y = h * (i / 4f)
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }

            // Diagonal identity line
            drawLine(
                color = Color.White.copy(alpha = 0.22f),
                start = Offset(0f, h),
                end = Offset(w, 0f),
                strokeWidth = 1.5f
            )

            // Evaluated monotone spline path
            val path = Path()
            for (i in 0 until 256) {
                val x = (i / 255f) * w
                val yVal = (lutBytes[i].toInt() and 0xFF) / 255f
                val y = (1f - yVal) * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = strokeColor, style = Stroke(width = 3.5f))

            // Control points
            points.forEach { pt ->
                val cx = pt.x * w
                val cy = (1f - pt.y) * h
                drawCircle(color = strokeColor, radius = 11f, center = Offset(cx, cy))
                drawCircle(color = Color(0xFF0D0D10), radius = 6f, center = Offset(cx, cy))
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
