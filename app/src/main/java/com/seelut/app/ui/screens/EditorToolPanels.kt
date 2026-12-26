package com.seelut.app.ui.screens

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import com.seelut.app.R
import com.seelut.app.color.*
import com.seelut.app.project.SavedPreset
import com.seelut.app.project.ThumbnailCache
import com.seelut.app.ui.glass.*
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

enum class EditorCategory(val label: String, @DrawableRes val iconRes: Int) {
    COLOR_TONE("Color & Tone", R.drawable.ic_sliders),
    FILM("Film", R.drawable.ic_film_palette),
    EFFECTS("Effects", R.drawable.ic_prism),
    NODES("Nodes", R.drawable.ic_nodes),
    PRESETS("Presets", R.drawable.ic_layers),
    MASKS("Masks", R.drawable.ic_mask),
    CROP("Crop", R.drawable.ic_crop),
    CUBE_EXPORT("Cube LUT", R.drawable.ic_cube)
}

enum class ColorToneTool(val label: String) {
    CST("Color Space Transform"),
    LUTS("LUTs"),
    BALANCE("Balance"),
    LIGHT("Light"),
    COLOR_WHEELS("Color Wheels"),
    TONE_WHEELS("Tone Wheels"),
    CURVES("Curves"),
    COLOR_GRADE("Color Grade"),
    COLOR_RANGES("Color Ranges"),
    CHANNEL_MIXER("Channel Mixer"),
    COLOR_SEPARATION("Color Separation"),
    DETAILS("Details"),
    HSL("HSL Color Mixer"),
    COLOR_LUM("Color Luminance")
}

enum class FilmTool(val label: String) {
    FILM_LOOK("Film Look"),
    SUPER_8("Super 8"),
    FILM_DENSITY("Film Density"),
    FILM_SAT("Film Saturation"),
    DIR_COUPLERS("DIR Couplers"),
    TETRA_MIX("Tetra Color Mix"),
    FILMIC_SPLIT("Filmic Split"),
    BLEACH_BYPASS("Bleach Bypass"),
    SATURATE("Saturate"),
    THREE_STRIP("3-Strip Color"),
    FOLIAGE("Foliage"),
    PRINT_SIM("Print Simulation")
}

enum class EffectTool(val label: String) {
    GRAIN("Grain"),
    HALATION("Halation"),
    DIFFUSION("Diffusion"),
    BLOOM("Bloom"),
    GATE_WEAVE("Gate Weave"),
    CINE_FRAME("Cinematic Frame"),
    CRT("CRT Emulation"),
    CA("Chromatic Aberration"),
    LENS_DIST("Lens Distortion")
}

fun ColorToneTool.isModified(g: ColorGradeParams): Boolean = when (this) {
    ColorToneTool.CST -> !g.cst.isIdentity()
    ColorToneTool.LUTS -> g.lutId != null && g.lutIntensity > 0f
    ColorToneTool.BALANCE -> g.hasBalanceEdits()
    ColorToneTool.LIGHT -> g.hasLightEdits()
    ColorToneTool.COLOR_WHEELS -> g.hasActiveWheels()
    ColorToneTool.TONE_WHEELS -> !g.toneWheels.isIdentity()
    ColorToneTool.CURVES -> g.hasCurvesEdits()
    ColorToneTool.COLOR_GRADE -> !g.colorGradeTool.isIdentity()
    ColorToneTool.COLOR_RANGES -> !g.colorRanges.isIdentity()
    ColorToneTool.CHANNEL_MIXER -> !g.channelMixer.isIdentity()
    ColorToneTool.COLOR_SEPARATION -> !g.colorSeparation.isIdentity()
    ColorToneTool.DETAILS -> !g.details.isIdentity()
    ColorToneTool.HSL -> g.hasActiveHsl()
    ColorToneTool.COLOR_LUM -> g.colorLuminance.any { it != 0f }
}

fun FilmTool.isModified(g: ColorGradeParams): Boolean = when (this) {
    FilmTool.FILM_LOOK -> !g.filmLook.isIdentity()
    FilmTool.SUPER_8 -> !g.super8.isIdentity()
    FilmTool.FILM_DENSITY -> !g.filmDensity.isIdentity()
    FilmTool.FILM_SAT -> !g.filmSat.isIdentity()
    FilmTool.DIR_COUPLERS -> !g.dirCouplers.isIdentity()
    FilmTool.TETRA_MIX -> !g.tetraMix.isIdentity()
    FilmTool.FILMIC_SPLIT -> !g.filmicSplit.isIdentity()
    FilmTool.BLEACH_BYPASS -> !g.bleachBypass.isIdentity()
    FilmTool.SATURATE -> !g.saturateTool.isIdentity()
    FilmTool.THREE_STRIP -> !g.threeStrip.isIdentity()
    FilmTool.FOLIAGE -> !g.foliage.isIdentity()
    FilmTool.PRINT_SIM -> !g.printSim.isIdentity()
}

fun EffectTool.isModified(g: ColorGradeParams): Boolean = when (this) {
    EffectTool.GRAIN -> g.effects.grainAmount > 0f
    EffectTool.HALATION -> g.effects.halationAmount > 0f
    EffectTool.DIFFUSION -> g.effects.diffusionAmount > 0f
    EffectTool.BLOOM -> g.effects.bloomIntensity > 0f
    EffectTool.GATE_WEAVE -> g.effects.gateWeaveAmount > 0f
    EffectTool.CINE_FRAME -> g.effects.cinematicFrameMode != 0
    EffectTool.CRT -> g.effects.crtAmount > 0f
    EffectTool.CA -> g.effects.chromaticAberration > 0f
    EffectTool.LENS_DIST -> g.effects.lensDistortion != 0f || g.effects.vignetteAmount != 0f
}

