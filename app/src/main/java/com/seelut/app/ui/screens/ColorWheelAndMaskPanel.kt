package com.seelut.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import com.seelut.app.R
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.color.*
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.LiquidGlassSwitch
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * PeekLUT Color Wheels: Lift | Gamma | Gain | Offset with Y/R/G/B telemetry,
 * silky-smooth optical ColorWheelCanvas, 3D vertical cylindrical rolling Luma dial beside it,
 * and full-width Lum Mix slider underneath (zero crowding/overlap).
 */
@Composable
fun ColorWheelPanel(
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onShowInfo: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    var activeRole by remember { mutableStateOf(ColorWheelRole.LIFT) }
    val w = grade.wheelFor(activeRole)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("Color Wheels", style = SeeLutType.Headline.copy(color = Color.White))
                BasicText("CINEMA DIAL", style = SeeLutType.MonoTelemetry.copy(color = palette.brassAmber.copy(alpha = 0.85f)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallCircleHeaderBtn(R.drawable.ic_reset, "Reset Wheel") {
                    CameraSoundEngine.playApertureDetent()
                    onGradeChange(grade.withWheel(activeRole, ColorWheelValue()))
                }
                SmallCircleHeaderBtn(R.drawable.ic_info, "Info") {
                    onShowInfo(
                        "Color Wheels",
                        "Lift controls shadows, Gamma controls midtones, Gain controls highlights, Offset shifts all tones uniformly. Spin the 3D vertical cylinder dial beside the wheel for tactile Luma stops, and drag inside the wheel for color tint."
                    )
                }
            }
        }

        // Lift | Gamma | Gain | Offset underline tabs
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ColorWheelRole.entries.forEach { role ->
                val selected = role == activeRole
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            CameraSoundEngine.playDialTick(1.05f)
                            activeRole = role
                        }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BasicText(
                        role.label,
                        style = SeeLutType.Caption.copy(
                            color = if (selected) Color.White else palette.labelSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.7f)
                            .height(2.dp)
                            .background(if (selected) palette.accent else Color.Transparent, Capsule())
                    )
                }
            }
        }

        // Spacious horizontal instrument deck: Y/R/G/B chips | Smooth Color Wheel | 3D Vertical Roller Dial
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            YrGbTelemetryColumn(w)
            ColorWheelCanvas(
                wheel = w,
                onChange = { next -> onGradeChange(grade.withWheel(activeRole, next)) },
                modifier = Modifier.size(134.dp)
            )
            Camera3DLumaRoller(
                luma = w.luma,
                onLumaChange = { l -> onGradeChange(grade.withWheel(activeRole, w.copy(luma = l))) },
                modifier = Modifier
                    .width(50.dp)
                    .height(132.dp)
            )
        }

        LiquidGlassSlider(
            label = "Lum Mix",
            value = grade.lumMix * 100f,
            defaultValue = 100f,
            valueRange = 0f..100f,
            onValueChange = { onGradeChange(grade.copy(lumMix = it / 100f)) },
            backdrop = backdrop,
            config = glassConfig,
            valueFormatter = { "${it.toInt()}" },
            colorAccurateMode = colorAccurateMode
        )
    }
}

/**
 * PeekLUT Tone Wheels: Shadow | Midtone | Highlight + 3D Roller Dial + full-width Low & High Range sliders.
 */
