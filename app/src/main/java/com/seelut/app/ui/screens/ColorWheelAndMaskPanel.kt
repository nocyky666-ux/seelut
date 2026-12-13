package com.seelut.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.ColorWheelRole
import com.seelut.app.color.ColorWheelValue
import com.seelut.app.color.MaskParams
import com.seelut.app.color.MaskShapeType
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Interactive Lift / Gamma / Gain / Offset Color Wheel editor shared by Photo & Video grading.
 */
@Composable
fun ColorWheelPanel(
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    var activeRole by remember { mutableStateOf(ColorWheelRole.LIFT) }
    val currentWheel = grade.wheelFor(activeRole)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.secondarySurface)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ColorWheelRole.entries.forEach { role ->
                    val active = role == activeRole
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) palette.accent else Color.Transparent)
                            .clickable { activeRole = role }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = role.label,
                            style = SeeLutType.Caption.copy(
                                color = Color.White,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            )
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.secondarySurface)
                    .clickable {
                        onGradeChange(grade.withWheel(activeRole, ColorWheelValue()))
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText("Reset", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
            }
        }

        StudioCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ColorWheelDisc(
                    value = currentWheel,
                    onChange = { next -> onGradeChange(grade.withWheel(activeRole, next)) },
                    onDoubleTapReset = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onGradeChange(grade.withWheel(activeRole, currentWheel.copy(r = 0f, g = 0f, b = 0f)))
                    },
                    modifier = Modifier.size(188.dp)
                )

                BasicText(
                    text = String.format(
                        Locale.US,
                        "%s · R %+.2f  G %+.2f  B %+.2f  (ketuk 2x tengah untuk reset)",
                        activeRole.label,
                        currentWheel.r,
                        currentWheel.g,
                        currentWheel.b
                    ),
                    style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                )

                LiquidGlassSlider(
                    label = "${activeRole.label} Master Luma",
                    value = currentWheel.luma,
                    defaultValue = 0f,
                    valueRange = -1f..1f,
                    onValueChange = { l -> onGradeChange(grade.withWheel(activeRole, currentWheel.copy(luma = l))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { String.format(Locale.US, "%+.2f", it) },
                    colorAccurateMode = colorAccurateMode
                )
            }
        }
    }
}

@Composable
private fun ColorWheelDisc(
    value: ColorWheelValue,
    onChange: (ColorWheelValue) -> Unit,
    onDoubleTapReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Project RGB offset onto 2D chromatic vector: R=0°, G=120°, B=240°
    val vecX = value.r - 0.5f * value.g - 0.5f * value.b
    val vecY = 0.8660254f * (value.g - value.b)

    fun updateFromPoint(px: Float, py: Float, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) / 2f - 10f).coerceAtLeast(1f)
        var nx = (px - cx) / radius
        var ny = (cy - py) / radius // up = +Y
        val mag = hypot(nx, ny)
        if (mag > 1f) {
            nx /= mag
            ny /= mag
        }
        val hueDeg = ((Math.toDegrees(atan2(ny.toDouble(), nx.toDouble())) + 360.0) % 360.0).toFloat()
        val sat = mag.coerceIn(0f, 1f)
        val r = (cos(Math.toRadians(hueDeg.toDouble())).toFloat() * sat * 0.65f)
        val g = (cos(Math.toRadians((hueDeg - 120f).toDouble())).toFloat() * sat * 0.65f)
        val b = (cos(Math.toRadians((hueDeg - 240f).toDouble())).toFloat() * sat * 0.65f)
        onChange(value.copy(r = r, g = g, b = b))
    }

    Box(
        modifier = modifier
            .clip(CircleShape)
            .pointerInput(value.luma) {
                detectTapGestures(
                    onDoubleTap = { onDoubleTapReset() },
                    onTap = { pos ->
                        updateFromPoint(pos.x, pos.y, size.width.toFloat(), size.height.toFloat())
                    }
                )
            }
            .pointerInput(value.luma) {
                detectDragGestures { change, _ ->
                    change.consume()
                    updateFromPoint(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = (size.minDimension / 2f - 10f).coerceAtLeast(1f)
            val center = Offset(size.width / 2f, size.height / 2f)

            // Sweep rainbow ring + radial neutral core (zero-saturated neutral white/gray center)
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFFFF3B30), // 0° Red
                        Color(0xFFFF00AA), // Magenta (CCW in screen Y-down = CW in Y-up)
                        Color(0xFF0A84FF), // Blue
                        Color(0xFF00E5FF), // Cyan
                        Color(0xFF34C759), // Green
                        Color(0xFFFFCC00), // Yellow
                        Color(0xFFFF3B30)
                    ),
                    center = center
                ),
                radius = radius,
                center = center
            )
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color(0xFF28282C),
                    0.55f to Color(0xFF28282C).copy(alpha = 0.62f),
                    1f to Color.Transparent,
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.35f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.5f)
            )

            // Crosshair
            drawLine(Color.White.copy(alpha = 0.2f), Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), 1f)
            drawLine(Color.White.copy(alpha = 0.2f), Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), 1f)

            // Active color puck
            val puckX = center.x + (vecX / 0.98f).coerceIn(-1f, 1f) * radius
            val puckY = center.y - (vecY / 0.98f).coerceIn(-1f, 1f) * radius
            drawLine(Color.White.copy(alpha = 0.55f), center, Offset(puckX, puckY), 1.5f)
            drawCircle(color = Color.White, radius = 11f, center = Offset(puckX, puckY))
            drawCircle(color = Color(0xFF0E0E12), radius = 6f, center = Offset(puckX, puckY))
        }
    }
}