@Composable
fun ColorToneDrawerContent(
    tool: ColorToneTool,
    grade: ColorGradeParams,
    luts: List<Lut3D>,
    sourceThumb: Bitmap?,
    scopes: ScopesData,
    onGradeChange: (ColorGradeParams) -> Unit,
    onImportLut: () -> Unit,
    onShowInfo: (String, String) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (tool) {
            ColorToneTool.CST -> {
                ToolHeaderRow("Color Space Transform", { onGradeChange(grade.copy(cst = CstParams())) }) {
                    onShowInfo("Color Space Transform", "Convert between camera log/HDR gamuts and display Rec.709 / Display P3 / ACEScct with photographic tone mapping.")
                }
                CyclerOptionRow(
                    title = "Input Space",
                    valueLabel = grade.cst.inputSpace.label
                ) {
                    val list = ColorSpaceOption.entries
                    val next = list[(grade.cst.inputSpace.ordinal + 1) % list.size]
                    onGradeChange(grade.copy(cst = grade.cst.copy(inputSpace = next)))
                }
                CyclerOptionRow(
                    title = "Output Space",
                    valueLabel = grade.cst.outputSpace.label
                ) {
                    val list = OutputColorSpaceOption.entries
                    val next = list[(grade.cst.outputSpace.ordinal + 1) % list.size]
                    onGradeChange(grade.copy(cst = grade.cst.copy(outputSpace = next)))
                }
                CyclerOptionRow(
                    title = "Tone Mapping",
                    valueLabel = grade.cst.toneMap.label
                ) {
                    val list = ToneMapOption.entries
                    val next = list[(grade.cst.toneMap.ordinal + 1) % list.size]
                    onGradeChange(grade.copy(cst = grade.cst.copy(toneMap = next)))
                }
            }

            ColorToneTool.LUTS -> PeekLutDrawerLutsPanel(
                grade = grade,
                luts = luts,
                sourceThumb = sourceThumb,
                onGradeChange = onGradeChange,
                onImportLut = onImportLut,
                onShowInfo = onShowInfo,
                backdrop = backdrop,
                glassConfig = glassConfig,
                colorAccurateMode = colorAccurateMode
            )

            ColorToneTool.BALANCE -> {
                ToolHeaderRow(
                    "Balance",
                    { onGradeChange(grade.copy(temperature = 0f, tint = 0f, saturation = 0f, vibrance = 0f)) }
                ) {
                    onShowInfo("Balance", "Adjust white balance temperature/tint and chroma richness via Vibrance and Saturation.")
                }
                PctSlider("Temperature", grade.temperature, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) {
                    onGradeChange(grade.copy(temperature = it))
                }
                PctSlider("Tint", grade.tint, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) {
                    onGradeChange(grade.copy(tint = it))
                }
                PctSlider("Vibrance", grade.vibrance, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) {
                    onGradeChange(grade.copy(vibrance = it))
                }
                PctSlider("Saturation", grade.saturation, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) {
                    onGradeChange(grade.copy(saturation = it))
                }
            }

            ColorToneTool.LIGHT -> {
                ToolHeaderRow(
                    "Light",
                    {
                        onGradeChange(
                            grade.copy(
                                exposure = 0f, brightness = 0f, contrast = 0f,
                                highlights = 0f, shadows = 0f, whites = 0f, blacks = 0f, fade = 0f
                            )
                        )
                    }
                ) {
                    onShowInfo("Light", "Photometric exposure stop control, tonal contrast, highlight/shadow recovery, and filmic black fade.")
                }
                LiquidGlassSlider(
                    label = "Exposure", value = grade.exposure, defaultValue = 0f, valueRange = -3.0f..3.0f,
                    onValueChange = { onGradeChange(grade.copy(exposure = it)) },
                    backdrop = backdrop, config = glassConfig,
                    valueFormatter = { String.format(Locale.US, "%+.2f EV", it) },
                    colorAccurateMode = colorAccurateMode
                )
                PctSlider("Brightness", grade.brightness, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(brightness = it)) }
                PctSlider("Contrast", grade.contrast, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(contrast = it)) }
                PctSlider("Highlights", grade.highlights, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(highlights = it)) }
                PctSlider("Shadows", grade.shadows, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(shadows = it)) }
                PctSlider("Whites", grade.whites, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(whites = it)) }
                PctSlider("Blacks", grade.blacks, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(blacks = it)) }
                PctSlider("Fade", grade.fade, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(fade = it)) }
            }

            ColorToneTool.COLOR_WHEELS -> ColorWheelPanel(
                grade = grade,
                onGradeChange = onGradeChange,
                backdrop = backdrop,
                glassConfig = glassConfig,
                colorAccurateMode = colorAccurateMode,
                onShowInfo = onShowInfo
            )

            ColorToneTool.TONE_WHEELS -> ToneWheelsPanel(
                grade = grade,
                onGradeChange = onGradeChange,
                backdrop = backdrop,
                glassConfig = glassConfig,
                colorAccurateMode = colorAccurateMode,
                onShowInfo = onShowInfo
            )

            ColorToneTool.CURVES -> PeekLutCurvesPanel(
                grade = grade,
                scopes = scopes,
                onGradeChange = onGradeChange,
                onShowInfo = onShowInfo,
                backdrop = backdrop,
                glassConfig = glassConfig
            )

            ColorToneTool.COLOR_GRADE -> ColorGradeToolPanel(
                grade = grade,
                onGradeChange = onGradeChange,
                backdrop = backdrop,
                glassConfig = glassConfig,
                colorAccurateMode = colorAccurateMode,
                onShowInfo = onShowInfo
            )

            ColorToneTool.COLOR_RANGES -> {
                val cr = grade.colorRanges
                ToolHeaderRow("Color Ranges", { onGradeChange(grade.copy(colorRanges = ColorRangesParams())) }) {
                    onShowInfo("Color Ranges", "Independently tune Shadow, Midtone, and Highlight contrast & saturation around an adjustable tonal pivot.")
                }
                PctSlider("Shadow Contrast", cr.shadowContrast, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorRanges = cr.copy(shadowContrast = it))) }
                PctSlider("Mid Contrast", cr.midContrast, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorRanges = cr.copy(midContrast = it))) }
                PctSlider("Highlight Contrast", cr.highContrast, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorRanges = cr.copy(highContrast = it))) }
                PctSlider("Shadow Sat", cr.shadowSat, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorRanges = cr.copy(shadowSat = it))) }
                PctSlider("Highlight Sat", cr.highSat, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorRanges = cr.copy(highSat = it))) }
                PctSlider("Pivot", cr.pivotShift, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorRanges = cr.copy(pivotShift = it))) }
            }

            ColorToneTool.CHANNEL_MIXER -> {
                var outCh by remember { mutableIntStateOf(0) }
                val cm = grade.channelMixer
                ToolHeaderRow("Channel Mixer", { onGradeChange(grade.copy(channelMixer = ChannelMixerParams())) }) {
                    onShowInfo("Channel Mixer", "Remap RGB channel contributions or build custom monochrome black-and-white mixes.")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("Red", "Green", "Blue").forEachIndexed { idx, name ->
                        val sel = idx == outCh && !cm.monochrome
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(if (sel) palette.accent else Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    outCh = idx
                                    if (cm.monochrome) onGradeChange(grade.copy(channelMixer = cm.copy(monochrome = false)))
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) { BasicText(name, style = SeeLutType.Caption.copy(color = Color.White)) }
                    }
                    Box(
                        Modifier
                            .clip(Capsule())
                            .background(if (cm.monochrome) palette.accent else Color.White.copy(alpha = 0.08f))
                            .clickable { onGradeChange(grade.copy(channelMixer = cm.copy(monochrome = !cm.monochrome))) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) { BasicText("Mono", style = SeeLutType.Caption.copy(color = Color.White)) }
                }
                val (rV, gV, bV, cV) = when {
                    cm.monochrome || outCh == 0 -> listOf(cm.redR, cm.redG, cm.redB, cm.redConst)
                    outCh == 1 -> listOf(cm.greenR, cm.greenG, cm.greenB, cm.greenConst)
                    else -> listOf(cm.blueR, cm.blueG, cm.blueB, cm.blueConst)
                }
                fun updateMix(nr: Float = rV, ng: Float = gV, nb: Float = bV, nc: Float = cV) {
                    val next = when {
                        cm.monochrome || outCh == 0 -> cm.copy(redR = nr, redG = ng, redB = nb, redConst = nc)
                        outCh == 1 -> cm.copy(greenR = nr, greenG = ng, greenB = nb, greenConst = nc)
                        else -> cm.copy(blueR = nr, blueG = ng, blueB = nb, blueConst = nc)
                    }
                    onGradeChange(grade.copy(channelMixer = next))
                }
                PctSlider("Red Input", rV, if (cm.monochrome || outCh == 0) 1f else 0f, -1f..2f, backdrop, glassConfig, colorAccurateMode) { updateMix(nr = it) }
                PctSlider("Green Input", gV, if (!cm.monochrome && outCh == 1) 1f else 0f, -1f..2f, backdrop, glassConfig, colorAccurateMode) { updateMix(ng = it) }
                PctSlider("Blue Input", bV, if (!cm.monochrome && outCh == 2) 1f else 0f, -1f..2f, backdrop, glassConfig, colorAccurateMode) { updateMix(nb = it) }
                PctSlider("Constant", cV, 0f, -0.5f..0.5f, backdrop, glassConfig, colorAccurateMode) { updateMix(nc = it) }
            }

            ColorToneTool.COLOR_SEPARATION -> {
                val cs = grade.colorSeparation
                ToolHeaderRow("Color Separation", { onGradeChange(grade.copy(colorSeparation = ColorSeparationParams())) }) {
                    onShowInfo("Color Separation", "Adjust subtractive CMY/RGB opponent dye separation to create classic optical print separation.")
                }
                PctSlider("Cyan - Red", cs.cyanRed, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorSeparation = cs.copy(cyanRed = it))) }
                PctSlider("Magenta - Green", cs.magentaGreen, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorSeparation = cs.copy(magentaGreen = it))) }
                PctSlider("Yellow - Blue", cs.yellowBlue, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(colorSeparation = cs.copy(yellowBlue = it))) }
            }

            ColorToneTool.DETAILS -> {
                val dt = grade.details
                ToolHeaderRow("Details", { onGradeChange(grade.copy(details = DetailsParams())) }) {
                    onShowInfo("Details", "Crisp spatial sharpening, midtone clarity contrast, and edge-aware luma noise smoothing.")
                }
                PctSlider("Sharpen", dt.sharpen, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(details = dt.copy(sharpen = it))) }
                PctSlider("Clarity", dt.clarity, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(details = dt.copy(clarity = it))) }
                PctSlider("Noise Reduction", dt.noiseReduction, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(details = dt.copy(noiseReduction = it))) }
            }

            ColorToneTool.HSL -> {
                var selectedBand by remember { mutableIntStateOf(0) }
                val band = grade.hslBands[selectedBand]
                ToolHeaderRow("HSL Color Mixer", { onGradeChange(grade.copy(hslBands = List(8) { HslBandAdjustment() })) }) {
                    onShowInfo("HSL Color Mixer", "Select any of 8 hue bands to shift its hue angle, saturation, and luminance.")
                }
                HslBandRow(selectedBand) { selectedBand = it }
                fun updateBand(b: HslBandAdjustment) {
                    val next = grade.hslBands.toMutableList().apply { this[selectedBand] = b }
                    onGradeChange(grade.copy(hslBands = next))
                }
                PctSlider("${HslBandName.entries[selectedBand].label} Hue", band.hueShift, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { updateBand(band.copy(hueShift = it)) }
                PctSlider("${HslBandName.entries[selectedBand].label} Sat", band.satShift, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { updateBand(band.copy(satShift = it)) }
                PctSlider("${HslBandName.entries[selectedBand].label} Lum", band.lumShift, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { updateBand(band.copy(lumShift = it)) }
            }

            ColorToneTool.COLOR_LUM -> {
                var selectedBand by remember { mutableIntStateOf(0) }
                val cur = grade.colorLuminance.getOrElse(selectedBand) { 0f }
                ToolHeaderRow("Color Luminance", { onGradeChange(grade.copy(colorLuminance = List(8) { 0f })) }) {
                    onShowInfo("Color Luminance", "Increase photochemical color dye density by deepening luminance selectively per hue band.")
                }
                HslBandRow(selectedBand) { selectedBand = it }
                PctSlider("${HslBandName.entries[selectedBand].label} Density", cur, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { v ->
                    val next = grade.colorLuminance.toMutableList().apply { this[selectedBand] = v }
                    onGradeChange(grade.copy(colorLuminance = next))
                }
            }
        }
    }
}

@Composable
private fun PeekLutDrawerLutsPanel(
    grade: ColorGradeParams,
    luts: List<Lut3D>,
    sourceThumb: Bitmap?,
    onGradeChange: (ColorGradeParams) -> Unit,
    onImportLut: () -> Unit,
    onShowInfo: (String, String) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    var catFilter by remember { mutableStateOf("All") }
    var editingSlot2 by remember { mutableStateOf(false) }

    val cats = remember(luts) {
        listOf("All", "My LUTs", "Film", "Creative", "Log Transforms", "Print Stock")
            .filter { c -> c == "All" || luts.any { it.category == c } }
    }
    val items = remember(luts, catFilter) {
        if (catFilter == "All") luts else luts.filter { it.category == catFilter }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                BasicText("LUTs", style = SeeLutType.Headline.copy(color = Color.White))
                BasicText(
                    if (grade.lutStackEnabled && editingSlot2) "Tap to set Stacked LUT #2" else "Tap a LUT to apply",
                    style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(if (grade.lutStackEnabled) Color(0xFF28508C) else Color.White.copy(alpha = 0.12f))
                        .border(
                            0.7.dp,
                            if (grade.lutStackEnabled) palette.accent else Color.White.copy(alpha = 0.20f),
                            Capsule()
                        )
                        .clickable {
                            val next = !grade.lutStackEnabled
                            editingSlot2 = next
                            onGradeChange(grade.copy(lutStackEnabled = next))
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_layers),
                        contentDescription = "Stack LUTs",
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(14.dp)
                    )
                    BasicText("Stack", style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                }
                SmallHeaderBtn(R.drawable.ic_add, "Import LUT", onClick = onImportLut)
                SmallHeaderBtn(R.drawable.ic_info, "Info") {
                    onShowInfo("3D LUTs & Stack", "Apply calibrated 3D LUTs or enable Stack to cascade two LUTs in sequence with independent opacity sliders.")
                }
            }
        }

        if (grade.lutStackEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(if (!editingSlot2) palette.accent else Color.White.copy(alpha = 0.10f))
                        .clickable { editingSlot2 = false }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("LUT #1: ${grade.lutName ?: "None"}", style = SeeLutType.Caption.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(if (editingSlot2) palette.accent else Color.White.copy(alpha = 0.10f))
                        .clickable { editingSlot2 = true }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("LUT #2: ${grade.lut2Name ?: "None"}", style = SeeLutType.Caption.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            cats.forEach { cat ->
                val sel = cat == catFilter
                Box(
                    Modifier
                        .clip(Capsule())
                        .background(if (sel) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
                        .clickable { catFilter = cat }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    BasicText(cat, style = SeeLutType.Caption.copy(color = if (sel) Color.White else palette.labelSecondary))
                }
            }
        }

        // Thumbnail LUT cards rendered lazily with LRU cache
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.id }) { lut ->
                val activeId = if (grade.lutStackEnabled && editingSlot2) grade.lut2Id else grade.lutId
                val isSelected = lut.id == activeId
                LutChipThumbCard(
                    lut = lut,
                    baseBitmap = sourceThumb,
                    isSelected = isSelected,
                    onClick = {
                        if (grade.lutStackEnabled && editingSlot2) {
                            onGradeChange(
                                if (lut.id == "identity" || isSelected) grade.copy(lut2Id = null, lut2Name = null)
                                else grade.copy(lut2Id = lut.id, lut2Name = lut.title)
                            )
                        } else {
                            onGradeChange(
                                if (lut.id == "identity" || isSelected) grade.copy(lutId = null, lutName = null)
                                else grade.copy(lutId = lut.id, lutName = lut.title)
                            )
                        }
                    }
                )
            }
        }

        if (grade.lutId != null) {
            PctSlider(
                label = "LUT #1 Intensity",
                value = grade.lutIntensity,
                defaultValue = 1f,
                range = 0f..1f,
                backdrop = backdrop,
                glassConfig = glassConfig,
                colorAccurateMode = colorAccurateMode
            ) { onGradeChange(grade.copy(lutIntensity = it)) }
        }
        if (grade.lutStackEnabled && grade.lut2Id != null) {
            PctSlider(
                label = "LUT #2 Intensity",
                value = grade.lut2Intensity,
                defaultValue = 0.65f,
                range = 0f..1f,
                backdrop = backdrop,
                glassConfig = glassConfig,
                colorAccurateMode = colorAccurateMode
            ) { onGradeChange(grade.copy(lut2Intensity = it)) }
        }
    }
}