@Composable
fun ToneWheelsPanel(
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onShowInfo: (String, String) -> Unit
) {
    val palette = LocalSeeLutColors.current
    var role by remember { mutableStateOf(ToneWheelRole.SHADOW) }
    val tw = grade.toneWheels
    val current = when (role) {
        ToneWheelRole.SHADOW -> tw.shadow
        ToneWheelRole.MIDTONE -> tw.midtone
        ToneWheelRole.HIGHLIGHT -> tw.highlight
    }

    fun updateCurrent(v: ColorWheelValue) {
        val nextTw = when (role) {
            ToneWheelRole.SHADOW -> tw.copy(shadow = v)
            ToneWheelRole.MIDTONE -> tw.copy(midtone = v)
            ToneWheelRole.HIGHLIGHT -> tw.copy(highlight = v)
        }
        onGradeChange(grade.copy(toneWheels = nextTw))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText("Tone Wheels", style = SeeLutType.Headline.copy(color = Color.White))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallCircleHeaderBtn(R.drawable.ic_reset, "Reset Tone Wheel") {
                    CameraSoundEngine.playApertureDetent()
                    updateCurrent(ColorWheelValue())
                }
                SmallCircleHeaderBtn(R.drawable.ic_info, "Info") {
                    onShowInfo(
                        "Tone Wheels",
                        "Shape shadows, midtones, and highlights with customizable Low Range and High Range tonal transition pivots."
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            ToneWheelRole.entries.forEach { r ->
                val selected = r == role
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            CameraSoundEngine.playDialTick(1.05f)
                            role = r
                        }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BasicText(
                        r.label,
                        style = SeeLutType.Caption.copy(
                            color = if (selected) Color.White else palette.labelSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.75f)
                            .height(2.dp)
                            .background(if (selected) palette.accent else Color.Transparent, Capsule())
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            YrGbTelemetryColumn(current)
            ColorWheelCanvas(
                wheel = current,
                onChange = ::updateCurrent,
                modifier = Modifier.size(130.dp)
            )
            Camera3DLumaRoller(
                luma = current.luma,
                onLumaChange = { l -> updateCurrent(current.copy(luma = l)) },
                modifier = Modifier
                    .width(50.dp)
                    .height(128.dp)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) {
                LiquidGlassSlider(
                    label = "Low Range",
                    value = tw.lowRange,
                    defaultValue = 0.333f,
                    valueRange = 0.05f..0.70f,
                    onValueChange = { onGradeChange(grade.copy(toneWheels = tw.copy(lowRange = it))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { String.format(Locale.US, "%.2f", it) },
                    colorAccurateMode = colorAccurateMode
                )
            }
            Box(Modifier.weight(1f)) {
                LiquidGlassSlider(
                    label = "High Range",
                    value = tw.highRange,
                    defaultValue = 0.550f,
                    valueRange = 0.30f..0.95f,
                    onValueChange = { onGradeChange(grade.copy(toneWheels = tw.copy(highRange = it))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { String.format(Locale.US, "%.2f", it) },
                    colorAccurateMode = colorAccurateMode
                )
            }
        }
    }
}

/**
 * PeekLUT Color Grade tool: Shadows | Midtones | Highlights | Global swatches with Eye toggles,
 * neon spectrum wheel + 3D roller dial beside it, Blending slider, Eye bypass & Reset.
 */
@Composable
fun ColorGradeToolPanel(
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onShowInfo: (String, String) -> Unit
) {
    val palette = LocalSeeLutColors.current
    var zone by remember { mutableStateOf(ColorGradeZone.SHADOWS) }
    val cg = grade.colorGradeTool

    val currentWheel = when (zone) {
        ColorGradeZone.SHADOWS -> cg.shadows
        ColorGradeZone.MIDTONES -> cg.midtones
        ColorGradeZone.HIGHLIGHTS -> cg.highlights
        ColorGradeZone.GLOBAL -> cg.global
    }

    fun updateZoneWheel(w: ColorWheelValue) {
        val next = when (zone) {
            ColorGradeZone.SHADOWS -> cg.copy(shadows = w)
            ColorGradeZone.MIDTONES -> cg.copy(midtones = w)
            ColorGradeZone.HIGHLIGHTS -> cg.copy(highlights = w)
            ColorGradeZone.GLOBAL -> cg.copy(global = w)
        }
        onGradeChange(grade.copy(colorGradeTool = next))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText("Color Grade", style = SeeLutType.Headline.copy(color = Color.White))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallCircleHeaderBtn(R.drawable.ic_eye, "Bypass") {
                    CameraSoundEngine.playApertureDetent()
                    onGradeChange(grade.copy(colorGradeTool = cg.copy(bypassed = !cg.bypassed)))
                }
                SmallCircleHeaderBtn(R.drawable.ic_reset, "Reset Zone") {
                    CameraSoundEngine.playApertureDetent()
                    updateZoneWheel(ColorWheelValue())
                }
                SmallCircleHeaderBtn(R.drawable.ic_info, "Info") {
                    onShowInfo(
                        "Color Grade",
                        "Apply intuitive color tinting across Shadows, Midtones, Highlights, or Global, with a 3D vertical exposure roller and tonal overlap Blending."
                    )
                }
            }
        }

        // Zone swatches + eye visibility toggles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ColorGradeZone.entries.forEach { z ->
                val selected = z == zone
                val enabled = when (z) {
                    ColorGradeZone.SHADOWS -> cg.shadowsEnabled
                    ColorGradeZone.MIDTONES -> cg.midtonesEnabled
                    ColorGradeZone.HIGHLIGHTS -> cg.highlightsEnabled
                    ColorGradeZone.GLOBAL -> cg.globalEnabled
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                        .clickable {
                            CameraSoundEngine.playDialTick()
                            zone = z
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        Modifier
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(if (z == ColorGradeZone.GLOBAL) Color.Transparent else Color(z.dotColorHex))
                            .border(if (z == ColorGradeZone.GLOBAL) 2.dp else 0.5.dp, Color(z.dotColorHex), CircleShape)
                    )
                    BasicText(
                        z.label,
                        style = SeeLutType.Caption.copy(
                            color = if (selected) Color.White else palette.labelSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    )
                    Image(
                        painter = painterResource(R.drawable.ic_eye),
                        contentDescription = "Toggle ${z.label}",
                        colorFilter = ColorFilter.tint(if (enabled) Color.White.copy(alpha = 0.78f) else palette.labelTertiary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .size(14.dp)
                            .clickable {
                                val next = when (z) {
                                    ColorGradeZone.SHADOWS -> cg.copy(shadowsEnabled = !cg.shadowsEnabled)
                                    ColorGradeZone.MIDTONES -> cg.copy(midtonesEnabled = !cg.midtonesEnabled)
                                    ColorGradeZone.HIGHLIGHTS -> cg.copy(highlightsEnabled = !cg.highlightsEnabled)
                                    ColorGradeZone.GLOBAL -> cg.copy(globalEnabled = !cg.globalEnabled)
                                }
                                onGradeChange(grade.copy(colorGradeTool = next))
                            }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            YrGbTelemetryColumn(currentWheel)
            ColorWheelCanvas(
                wheel = currentWheel,
                onChange = ::updateZoneWheel,
                neonRing = true,
                modifier = Modifier.size(130.dp)
            )
            Camera3DLumaRoller(
                luma = currentWheel.luma,
                onLumaChange = { l -> updateZoneWheel(currentWheel.copy(luma = l)) },
                modifier = Modifier
                    .width(50.dp)
                    .height(128.dp)
            )
        }

        LiquidGlassSlider(
            label = "Blending",
            value = cg.blending * 100f,
            defaultValue = 60f,
            valueRange = 0f..100f,
            onValueChange = { onGradeChange(grade.copy(colorGradeTool = cg.copy(blending = it / 100f))) },
            backdrop = backdrop,
            config = glassConfig,
            valueFormatter = { "${it.toInt()}%" },
            colorAccurateMode = colorAccurateMode
        )
    }
}

/**
 * PeekLUT MASKS & LAYERS Panel: + button, quick-create chips (Linear Mask, Radial Mask,
 * Draw Mask, HSL Qualifier, Rect), layer rows, AND scrollable selected layer local grade editor.
 */
@Composable
fun PeekLutMasksAndLayersPanel(
    grade: ColorGradeParams,
    selectedMaskId: String?,
    onSelectMask: (String?) -> Unit,
    onGradeChange: (ColorGradeParams) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    showMaskAdjustments: Boolean,
    onShowMaskAdjustmentsChange: (Boolean) -> Unit,
    brushEraseMode: Boolean,
    onBrushEraseModeChange: (Boolean) -> Unit,
    brushSize: Float,
    onBrushSizeChange: (Float) -> Unit
) {
    val palette = LocalSeeLutColors.current
    val layers = grade.effectiveMaskLayers()
    val activeLayer = layers.firstOrNull { it.id == selectedMaskId } ?: layers.firstOrNull()

    fun addLayer(type: MaskShapeType) {
        CameraSoundEngine.playApertureDetent()
        val newLayer = MaskLayer(
            id = "mask_${type.name.lowercase()}_${System.currentTimeMillis()}",
            type = type,
            name = type.label
        )
        val nextList = (layers + newLayer).takeLast(4)
        onGradeChange(grade.copy(maskLayers = nextList, mask = MaskParams(type = type)))
        onSelectMask(newLayer.id)
        onShowMaskAdjustmentsChange(true)
    }

    fun updateLayer(updated: MaskLayer) {
        val nextList = layers.map { if (it.id == updated.id) updated else it }
        onGradeChange(grade.copy(maskLayers = nextList))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                "MASKS & LAYERS",
                style = SeeLutType.Headline.copy(color = Color.White, letterSpacing = 0.6.sp)
            )
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .clickable { addLayer(MaskShapeType.LINEAR) },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = "Add Mask",
                    colorFilter = ColorFilter.tint(Color.White),
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                MaskShapeType.LINEAR,
                MaskShapeType.CIRCLE,
                MaskShapeType.DRAW,
                MaskShapeType.QUALIFIER,
                MaskShapeType.RECT
            ).forEach { type ->
                Row(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.16f), Capsule())
                        .clickable { addLayer(type) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_sliders),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(palette.labelSecondary),
                        modifier = Modifier.size(13.dp)
                    )
                    BasicText(
                        type.label,
                        style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.Medium)
                    )
                }
            }
        }

        if (showMaskAdjustments && activeLayer != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(
                        activeLayer.name,
                        style = SeeLutType.Callout.copy(color = palette.accent, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable { onShowMaskAdjustmentsChange(false) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            BasicText("Layers", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                        }
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(if (activeLayer.invert) palette.accent else Color.White.copy(alpha = 0.12f))
                                .clickable {
                                    CameraSoundEngine.playDialTick()
                                    updateLayer(activeLayer.copy(invert = !activeLayer.invert))
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            BasicText("Invert", style = SeeLutType.Caption.copy(color = Color.White))
                        }
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(palette.destructive.copy(alpha = 0.25f))
                                .clickable {
                                    val next = layers.filterNot { it.id == activeLayer.id }
                                    onGradeChange(grade.copy(maskLayers = next, mask = MaskParams()))
                                    onSelectMask(next.firstOrNull()?.id)
                                    if (next.isEmpty()) onShowMaskAdjustmentsChange(false)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            BasicText("Delete", style = SeeLutType.Caption.copy(color = palette.destructive))
                        }
                    }
                }

                if (activeLayer.type == MaskShapeType.DRAW) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(if (!brushEraseMode) palette.accent else Color.White.copy(alpha = 0.12f))
                                .clickable { onBrushEraseModeChange(false) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) { BasicText("Paint", style = SeeLutType.Caption.copy(color = Color.White)) }
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(if (brushEraseMode) palette.accent else Color.White.copy(alpha = 0.12f))
                                .clickable { onBrushEraseModeChange(true) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) { BasicText("Erase", style = SeeLutType.Caption.copy(color = Color.White)) }
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable { updateLayer(activeLayer.copy(drawStrokes = emptyList())) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) { BasicText("Clear", style = SeeLutType.Caption.copy(color = Color.White)) }
                    }
                    LiquidGlassSlider(
                        label = "Brush Size",
                        value = brushSize * 100f,
                        defaultValue = 6f,
                        valueRange = 2f..20f,
                        onValueChange = { onBrushSizeChange(it / 100f) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}" },
                        colorAccurateMode = colorAccurateMode
                    )
                }

                if (activeLayer.type == MaskShapeType.QUALIFIER) {
                    val q = activeLayer.qualifier
                    LiquidGlassSlider(
                        label = "Hue Center",
                        value = q.hueCenter * 360f,
                        defaultValue = 200f,
                        valueRange = 0f..360f,
                        onValueChange = { updateLayer(activeLayer.copy(qualifier = q.copy(hueCenter = it / 360f))) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}°" },
                        colorAccurateMode = colorAccurateMode
                    )
                    LiquidGlassSlider(
                        label = "Hue Width",
                        value = q.hueWidth * 100f,
                        defaultValue = 16f,
                        valueRange = 4f..60f,
                        onValueChange = { updateLayer(activeLayer.copy(qualifier = q.copy(hueWidth = it / 100f))) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}" },
                        colorAccurateMode = colorAccurateMode
                    )
                    LiquidGlassSlider(
                        label = "Edge Softness",
                        value = q.softness * 100f,
                        defaultValue = 25f,
                        valueRange = 10f..90f,
                        onValueChange = { updateLayer(activeLayer.copy(qualifier = q.copy(softness = it / 100f))) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}%" },
                        colorAccurateMode = colorAccurateMode
                    )
                }

                LiquidGlassSlider(
                    label = "Feather",
                    value = activeLayer.feather * 100f,
                    defaultValue = 25f,
                    valueRange = 4f..85f,
                    onValueChange = { updateLayer(activeLayer.copy(feather = it / 100f)) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { "${it.toInt()}%" },
                    colorAccurateMode = colorAccurateMode
                )
                LiquidGlassSlider(
                    label = "Local Exposure",
                    value = activeLayer.localGrade.exposure,
                    defaultValue = 0f,
                    valueRange = -2.5f..2.5f,
                    onValueChange = { updateLayer(activeLayer.copy(localGrade = activeLayer.localGrade.copy(exposure = it))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    colorAccurateMode = colorAccurateMode
                )
                LiquidGlassSlider(
                    label = "Local Contrast",
                    value = activeLayer.localGrade.contrast * 100f,
                    defaultValue = 0f,
                    valueRange = -100f..100f,
                    onValueChange = { updateLayer(activeLayer.copy(localGrade = activeLayer.localGrade.copy(contrast = it / 100f))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { "${it.toInt()}" },
                    colorAccurateMode = colorAccurateMode
                )
                LiquidGlassSlider(
                    label = "Local Saturation",
                    value = activeLayer.localGrade.saturation * 100f,
                    defaultValue = 0f,
                    valueRange = -100f..100f,
                    onValueChange = { updateLayer(activeLayer.copy(localGrade = activeLayer.localGrade.copy(saturation = it / 100f))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { "${it.toInt()}" },
                    colorAccurateMode = colorAccurateMode
                )
                LiquidGlassSlider(
                    label = "Local Warmth",
                    value = activeLayer.localGrade.temperature * 100f,
                    defaultValue = 0f,
                    valueRange = -100f..100f,
                    onValueChange = { updateLayer(activeLayer.copy(localGrade = activeLayer.localGrade.copy(temperature = it / 100f))) },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { "${it.toInt()}" },
                    colorAccurateMode = colorAccurateMode
                )
            }
        } else {
            if (layers.isEmpty()) {
                BasicText(
                    "Tap a mask type above (Linear, Radial, Draw, or HSL Qualifier) to add an active mask layer.",
                    style = SeeLutType.Footnote.copy(color = palette.labelTertiary)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    layers.forEach { layer ->
                        val selected = layer.id == activeLayer?.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.04f))
                                .border(
                                    0.7.dp,
                                    if (selected) palette.accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onSelectMask(layer.id)
                                    onShowMaskAdjustmentsChange(true)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MaskLayerPreviewThumb(layer.type)
                            BasicText(
                                text = layer.name,
                                style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.Medium),
                                modifier = Modifier.weight(1f)
                            )
                            LiquidGlassSwitch(
                                checked = layer.enabled,
                                onCheckedChange = { en -> updateLayer(layer.copy(enabled = en)) }
                            )
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val next = layers.filterNot { it.id == layer.id }
                                        onGradeChange(grade.copy(maskLayers = next, mask = MaskParams()))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = "Remove Mask",
                                    colorFilter = ColorFilter.tint(palette.labelSecondary),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaskLayerPreviewThumb(type: MaskShapeType) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF14161A))
            .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            when (type) {
                MaskShapeType.LINEAR -> drawRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color.Black))
                )
                MaskShapeType.CIRCLE -> drawRect(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), Color.Black))
                )
                MaskShapeType.RECT -> drawRect(
                    color = Color.White.copy(alpha = 0.78f),
                    topLeft = Offset(size.width * 0.2f, size.height * 0.2f),
                    size = size * 0.6f
                )
                MaskShapeType.DRAW -> drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = size.minDimension * 0.25f,
                    center = Offset(size.width * 0.5f, size.height * 0.5f)
                )
                else -> drawCircle(
                    color = Color.White,
                    radius = size.minDimension * 0.36f,
                    center = Offset(size.width * 0.5f, size.height * 0.5f)
                )
            }
        }
    }
}