/**
 * Manual Power Window / Gradient Masking controls shared by Photo & Video Color Grading.
 */
@Composable
fun MaskEditorPanel(
    mask: MaskParams,
    onMaskChange: (MaskParams) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MaskShapeType.entries.forEach { shapeType ->
                val selected = mask.type == shapeType
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) palette.accent else palette.secondarySurface)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                        .clickable { onMaskChange(mask.copy(type = shapeType)) },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = shapeType.label,
                        style = SeeLutType.Caption.copy(
                            color = Color.White,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                }
            }
        }

        if (mask.type == MaskShapeType.NONE) {
            StudioCard(modifier = Modifier.fillMaxWidth()) {
                BasicText(
                    text = "Pilih Lingkaran, Gradasi, atau Kotak untuk membatasi color grading dan LUT hanya pada area tertentu di foto atau video.",
                    style = SeeLutType.Footnote.copy(color = palette.labelSecondary)
                )
            }
        } else {
            StudioCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        text = "Geser langsung area preview untuk memindahkan pusat mask.",
                        style = SeeLutType.Caption.copy(color = palette.accent)
                    )

                    if (mask.type != MaskShapeType.LINEAR) {
                        LiquidGlassSlider(
                            label = "Ukuran Lebar",
                            value = mask.radiusX,
                            defaultValue = 0.35f,
                            valueRange = 0.05f..0.95f,
                            onValueChange = { onMaskChange(mask.copy(radiusX = it)) },
                            backdrop = backdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                        LiquidGlassSlider(
                            label = "Ukuran Tinggi",
                            value = mask.radiusY,
                            defaultValue = 0.35f,
                            valueRange = 0.05f..0.95f,
                            onValueChange = { onMaskChange(mask.copy(radiusY = it)) },
                            backdrop = backdrop,
                            config = glassConfig,
                            valueFormatter = { "${(it * 100).roundToInt()}%" },
                            colorAccurateMode = colorAccurateMode
                        )
                    }

                    LiquidGlassSlider(
                        label = "Sudut Rotasi",
                        value = mask.angleDeg,
                        defaultValue = 0f,
                        valueRange = -180f..180f,
                        onValueChange = { onMaskChange(mask.copy(angleDeg = it)) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.roundToInt()}°" },
                        colorAccurateMode = colorAccurateMode
                    )

                    LiquidGlassSlider(
                        label = "Feather (Kelembutan Tepi)",
                        value = mask.feather,
                        defaultValue = 0.25f,
                        valueRange = 0.01f..0.80f,
                        onValueChange = { onMaskChange(mask.copy(feather = it)) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${(it * 100).roundToInt()}%" },
                        colorAccurateMode = colorAccurateMode
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (mask.invert) palette.accent else palette.secondarySurface)
                                .clickable { onMaskChange(mask.copy(invert = !mask.invert)) },
                            contentAlignment = Alignment.Center
                        ) {
                            BasicText(
                                text = if (mask.invert) "Invert: Aktif" else "Invert Mask",
                                style = SeeLutType.Caption.copy(color = Color.White)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (mask.showOverlay) palette.accent.copy(alpha = 0.35f) else palette.secondarySurface)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                                .clickable { onMaskChange(mask.copy(showOverlay = !mask.showOverlay)) },
                            contentAlignment = Alignment.Center
                        ) {
                            BasicText(
                                text = if (mask.showOverlay) "Overlay: Nyala" else "Overlay: Mati",
                                style = SeeLutType.Caption.copy(color = Color.White)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.secondarySurface)
                                .clickable { onMaskChange(MaskParams(type = mask.type)) }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            BasicText("Reset", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}