@Composable
private fun LutChipThumbCard(
    lut: Lut3D,
    baseBitmap: Bitmap?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalSeeLutColors.current
    val cacheKey = remember(lut.id, baseBitmap?.generationId) { "chip_${lut.id}_${baseBitmap?.generationId ?: 0}" }
    var thumb by remember(cacheKey) { mutableStateOf(ThumbnailCache.get(cacheKey)) }

    LaunchedEffect(cacheKey, baseBitmap) {
        if (thumb != null) return@LaunchedEffect
        val base = baseBitmap ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.Default) {
            val scaled = Bitmap.createScaledBitmap(base, 128, (128f * base.height / base.width.coerceAtLeast(1)).toInt().coerceAtLeast(64), true)
            val result = if (lut.id == "identity") scaled
            else {
                val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
                NativeColorBridge.gradeBitmap(
                    scaled, out,
                    ColorGradeParams(lutId = lut.id, lutName = lut.title, lutIntensity = 1f),
                    lut
                )
                scaled.recycle()
                out
            }
            ThumbnailCache.put(cacheKey, result)
            result
        }
    }

    Column(
        modifier = Modifier
            .width(86.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1A1C21))
                .border(
                    width = if (isSelected) 2.dp else 0.7.dp,
                    color = if (isSelected) palette.accent else Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp)
                )
        ) {
            thumb?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = lut.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (isSelected) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = "Active LUT",
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        BasicText(
            lut.title,
            style = androidx.compose.ui.text.TextStyle(
                color = if (isSelected) palette.accent else palette.labelSecondary,
                fontSize = 10.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FilmEmulationDrawerContent(
    tool: FilmTool,
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    onShowInfo: (String, String) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (tool) {
            FilmTool.FILM_LOOK -> {
                val fl = grade.filmLook
                var subTab by remember { mutableIntStateOf(0) }
                ToolHeaderRow("Film Look", { onGradeChange(grade.copy(filmLook = FilmLookParams())) }) {
                    onShowInfo("Film Look", "Full photochemical negative-to-print film emulation with Stock, Print curve, Color roll-off, and Grain/Halation texture.")
                }
                PctSlider("Blend", fl.blend, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(blend = it))) }
                LiquidGlassMorphSegmentedPill(
                    labels = listOf("Stock", "Color", "Texture"),
                    selectedIndex = subTab,
                    onSelect = { subTab = it },
                    backdrop = backdrop,
                    config = glassConfig,
                    heightDp = 34.dp,
                    colorAccurateMode = colorAccurateMode
                )
                when (subTab) {
                    0 -> {
                        val stocks = listOf("500T Tungsten", "250D Daylight", "50D Fine", "Portrait 400", "Slide 100", "Double-X B&W")
                        val formats = listOf("8mm", "16mm", "35mm", "65mm")
                        val prints = listOf("Print 2383 D65", "Print 2383 D55", "Print 2393", "Direct Linear")
                        val lights = listOf("Match Stock", "Daylight 5600K", "Tungsten 3200K")
                        val filters = listOf("None", "85B Warm", "80A Cool", "Mist Color", "Yellow #8")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                CyclerOptionRow("Stock", stocks[fl.stockIndex]) {
                                    onGradeChange(grade.copy(filmLook = fl.copy(stockIndex = (fl.stockIndex + 1) % stocks.size, blend = fl.blend.coerceAtLeast(0.75f))))
                                }
                            }
                            Box(Modifier.weight(1f)) {
                                CyclerOptionRow("Format", formats[fl.formatIndex]) {
                                    onGradeChange(grade.copy(filmLook = fl.copy(formatIndex = (fl.formatIndex + 1) % formats.size)))
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                CyclerOptionRow("Print Stock", prints[fl.printStockIndex]) {
                                    onGradeChange(grade.copy(filmLook = fl.copy(printStockIndex = (fl.printStockIndex + 1) % prints.size)))
                                }
                            }
                            Box(Modifier.weight(1f)) {
                                CyclerOptionRow("Scene Light", lights[fl.sceneLightIndex]) {
                                    onGradeChange(grade.copy(filmLook = fl.copy(sceneLightIndex = (fl.sceneLightIndex + 1) % lights.size)))
                                }
                            }
                        }
                        CyclerOptionRow("Lens Filter", filters[fl.lensFilterIndex]) {
                            onGradeChange(grade.copy(filmLook = fl.copy(lensFilterIndex = (fl.lensFilterIndex + 1) % filters.size)))
                        }
                    }
                    1 -> {
                        PctSlider("Highlight Roll-off", fl.rollOff, 0.25f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(rollOff = it))) }
                        PctSlider("Toe Lift", fl.toe, 0.05f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(toe = it))) }
                        PctSlider("Warmth Drift", fl.warmth, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(warmth = it))) }
                        PctSlider("Print Contrast", fl.printContrast, 0.1f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(printContrast = it))) }
                    }
                    else -> {
                        PctSlider("Organic Grain", fl.textureGrain, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(textureGrain = it))) }
                        PctSlider("Halation Glow", fl.textureHalation, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(textureHalation = it))) }
                        PctSlider("Gate Weave", fl.textureWeave, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmLook = fl.copy(textureWeave = it))) }
                    }
                }
            }

            FilmTool.SUPER_8 -> {
                val s8 = grade.super8
                var sub by remember { mutableIntStateOf(0) }
                ToolHeaderRow("Super 8", { onGradeChange(grade.copy(super8 = Super8Params())) }) {
                    onShowInfo("Super 8", "Replicate classic 8mm reversal and tungsten cartridges with authentic 18fps or 24fps cadence and optical gate softness.")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf("Look", "Frame").forEachIndexed { idx, label ->
                        BasicText(
                            label,
                            style = SeeLutType.Callout.copy(
                                color = if (sub == idx) palette.accent else palette.labelSecondary,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.clickable { sub = idx }
                        )
                    }
                }
                if (sub == 0) {
                    val emulsions = listOf("Classic 64", "Reversal 100D", "50D Fine", "200T Tungsten", "500T Night")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        emulsions.forEachIndexed { idx, em ->
                            val sel = idx == s8.emulsionIndex
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                                    .clickable { onGradeChange(grade.copy(super8 = s8.copy(emulsionIndex = idx, amount = s8.amount.coerceAtLeast(0.6f)))) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) { BasicText(em, style = SeeLutType.Caption.copy(color = Color.White)) }
                        }
                    }
                    BasicText("Cadence", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                    LiquidGlassMorphSegmentedPill(
                        labels = listOf("18 fps", "24 fps"),
                        selectedIndex = if (s8.cadenceFps == 18) 0 else 1,
                        onSelect = { idx ->
                            val fps = if (idx == 0) 18 else 24
                            onGradeChange(grade.copy(super8 = s8.copy(cadenceFps = fps, amount = s8.amount.coerceAtLeast(0.65f))))
                        },
                        backdrop = backdrop,
                        config = glassConfig,
                        heightDp = 36.dp,
                        colorAccurateMode = colorAccurateMode
                    )
                    PctSlider("Amount", s8.amount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(super8 = s8.copy(amount = it))) }
                    PctSlider("Softness", s8.softness, 0.30f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(super8 = s8.copy(softness = it))) }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText("Super-8 Matte Gate Border", style = SeeLutType.Callout.copy(color = Color.White))
                        LiquidGlassSwitch(
                            checked = s8.frameEnabled,
                            onCheckedChange = { onGradeChange(grade.copy(super8 = s8.copy(frameEnabled = it))) }
                        )
                    }
                }
            }

            FilmTool.FILM_DENSITY -> {
                val fd = grade.filmDensity
                ToolHeaderRow("Film Density", { onGradeChange(grade.copy(filmDensity = FilmDensityParams())) }) {
                    onShowInfo("Film Density", "Deepen rich saturated hues downward like silver-halide film density.")
                }
                PctSlider("Density", fd.density, 0f, -0.5f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmDensity = fd.copy(density = it))) }
                PctSlider("Deep Colors", fd.deepBluesReds, 0f, -0.5f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmDensity = fd.copy(deepBluesReds = it))) }
                PctSlider("Shadow Toe", fd.toe, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmDensity = fd.copy(toe = it))) }
            }

            FilmTool.FILM_SAT -> {
                val fs = grade.filmSat
                ToolHeaderRow("Film Saturation", { onGradeChange(grade.copy(filmSat = FilmSatParams())) }) {
                    onShowInfo("Film Saturation", "Photochemical chroma shaping with adjustable tonal Blend, Softness, and Midpoint.")
                }
                PctSlider("Intensity", fs.intensity, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmSat = fs.copy(intensity = it))) }
                PctSlider("Blend", fs.blend, 1f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmSat = fs.copy(blend = it))) }
                PctSlider("Softness", fs.softness, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmSat = fs.copy(softness = it))) }
                PctSlider("Midpoint", fs.midpoint, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmSat = fs.copy(midpoint = it))) }
            }

            FilmTool.DIR_COUPLERS -> {
                val dir = grade.dirCouplers
                ToolHeaderRow("DIR Couplers", { onGradeChange(grade.copy(dirCouplers = DirCouplersParams())) }) {
                    onShowInfo("DIR Couplers", "Developer Inhibitor Releasers increase inter-layer color separation and crisp color contrast.")
                }
                PctSlider("Strength", dir.strength, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(dirCouplers = dir.copy(strength = it))) }
                PctSlider("Color Contrast", dir.colorContrast, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(dirCouplers = dir.copy(colorContrast = it))) }
                PctSlider("Warm / Cool Sep", dir.warmCool, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(dirCouplers = dir.copy(warmCool = it))) }
            }

            FilmTool.TETRA_MIX -> {
                var vIdx by remember { mutableIntStateOf(0) }
                val labels = listOf("Red", "Yellow", "Green", "Cyan", "Blue", "Magenta")
                ToolHeaderRow("Tetra Color Mix", { onGradeChange(grade.copy(tetraMix = TetraMixParams())) }) {
                    onShowInfo("Tetra Color Mix", "Shift and saturate each of the 6 primary/secondary vertices of the RGB color cube independently.")
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    labels.forEachIndexed { idx, n ->
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(if (idx == vIdx) palette.accent else Color.White.copy(alpha = 0.09f))
                                .clickable { vIdx = idx }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) { BasicText(n, style = SeeLutType.Caption.copy(color = Color.White)) }
                    }
                }
                PctSlider("${labels[vIdx]} Hue", grade.tetraMix.hues[vIdx], 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { v ->
                    val nextH = grade.tetraMix.hues.toMutableList().apply { this[vIdx] = v }
                    onGradeChange(grade.copy(tetraMix = grade.tetraMix.copy(hues = nextH)))
                }
                PctSlider("${labels[vIdx]} Sat", grade.tetraMix.sats[vIdx], 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { v ->
                    val nextS = grade.tetraMix.sats.toMutableList().apply { this[vIdx] = v }
                    onGradeChange(grade.copy(tetraMix = grade.tetraMix.copy(sats = nextS)))
                }
            }

            FilmTool.FILMIC_SPLIT -> {
                val fs = grade.filmicSplit
                ToolHeaderRow("Filmic Split", { onGradeChange(grade.copy(filmicSplit = FilmicSplitParams())) }) {
                    onShowInfo("Filmic Split", "Classic split-toning independently coloring shadow depths and highlight roll-off.")
                }
                DegSlider("Shadow Hue", fs.shadowHue, 210f, 0f..360f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmicSplit = fs.copy(shadowHue = it))) }
                PctSlider("Shadow Sat", fs.shadowSat, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmicSplit = fs.copy(shadowSat = it))) }
                DegSlider("Highlight Hue", fs.highlightHue, 40f, 0f..360f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmicSplit = fs.copy(highlightHue = it))) }
                PctSlider("Highlight Sat", fs.highlightSat, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmicSplit = fs.copy(highlightSat = it))) }
                PctSlider("Balance", fs.balance, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(filmicSplit = fs.copy(balance = it))) }
            }

            FilmTool.BLEACH_BYPASS -> {
                val bb = grade.bleachBypass
                ToolHeaderRow("Bleach Bypass", { onGradeChange(grade.copy(bleachBypass = BleachBypassParams())) }) {
                    onShowInfo("Bleach Bypass", "Silver-retention processing creating punchy metallic contrast and moody muted saturation.")
                }
                PctSlider("Amount", bb.amount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(bleachBypass = bb.copy(amount = it))) }
                PctSlider("Contrast Boost", bb.contrastBoost, 0.35f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(bleachBypass = bb.copy(contrastBoost = it))) }
                PctSlider("Desaturation", bb.desat, 0.55f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(bleachBypass = bb.copy(desat = it))) }
                PctSlider("Highlight Protect", bb.highlightProtect, 0.4f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(bleachBypass = bb.copy(highlightProtect = it))) }
            }

            FilmTool.SATURATE -> {
                val st = grade.saturateTool
                ToolHeaderRow("Saturate", { onGradeChange(grade.copy(saturateTool = SaturateToolParams())) }) {
                    onShowInfo("Saturate", "Skin-tone-aware global & shadow saturation boost.")
                }
                PctSlider("Amount", st.amount, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(saturateTool = st.copy(amount = it))) }
                PctSlider("Skin Protect", st.skinProtect, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(saturateTool = st.copy(skinProtect = it))) }
                PctSlider("Shadow Sat", st.shadowSat, 0f, -0.5f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(saturateTool = st.copy(shadowSat = it))) }
            }

            FilmTool.THREE_STRIP -> {
                val ts = grade.threeStrip
                ToolHeaderRow("3-Strip Color", { onGradeChange(grade.copy(threeStrip = ThreeStripParams())) }) {
                    onShowInfo("3-Strip Color", "Emulate classic three-strip dye transfer separation with deep primary reds, emeralds, and rich cyans.")
                }
                PctSlider("Strength", ts.strength, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(threeStrip = ts.copy(strength = it))) }
                PctSlider("Red / Cyan", ts.redCyan, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(threeStrip = ts.copy(redCyan = it))) }
                PctSlider("Green / Magenta", ts.greenMagenta, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(threeStrip = ts.copy(greenMagenta = it))) }
                PctSlider("Warmth", ts.warmth, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(threeStrip = ts.copy(warmth = it))) }
            }

            FilmTool.FOLIAGE -> {
                val fl = grade.foliage
                ToolHeaderRow("Foliage", { onGradeChange(grade.copy(foliage = FoliageParams())) }) {
                    onShowInfo("Foliage", "Isolate botanical greens/yellows for emerald cinema tones or golden autumn foliage.")
                }
                PctSlider("Hue Shift", fl.shift, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(foliage = fl.copy(shift = it))) }
                PctSlider("Richness", fl.richness, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(foliage = fl.copy(richness = it))) }
                PctSlider("Warmth", fl.warmth, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(foliage = fl.copy(warmth = it))) }
                PctSlider("Luminance", fl.lum, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(foliage = fl.copy(lum = it))) }
            }

            FilmTool.PRINT_SIM -> {
                val ps = grade.printSim
                ToolHeaderRow("Print Simulation", { onGradeChange(grade.copy(printSim = PrintSimParams())) }) {
                    onShowInfo("Print Simulation", "Simulate darkroom optical paper density, black point toe, highlight compression, and paper contrast.")
                }
                PctSlider("Paper Density", ps.density, 0f, -0.5f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(printSim = ps.copy(density = it))) }
                PctSlider("Black Point", ps.blackPoint, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(printSim = ps.copy(blackPoint = it))) }
                PctSlider("Highlight Roll-off", ps.rollOff, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(printSim = ps.copy(rollOff = it))) }
                PctSlider("Print Contrast", ps.contrast, 0f, -0.5f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(printSim = ps.copy(contrast = it))) }
            }
        }
    }
}