@Composable
private fun YrGbTelemetryColumn(wheel: ColorWheelValue) {
    val palette = LocalSeeLutColors.current
    val rows = listOf(
        "Y" to wheel.luma,
        "R" to wheel.r,
        "G" to wheel.g,
        "B" to wheel.b
    )
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEach { (ch, v) ->
            Row(
                modifier = Modifier
                    .width(66.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(7.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                BasicText(
                    ch,
                    style = SeeLutType.MonoTelemetry.copy(
                        color = when (ch) {
                            "R" -> Color(0xFFFF6961)
                            "G" -> Color(0xFF5CE67A)
                            "B" -> Color(0xFF5BB2FF)
                            else -> palette.brassAmber
                        },
                        fontSize = 10.sp
                    )
                )
                BasicText(
                    String.format(Locale.US, "%+.2f", v),
                    style = SeeLutType.MonoTelemetry.copy(color = Color.White, fontSize = 10.sp)
                )
            }
        }
    }
}

/**
 * 3D Cylindrical Vertical Aperture / Luma Roller Dial beside the Color Wheel:
 * rolls downward/upward in 3D perspective with momentum fling physics, specular barrel
 * lighting, knurled notched ribs, and mechanical rangefinder ratchet SFX ticks.
 */
@Composable
fun Camera3DLumaRoller(
    luma: Float,
    onLumaChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val latestLuma by rememberUpdatedState(luma)
    val latestOnLumaChange by rememberUpdatedState(onLumaChange)
    val rollAnim = remember { Animatable(luma) }
    var lastNotch by remember { mutableIntStateOf((luma * 24f).roundToInt()) }

    LaunchedEffect(luma) {
        if (!rollAnim.isRunning && abs(rollAnim.value - luma) > 0.002f) {
            rollAnim.snapTo(luma)
        }
    }

    fun pushValue(nextRaw: Float) {
        val clamped = nextRaw.coerceIn(-1f, 1f)
        val notch = (clamped * 24f).roundToInt()
        if (notch != lastNotch) {
            lastNotch = notch
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            CameraSoundEngine.playDialTick(0.95f + abs(clamped) * 0.2f)
        }
        latestOnLumaChange(clamped)
    }

    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    0.0f to Color(0xFF0A0B0E),
                    0.22f to Color(0xFF191D24),
                    0.50f to Color(0xFF282E3A),
                    0.78f to Color(0xFF191D24),
                    1.0f to Color(0xFF0A0B0E)
                )
            )
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.45f),
                        palette.brassAmber.copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.14f)
                    )
                ),
                shape = shape
            )
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    CameraSoundEngine.playApertureDetent()
                    scope.launch {
                        rollAnim.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 380f))
                    }
                    latestOnLumaChange(0f)
                })
            }
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        scope.launch { rollAnim.stop() }
                    },
                    onDragEnd = {
                        val velY = tracker.calculateVelocity().y
                        val velValue = velY / (size.height.coerceAtLeast(1) * 1.15f)
                        if (abs(velValue) > 0.08f) {
                            scope.launch {
                                rollAnim.animateDecay(velValue, exponentialDecay(frictionMultiplier = 2.8f)) {
                                    val c = value.coerceIn(-1f, 1f)
                                    pushValue(c)
                                    if (value != c) {
                                        scope.launch { snapTo(c) }
                                    }
                                }
                            }
                        }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        // Drag downward -> roll barrel downward smoothly
                        val delta = dragAmount / (size.height.coerceAtLeast(1) * 0.85f)
                        val next = (rollAnim.value + delta).coerceIn(-1f, 1f)
                        scope.launch { rollAnim.snapTo(next) }
                        pushValue(next)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cy = h * 0.5f
            val cylinderRadius = h * 0.44f
            val v = rollAnim.value

            // Continuous phase shift wraps around the 3D cylinder as user rolls downward/upward
            val tickSpacingRad = (Math.PI / 13.0).toFloat()
            val phaseOffset = (v * 3.8f) % tickSpacingRad

            for (step in -7..7) {
                val angle = step * tickSpacingRad + phaseOffset
                if (angle < -1.45f || angle > 1.45f) continue
                val cosA = cos(angle).coerceAtLeast(0f)
                val sinA = sin(angle)
                val y = cy + sinA * cylinderRadius
                val perspectiveW = w * (0.28f + 0.54f * cosA)
                val x0 = (w - perspectiveW) * 0.5f
                val x1 = x0 + perspectiveW
                val tickAlpha = (cosA.pow(1.45f) * 0.85f).coerceIn(0.05f, 0.90f)
                val strokeW = (0.9.dp.toPx() + 1.4.dp.toPx() * cosA)
                val isZeroIndex = abs(angle - v * 3.8f) < 0.08f

                drawLine(
                    color = when {
                        isZeroIndex -> palette.brassAmber.copy(alpha = tickAlpha)
                        abs(step) % 3 == 0 -> Color.White.copy(alpha = tickAlpha)
                        else -> Color(0xFFB8C4D4).copy(alpha = tickAlpha * 0.72f)
                    },
                    start = Offset(x0, y),
                    end = Offset(x1, y),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }

            // Glass specular sheen across front bulge of cylinder
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.58f),
                    0.28f to Color.Transparent,
                    0.48f to Color.White.copy(alpha = 0.14f),
                    0.54f to Color.White.copy(alpha = 0.04f),
                    0.75f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = 0.60f)
                ),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
            )

            // Stationary center optical index reticle needle
            val needleColor = if (abs(v) > 0.01f) palette.accent else palette.brassAmber
            drawLine(
                color = needleColor,
                start = Offset(3.dp.toPx(), cy),
                end = Offset(w - 3.dp.toPx(), cy),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(needleColor, radius = 2.6.dp.toPx(), center = Offset(3.5.dp.toPx(), cy))
            drawCircle(needleColor, radius = 2.6.dp.toPx(), center = Offset(w - 3.5.dp.toPx(), cy))
        }

        // Top subtle label inside cylinder bevel
        BasicText(
            text = String.format(Locale.US, "%+.2f", rollAnim.value),
            style = SeeLutType.MonoTelemetry.copy(
                color = if (abs(latestLuma) > 0.01f) palette.accent else palette.brassAmber,
                fontSize = 8.5.sp
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
        )
    }
}