@Composable
fun OpticalEffectsDrawerContent(
    tool: EffectTool,
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    onShowInfo: (String, String) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val e = grade.effects
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (tool) {
            EffectTool.GRAIN -> {
                ToolHeaderRow("Grain", { onGradeChange(grade.copy(effects = e.copy(grainAmount = 0f, grainSize = 0.35f, grainRoughness = 0.5f))) }) {
                    onShowInfo("Grain", "Organic silver-halide film grain modulated gently in midtones.")
                }
                PctSlider("Amount", e.grainAmount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(grainAmount = it))) }
                PctSlider("Size", e.grainSize, 0.35f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(grainSize = it))) }
                PctSlider("Roughness", e.grainRoughness, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(grainRoughness = it))) }
            }
            EffectTool.HALATION -> {
                ToolHeaderRow("Halation", { onGradeChange(grade.copy(effects = e.copy(halationAmount = 0f))) }) {
                    onShowInfo("Halation", "Red-orange emulsion scatter around specular highlights.")
                }
                PctSlider("Amount", e.halationAmount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(halationAmount = it))) }
                PctSlider("Threshold", e.halationThreshold, 0.65f, 0.1f..0.95f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(halationThreshold = it))) }
                PctSlider("Spread", e.halationSpread, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(halationSpread = it))) }
                PctSlider("Warmth", e.halationWarmth, 0.7f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(halationWarmth = it))) }
            }
            EffectTool.DIFFUSION -> {
                ToolHeaderRow("Diffusion", { onGradeChange(grade.copy(effects = e.copy(diffusionAmount = 0f))) }) {
                    onShowInfo("Diffusion", "Silky optical mist softening highlights and skin texture.")
                }
                PctSlider("Amount", e.diffusionAmount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(diffusionAmount = it))) }
                PctSlider("Radius", e.diffusionRadius, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(diffusionRadius = it))) }
            }
            EffectTool.BLOOM -> {
                ToolHeaderRow("Bloom", { onGradeChange(grade.copy(effects = e.copy(bloomIntensity = 0f, bloomThreshold = 0.5f, bloomRadius = 0.5f, bloomWarmth = 0f))) }) {
                    onShowInfo("Bloom", "Radiant atmospheric glow expanding out of highlights above threshold.")
                }
                PctSlider("Intensity", e.bloomIntensity, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(bloomIntensity = it))) }
                PctSlider("Threshold", e.bloomThreshold, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(bloomThreshold = it))) }
                PctSlider("Radius", e.bloomRadius, 0.5f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(bloomRadius = it))) }
                PctSlider("Warmth", e.bloomWarmth, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(bloomWarmth = it))) }
            }
            EffectTool.GATE_WEAVE -> {
                ToolHeaderRow("Gate Weave", { onGradeChange(grade.copy(effects = e.copy(gateWeaveAmount = 0f))) }) {
                    onShowInfo("Gate Weave", "Organic projector mechanical frame jitter across video playback and exports.")
                }
                PctSlider("Amount", e.gateWeaveAmount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(gateWeaveAmount = it))) }
                PctSlider("Frequency", e.gateWeaveFreq, 0.4f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(gateWeaveFreq = it))) }
            }
            EffectTool.CINE_FRAME -> {
                val modes = listOf("Off", "2.39:1 Scope", "1.85:1 Flat", "4:3 Classic", "1:1 Square", "White Matte")
                ToolHeaderRow("Cinematic Frame", { onGradeChange(grade.copy(effects = e.copy(cinematicFrameMode = 0))) }) {
                    onShowInfo("Cinematic Frame", "Frame media inside authentic theater aspect mattes or gallery borders.")
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    modes.forEachIndexed { idx, label ->
                        val sel = e.cinematicFrameMode == idx
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(if (sel) LocalSeeLutColors.current.accent else Color.White.copy(alpha = 0.09f))
                                .clickable { onGradeChange(grade.copy(effects = e.copy(cinematicFrameMode = idx))) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) { BasicText(label, style = SeeLutType.Caption.copy(color = Color.White)) }
                    }
                }
                if (e.cinematicFrameMode == 5) {
                    PctSlider("Border Width", e.cinematicBorderPx / 0.16f, 0.37f, 0.05f..1f, backdrop, glassConfig, colorAccurateMode) {
                        onGradeChange(grade.copy(effects = e.copy(cinematicBorderPx = it * 0.16f)))
                    }
                }
            }
            EffectTool.CRT -> {
                ToolHeaderRow("CRT Emulation", { onGradeChange(grade.copy(effects = e.copy(crtAmount = 0f))) }) {
                    onShowInfo("CRT Emulation", "Analog CRT phosphor grille, scanlines, and convex tube curvature.")
                }
                PctSlider("Intensity", e.crtAmount, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(crtAmount = it))) }
                PctSlider("Scanlines", e.crtScanlines, 0.45f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(crtScanlines = it))) }
                PctSlider("Tube Curve", e.crtCurvature, 0.25f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(crtCurvature = it))) }
            }
            EffectTool.CA -> {
                ToolHeaderRow("Chromatic Aberration", { onGradeChange(grade.copy(effects = e.copy(chromaticAberration = 0f))) }) {
                    onShowInfo("Chromatic Aberration", "Optical lens lateral R/B dispersion stronger near frame edges.")
                }
                PctSlider("Intensity", e.chromaticAberration, 0f, 0f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(chromaticAberration = it))) }
            }
            EffectTool.LENS_DIST -> {
                ToolHeaderRow("Lens Distortion & Vignette", { onGradeChange(grade.copy(effects = e.copy(lensDistortion = 0f, vignetteAmount = 0f))) }) {
                    onShowInfo("Lens Distortion & Vignette", "Barrel/pincushion lens warp paired with smooth optical vignette.")
                }
                PctSlider("Barrel / Pincushion", e.lensDistortion, 0f, -1f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(lensDistortion = it))) }
                PctSlider("Vignette", e.vignetteAmount, 0f, -0.5f..1f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(vignetteAmount = it))) }
                PctSlider("Vignette Midpoint", e.vignetteMidpoint, 0.5f, 0.1f..0.95f, backdrop, glassConfig, colorAccurateMode) { onGradeChange(grade.copy(effects = e.copy(vignetteMidpoint = it))) }
            }
        }
    }
}

@Composable
fun PresetsDrawerContent(
    presets: List<SavedPreset>,
    sourceThumb: Bitmap?,
    onSaveCurrentLook: () -> Unit,
    onApplyPreset: (SavedPreset) -> Unit,
    onDeletePreset: (SavedPreset) -> Unit,
    onShowInfo: (String, String) -> Unit
) {
    val palette = LocalSeeLutColors.current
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
            BasicText("Presets", style = SeeLutType.Headline.copy(color = Color.White))
            SmallHeaderBtn(R.drawable.ic_info, "Info") {
                onShowInfo("Presets", "Save your entire multi-tool look recipe as a reusable preset card or tap any card below to apply.")
            }
        }

        // Cyan CTA matching screenshot 205701 / 205737
        Row(
            modifier = Modifier
                .clip(Capsule())
                .background(palette.accent)
                .clickable(onClick = onSaveCurrentLook)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_bookmark_add),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(18.dp)
            )
            BasicText("Save current look", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
        }

        val customPresets = presets.filter { !it.isBuiltIn }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (customPresets.isEmpty()) {
                item(key = "empty_presets") {
                    Box(
                        Modifier
                            .width(142.dp)
                            .height(106.dp)
                            .padding(end = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicText(
                            "No presets yet — save the current look to start.",
                            style = SeeLutType.Caption.copy(color = palette.labelTertiary)
                        )
                    }
                }
            }
            items(presets, key = { it.id }) { preset ->
                PresetPreviewCard(
                    preset = preset,
                    baseBitmap = sourceThumb,
                    onClick = { onApplyPreset(preset) },
                    onDelete = if (!preset.isBuiltIn) ({ onDeletePreset(preset) }) else null
                )
            }
        }
    }
}