@Composable
private fun SmallCircleHeaderBtn(
    iconRes: Int,
    desc: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.09f))
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = desc,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(15.dp)
        )
    }
}

/**
 * Ultra-smooth continuous Color Wheel using rememberUpdatedState so dragging NEVER drops or cancels,
 * with satin radial saturation falloff, dynamic Luma bezel ring, and velocity precision.
 */
@Composable
private fun ColorWheelCanvas(
    wheel: ColorWheelValue,
    onChange: (ColorWheelValue) -> Unit,
    modifier: Modifier = Modifier,
    neonRing: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val latestWheel by rememberUpdatedState(wheel)
    val latestOnChange by rememberUpdatedState(onChange)

    val wheelColors = remember {
        listOf(
            Color(0xFFFF3B30),
            Color(0xFFFFCC00),
            Color(0xFF34C759),
            Color(0xFF00C7BE),
            Color(0xFF0A84FF),
            Color(0xFFAF52DE),
            Color(0xFFFF3B30)
        )
    }
    var dragging by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    CameraSoundEngine.playApertureDetent()
                    latestOnChange(ColorWheelValue())
                })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onDrag = { change, drag ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val radius = minOf(w, h) * 0.40f
                        // Smooth relative movement with gentle precision feel near center
                        val cur = latestWheel
                        val curMag = hypot(cur.r, cur.b)
                        val precision = 0.65f + 0.35f * curMag.coerceIn(0f, 1f)
                        var nr = cur.r + (drag.x / radius) * precision
                        var nb = cur.b + (drag.y / radius) * precision
                        val nextMag = hypot(nr, nb)
                        if (nextMag > 1f) {
                            nr /= nextMag
                            nb /= nextMag
                        }
                        val ng = (-(nr + nb) * 0.45f).coerceIn(-1f, 1f)
                        latestOnChange(cur.copy(r = nr.coerceIn(-1f, 1f), g = ng, b = nb.coerceIn(-1f, 1f)))
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f * 0.80f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Outer Master Luma arc bezel dynamically driven by wheel.luma (-1..+1)
            val bezelRectOffset = Offset(center.x - radius * 1.15f, center.y - radius * 1.15f)
            val bezelSize = Size(radius * 2.3f, radius * 2.3f)
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = bezelRectOffset,
                size = bezelSize,
                style = Stroke(width = 1.4.dp.toPx())
            )
            if (!neonRing) {
                val lumaSweep = (wheel.luma * 145f).coerceIn(-160f, 160f)
                if (abs(lumaSweep) > 2f) {
                    drawArc(
                        color = if (lumaSweep >= 0f) palette.brassAmber else palette.accent,
                        startAngle = -90f,
                        sweepAngle = lumaSweep,
                        useCenter = false,
                        topLeft = bezelRectOffset,
                        size = bezelSize,
                        style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                } else {
                    drawArc(
                        color = Color.White.copy(alpha = 0.85f),
                        startAngle = 135f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = bezelRectOffset,
                        size = bezelSize,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            if (neonRing) {
                drawCircle(color = Color(0xFF101216), radius = radius, center = center)
                drawCircle(
                    brush = Brush.sweepGradient(wheelColors, center = center),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 6.dp.toPx())
                )
            } else {
                drawCircle(
                    brush = Brush.sweepGradient(wheelColors, center = center),
                    radius = radius,
                    center = center,
                    alpha = 0.62f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF22262E).copy(alpha = 0.86f), Color.Transparent),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.25f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            drawLine(Color.White.copy(alpha = 0.14f), Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), strokeWidth = 0.8f)
            drawLine(Color.White.copy(alpha = 0.14f), Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), strokeWidth = 0.8f)

            val puckX = (center.x + wheel.r * radius).coerceIn(center.x - radius, center.x + radius)
            val puckY = (center.y + wheel.b * radius).coerceIn(center.y - radius, center.y + radius)
            val puck = Offset(puckX, puckY)
            if (dragging) {
                drawCircle(
                    color = palette.accent.copy(alpha = 0.28f),
                    radius = 15.dp.toPx(),
                    center = puck
                )
            }
            drawCircle(
                color = Color.White,
                radius = if (dragging) 9.dp.toPx() else 7.5.dp.toPx(),
                center = puck
            )
            drawCircle(
                color = Color(0xFF1B1E24),
                radius = if (dragging) 9.dp.toPx() else 7.5.dp.toPx(),
                center = puck,
                style = Stroke(width = 1.8.dp.toPx())
            )
        }
    }
}