@Composable
private fun PresetPreviewCard(
    preset: SavedPreset,
    baseBitmap: Bitmap?,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val palette = LocalSeeLutColors.current
    val cacheKey = remember(preset.id, baseBitmap?.generationId) { "preset_${preset.id}_${baseBitmap?.generationId ?: 0}" }
    var thumb by remember(cacheKey) { mutableStateOf(ThumbnailCache.get(cacheKey)) }

    LaunchedEffect(cacheKey, baseBitmap) {
        if (thumb != null) return@LaunchedEffect
        val base = baseBitmap ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.Default) {
            val scaled = Bitmap.createScaledBitmap(base, 150, (150f * base.height / base.width.coerceAtLeast(1)).toInt().coerceAtLeast(84), true)
            val lut = BuiltInLuts.all.firstOrNull { it.id == preset.grade.lutId }
            val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
            NativeColorBridge.gradeBitmap(scaled, out, preset.grade, lut)
            scaled.recycle()
            ThumbnailCache.put(cacheKey, out)
            out
        }
    }

    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .width(126.dp)
            .clip(shape)
            .background(Color.White)
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(86.dp)
                .background(Color(0xFF14161A))
        ) {
            thumb?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = preset.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (onDelete != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("×", style = SeeLutType.Callout.copy(color = palette.destructive))
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText(
                preset.name,
                style = SeeLutType.Caption.copy(color = Color(0xFF121418), fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CropGeometryDrawerContent(
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    onShowInfo: (String, String) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    val crop = grade.crop
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ToolHeaderRow("Crop & Geometry", { onGradeChange(grade.copy(crop = CropTransformParams())) }) {
            onShowInfo("Crop & Geometry", "Select aspect ratios, straighten tilt (-45°..+45°), rotate 90°, flip horizontal/vertical, or crop interactively.")
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CropAspectPreset.entries.forEach { preset ->
                val sel = preset == crop.aspectPreset
                Box(
                    Modifier
                        .clip(Capsule())
                        .background(if (sel) palette.accent else Color.White.copy(alpha = 0.09f))
                        .clickable {
                            val r = preset.ratio
                            val (l, t, rt, b) = if (r == null) listOf(0f, 0f, 1f, 1f)
                            else if (r >= 1f) {
                                val insetY = ((1f - 1f / r) * 0.35f).coerceIn(0f, 0.35f)
                                listOf(0f, insetY, 1f, 1f - insetY)
                            } else {
                                val insetX = ((1f - r) * 0.35f).coerceIn(0f, 0.35f)
                                listOf(insetX, 0f, 1f - insetX, 1f)
                            }
                            onGradeChange(grade.copy(crop = crop.copy(aspectPreset = preset, left = l, top = t, right = rt, bottom = b)))
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) { BasicText(preset.label, style = SeeLutType.Caption.copy(color = Color.White)) }
            }
        }

        LiquidGlassSlider(
            label = "Straighten",
            value = crop.straightenDeg,
            defaultValue = 0f,
            valueRange = -45f..45f,
            onValueChange = { onGradeChange(grade.copy(crop = crop.copy(straightenDeg = it))) },
            backdrop = backdrop,
            config = glassConfig,
            valueFormatter = { String.format(Locale.US, "%.1f°", it) },
            colorAccurateMode = colorAccurateMode
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionPill("Rotate 90°", Modifier.weight(1f)) {
                onGradeChange(grade.copy(crop = crop.copy(rotate90Count = (crop.rotate90Count + 1) % 4)))
            }
            ActionPill(if (crop.flipH) "Flip H ✓" else "Flip H", Modifier.weight(1f)) {
                onGradeChange(grade.copy(crop = crop.copy(flipH = !crop.flipH)))
            }
            ActionPill(if (crop.flipV) "Flip V ✓" else "Flip V", Modifier.weight(1f)) {
                onGradeChange(grade.copy(crop = crop.copy(flipV = !crop.flipV)))
            }
        }
    }
}

@Composable
fun ExportLutDrawerContent(
    previewBitmap: Bitmap?,
    onExportCube: (Int) -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    var cubeSizeIdx by remember { mutableIntStateOf(1) } // 0=33, 1=64 matching 205727
    val cubeSize = if (cubeSizeIdx == 0) 33 else 64

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 248.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BasicText("Export Filters As LUT", style = SeeLutType.Title.copy(color = Color.White))

        if (previewBitmap != null) {
            Image(
                bitmap = previewBitmap.asImageBitmap(),
                contentDescription = "LUT Bake Preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
            )
        }

        BasicText(
            "Masks, Crop, Grain, Sharpness, Bloom, Halation and other spatial effects will not be included in the LUT export.",
            style = SeeLutType.Caption.copy(color = palette.labelTertiary)
        )

        BasicText("Cube LUT Size", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))

        LiquidGlassMorphSegmentedPill(
            labels = listOf("Cube 33", "Cube 64"),
            selectedIndex = cubeSizeIdx,
            onSelect = { cubeSizeIdx = it },
            backdrop = backdrop,
            config = glassConfig,
            heightDp = 40.dp,
            colorAccurateMode = colorAccurateMode
        )

        BasicText(
            if (cubeSize == 64) {
                "Cube 64 — A higher-resolution 3D LUT (64x64x64). Finer colour gradation and better precision for professional grading, at a larger file size."
            } else {
                "Cube 33 — Standard 3D LUT resolution (33x33x33). Fast real-time playback compatibility across desktop NLEs, cameras, and mobile apps."
            },
            style = SeeLutType.Caption.copy(color = palette.labelSecondary)
        )

        Box(
            Modifier
                .fillMaxWidth()
                .clip(Capsule())
                .background(palette.accent)
                .clickable { onExportCube(cubeSize) }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText("Export .$cubeSize.cube", style = SeeLutType.Headline.copy(color = Color.White))
        }
    }
}

@Composable
private fun ToolHeaderRow(title: String, onReset: () -> Unit, onInfo: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(title, style = SeeLutType.Headline.copy(color = Color.White))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallHeaderBtn(R.drawable.ic_reset, "Reset $title", onReset)
            SmallHeaderBtn(R.drawable.ic_info, "$title Info", onInfo)
        }
    }
}

@Composable
private fun SmallHeaderBtn(@DrawableRes iconRes: Int, desc: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.09f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = desc,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun CyclerOptionRow(title: String, valueLabel: String, onClick: () -> Unit) {
    val palette = LocalSeeLutColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(title, style = SeeLutType.Caption.copy(color = palette.labelSecondary))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.07f))
                .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(valueLabel, style = SeeLutType.Callout.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Image(
                painter = painterResource(R.drawable.ic_sort),
                contentDescription = "Cycle $title",
                colorFilter = ColorFilter.tint(palette.labelSecondary),
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun HslBandRow(selectedBand: Int, onSelect: (Int) -> Unit) {
    val bandColors = listOf(
        Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), Color(0xFF34C759),
        Color(0xFF32ADE6), Color(0xFF0A84FF), Color(0xFFAF52DE), Color(0xFFFF2D55)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        HslBandName.entries.forEachIndexed { idx, band ->
            val sel = idx == selectedBand
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    Modifier
                        .size(if (sel) 22.dp else 18.dp)
                        .clip(CircleShape)
                        .background(bandColors[idx])
                        .border(if (sel) 2.dp else 0.5.dp, Color.White, CircleShape)
                )
                BasicText(
                    band.label.take(3),
                    style = androidx.compose.ui.text.TextStyle(
                        color = if (sel) Color.White else LocalSeeLutColors.current.labelTertiary,
                        fontSize = 9.5.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun PctSlider(
    label: String,
    value: Float,
    defaultValue: Float,
    range: ClosedFloatingPointRange<Float>,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onChange: (Float) -> Unit
) {
    LiquidGlassSlider(
        label = label,
        value = value * 100f,
        defaultValue = defaultValue * 100f,
        valueRange = (range.start * 100f)..(range.endInclusive * 100f),
        onValueChange = { onChange(it / 100f) },
        backdrop = backdrop,
        config = glassConfig,
        valueFormatter = { v -> "${if (v > 0.5f && range.start < 0f) "+" else ""}${v.toInt()}" },
        colorAccurateMode = colorAccurateMode
    )
}

@Composable
private fun DegSlider(
    label: String,
    value: Float,
    defaultValue: Float,
    range: ClosedFloatingPointRange<Float>,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onChange: (Float) -> Unit
) {
    LiquidGlassSlider(
        label = label,
        value = value,
        defaultValue = defaultValue,
        valueRange = range,
        onValueChange = onChange,
        backdrop = backdrop,
        config = glassConfig,
        valueFormatter = { "${it.toInt()}°" },
        colorAccurateMode = colorAccurateMode
    )
}

@Composable
private fun ActionPill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(Capsule())
            .background(Color.White.copy(alpha = 0.10f))
            .border(0.6.dp, Color.White.copy(alpha = 0.16f), Capsule())
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(label, style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.Medium))
    }
}
