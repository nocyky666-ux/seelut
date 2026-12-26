package com.seelut.app.color

import kotlin.math.abs

data class CurvePoint(val x: Float, val y: Float)

enum class CurveChannel(val label: String) {
    MASTER("Y"),
    RED("R"),
    GREEN("G"),
    BLUE("B")
}

enum class CurveMode(val label: String) {
    CUSTOM("Custom"),
    HUE_VS_HUE("Hue Vs Hue"),
    HUE_VS_SAT("Hue Vs Sat"),
    HUE_VS_LUM("Hue Vs Lum"),
    LUM_VS_SAT("Lum Vs Sat")
}

enum class ColorWheelRole(val label: String) {
    LIFT("Lift"),
    GAMMA("Gamma"),
    GAIN("Gain"),
    OFFSET("Offset")
}

enum class ToneWheelRole(val label: String) {
    SHADOW("Shadow"),
    MIDTONE("Midtone"),
    HIGHLIGHT("Highlight")
}

enum class ColorGradeZone(val label: String, val dotColorHex: Long) {
    SHADOWS("Shadows", 0xFFBDE8F5),
    MIDTONES("Midtones", 0xFFFDF2CA),
    HIGHLIGHTS("Highlights", 0xFFE6ECF5),
    GLOBAL("Global", 0xFF42A5F5)
}

data class ColorWheelValue(
    val r: Float = 0f,
    val g: Float = 0f,
    val b: Float = 0f,
    val luma: Float = 0f
) {
    fun isIdentity(): Boolean = r == 0f && g == 0f && b == 0f && luma == 0f
}

enum class MaskShapeType(val id: Int, val label: String) {
    NONE(0, "All"),
    CIRCLE(1, "Radial Mask"),
    LINEAR(2, "Linear Mask"),
    RECT(3, "Rect Mask"),
    DRAW(4, "Draw Mask"),
    QUALIFIER(5, "HSL Qualifier")
}

data class MaskStrokePoint(
    val x: Float,
    val y: Float,
    val radius: Float = 0.06f,
    val erase: Boolean = false,
    val newStroke: Boolean = false
)

data class MaskQualifierParams(
    val hueCenter: Float = 0.55f,
    val hueWidth: Float = 0.16f,
    val satMin: Float = 0.15f,
    val satMax: Float = 1.0f,
    val lumMin: Float = 0.05f,
    val lumMax: Float = 0.95f,
    val softness: Float = 0.25f
)

data class MaskLocalGrade(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val wheelR: Float = 0f,
    val wheelG: Float = 0f,
    val wheelB: Float = 0f
) {
    fun isIdentity(): Boolean =
        exposure == 0f && contrast == 0f && highlights == 0f && shadows == 0f &&
            temperature == 0f && tint == 0f && saturation == 0f &&
            wheelR == 0f && wheelG == 0f && wheelB == 0f
}

data class MaskLayer(
    val id: String,
    val type: MaskShapeType,
    val name: String = type.label,
    val enabled: Boolean = true,
    val invert: Boolean = false,
    val feather: Float = 0.25f,
    val opacity: Float = 1.0f,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val radiusX: Float = 0.34f,
    val radiusY: Float = 0.34f,
    val angleDeg: Float = 0f,
    val drawStrokes: List<MaskStrokePoint> = emptyList(),
    val qualifier: MaskQualifierParams = MaskQualifierParams(),
    val localGrade: MaskLocalGrade = MaskLocalGrade()
)

data class MaskParams(
    val type: MaskShapeType = MaskShapeType.NONE,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val radiusX: Float = 0.35f,
    val radiusY: Float = 0.35f,
    val angleDeg: Float = 0f,
    val feather: Float = 0.25f,
    val invert: Boolean = false,
    val showOverlay: Boolean = true
)

enum class HslBandName(val label: String, val centerHueDeg: Float) {
    RED("Red", 0f),
    ORANGE("Orange", 30f),
    YELLOW("Yellow", 60f),
    GREEN("Green", 120f),
    AQUA("Aqua", 180f),
    BLUE("Blue", 240f),
    PURPLE("Purple", 275f),
    MAGENTA("Magenta", 320f)
}

data class HslBandAdjustment(
    val hueShift: Float = 0f,
    val satShift: Float = 0f,
    val lumShift: Float = 0f
)

enum class ColorSpaceOption(val id: Int, val label: String) {
    SRGB_709(0, "Rec.709 / sRGB"),
    GENERIC_LOG(1, "Standard Log-C"),
    CINE_LOG(2, "Cine-Log 3"),
    SOFT_LOG(3, "Flat Soft-Log"),
    HLG(4, "BT.2100 HLG"),
    PQ(5, "BT.2100 PQ HDR"),
    ACESCCT(6, "ACEScct"),
    LINEAR(7, "Linear")
}

enum class OutputColorSpaceOption(val id: Int, val label: String) {
    SRGB_709(0, "Rec.709 / sRGB"),
    DISPLAY_P3(1, "Display P3"),
    REC2020(2, "Rec.2020"),
    ACESCCT(3, "ACEScct"),
    PRINT_24(4, "Print Gamma 2.4"),
    LINEAR(5, "Linear")
}

enum class ToneMapOption(val id: Int, val label: String) {
    NONE(0, "None"),
    REINHARD(1, "Reinhard Soft"),
    ACES_FILMIC(2, "Filmic S-Curve"),
    LUMA_ROLLOFF(3, "Luma Roll-off")
}

data class CstParams(
    val inputSpace: ColorSpaceOption = ColorSpaceOption.SRGB_709,
    val outputSpace: OutputColorSpaceOption = OutputColorSpaceOption.SRGB_709,
    val toneMap: ToneMapOption = ToneMapOption.NONE
) {
    fun isIdentity(): Boolean =
        inputSpace == ColorSpaceOption.SRGB_709 &&
            outputSpace == OutputColorSpaceOption.SRGB_709 &&
            toneMap == ToneMapOption.NONE
}

data class ToneWheelsParams(
    val shadow: ColorWheelValue = ColorWheelValue(),
    val midtone: ColorWheelValue = ColorWheelValue(),
    val highlight: ColorWheelValue = ColorWheelValue(),
    val lowRange: Float = 0.333f,
    val highRange: Float = 0.550f
) {
    fun isIdentity(): Boolean =
        shadow.isIdentity() && midtone.isIdentity() && highlight.isIdentity()
}

data class ColorGradeToolParams(
    val shadows: ColorWheelValue = ColorWheelValue(),
    val midtones: ColorWheelValue = ColorWheelValue(),
    val highlights: ColorWheelValue = ColorWheelValue(),
    val global: ColorWheelValue = ColorWheelValue(),
    val shadowsEnabled: Boolean = true,
    val midtonesEnabled: Boolean = true,
    val highlightsEnabled: Boolean = true,
    val globalEnabled: Boolean = true,
    val blending: Float = 0.60f,
    val bypassed: Boolean = false
) {
    fun isIdentity(): Boolean =
        shadows.isIdentity() && midtones.isIdentity() && highlights.isIdentity() && global.isIdentity()
}

data class ColorRangesParams(
    val shadowContrast: Float = 0f,
    val midContrast: Float = 0f,
    val highContrast: Float = 0f,
    val shadowSat: Float = 0f,
    val highSat: Float = 0f,
    val pivotShift: Float = 0f
) {
    fun isIdentity(): Boolean =
        shadowContrast == 0f && midContrast == 0f && highContrast == 0f &&
            shadowSat == 0f && highSat == 0f && pivotShift == 0f
}

data class ChannelMixerParams(
    val redR: Float = 1f, val redG: Float = 0f, val redB: Float = 0f, val redConst: Float = 0f,
    val greenR: Float = 0f, val greenG: Float = 1f, val greenB: Float = 0f, val greenConst: Float = 0f,
    val blueR: Float = 0f, val blueG: Float = 0f, val blueB: Float = 1f, val blueConst: Float = 0f,
    val monochrome: Boolean = false,
    val preserveLuminance: Boolean = true
) {
    fun isIdentity(): Boolean =
        !monochrome && redR == 1f && redG == 0f && redB == 0f && redConst == 0f &&
            greenR == 0f && greenG == 1f && greenB == 0f && greenConst == 0f &&
            blueR == 0f && blueG == 0f && blueB == 1f && blueConst == 0f
}

data class ColorSeparationParams(
    val cyanRed: Float = 0f,
    val magentaGreen: Float = 0f,
    val yellowBlue: Float = 0f,
    val spread: Float = 0f
) {
    fun isIdentity(): Boolean =
        cyanRed == 0f && magentaGreen == 0f && yellowBlue == 0f && spread == 0f
}

data class DetailsParams(
    val sharpen: Float = 0f,
    val clarity: Float = 0f,
    val noiseReduction: Float = 0f
) {
    fun isIdentity(): Boolean = sharpen == 0f && clarity == 0f && noiseReduction == 0f
}

data class FilmLookParams(
    val blend: Float = 0f,
    val stockIndex: Int = 0,       // 0=500T, 1=250D, 2=50D, 3=Portrait 400, 4=Slide 100, 5=Double-X B&W
    val formatIndex: Int = 2,      // 0=8mm, 1=16mm, 2=35mm, 3=65mm
    val outputIndex: Int = 0,      // 0=Print, 1=Negative, 2=Slide
    val printStockIndex: Int = 0,  // 0=Print 2383 D65, 1=Print 2383 D55, 2=Print 2393, 3=Direct Linear
    val sceneLightIndex: Int = 0,  // 0=Match Stock, 1=Daylight 5600K, 2=Tungsten 3200K
    val lensFilterIndex: Int = 0,  // 0=None, 1=85B Warm, 2=80A Cool, 3=Mist Color, 4=Yellow #8
    val rollOff: Float = 0.25f,
    val toe: Float = 0.05f,
    val warmth: Float = 0f,
    val printContrast: Float = 0.10f,
    val textureGrain: Float = 0f,
    val textureHalation: Float = 0f,
    val textureWeave: Float = 0f
) {
    fun isIdentity(): Boolean = blend <= 0f
}

data class Super8Params(
    val amount: Float = 0f,
    val emulsionIndex: Int = 0,    // 0=Classic 64, 1=Reversal 100D, 2=50D, 3=200T, 4=500T
    val cadenceFps: Int = 24,      // 18 or 24
    val softness: Float = 0.30f,
    val frameEnabled: Boolean = false
) {
    fun isIdentity(): Boolean = amount <= 0f && !frameEnabled
}

data class FilmDensityParams(
    val density: Float = 0f,
    val deepBluesReds: Float = 0f,
    val rollOff: Float = 0f,
    val toe: Float = 0f
) {
    fun isIdentity(): Boolean = density == 0f && deepBluesReds == 0f && rollOff == 0f && toe == 0f
}

data class FilmSatParams(
    val intensity: Float = 0f,
    val blend: Float = 1f,
    val softness: Float = 0.5f,
    val midpoint: Float = 0.5f
) {
    fun isIdentity(): Boolean = intensity == 0f
}

data class DirCouplersParams(
    val strength: Float = 0f,
    val colorContrast: Float = 0f,
    val warmCool: Float = 0f
) {
    fun isIdentity(): Boolean = strength <= 0f
}

data class TetraMixParams(
    val hues: List<Float> = List(6) { 0f }, // R, Y, G, C, B, M
    val sats: List<Float> = List(6) { 0f }
) {
    fun isIdentity(): Boolean = hues.all { it == 0f } && sats.all { it == 0f }
}

data class FilmicSplitParams(
    val shadowHue: Float = 210f,
    val shadowSat: Float = 0f,
    val highlightHue: Float = 40f,
    val highlightSat: Float = 0f,
    val balance: Float = 0f
) {
    fun isIdentity(): Boolean = shadowSat <= 0f && highlightSat <= 0f
}

data class BleachBypassParams(
    val amount: Float = 0f,
    val contrastBoost: Float = 0.35f,
    val desat: Float = 0.55f,
    val highlightProtect: Float = 0.40f
) {
    fun isIdentity(): Boolean = amount <= 0f
}

data class SaturateToolParams(
    val amount: Float = 0f,
    val skinProtect: Float = 0.5f,
    val shadowSat: Float = 0f
) {
    fun isIdentity(): Boolean = amount == 0f && shadowSat == 0f
}

data class ThreeStripParams(
    val strength: Float = 0f,
    val redCyan: Float = 0f,
    val greenMagenta: Float = 0f,
    val warmth: Float = 0f
) {
    fun isIdentity(): Boolean = strength <= 0f
}

data class FoliageParams(
    val shift: Float = 0f,
    val richness: Float = 0f,
    val warmth: Float = 0f,
    val lum: Float = 0f
) {
    fun isIdentity(): Boolean = shift == 0f && richness == 0f && warmth == 0f && lum == 0f
}

data class PrintSimParams(
    val density: Float = 0f,
    val blackPoint: Float = 0f,
    val rollOff: Float = 0f,
    val contrast: Float = 0f
) {
    fun isIdentity(): Boolean = density == 0f && blackPoint == 0f && rollOff == 0f && contrast == 0f
}

data class OpticalEffectsParams(
    val grainAmount: Float = 0f,
    val grainSize: Float = 0.35f,
    val grainRoughness: Float = 0.50f,
    val halationAmount: Float = 0f,
    val halationThreshold: Float = 0.65f,
    val halationSpread: Float = 0.50f,
    val halationWarmth: Float = 0.70f,
    val diffusionAmount: Float = 0f,
    val diffusionRadius: Float = 0.50f,
    val bloomIntensity: Float = 0f,
    val bloomThreshold: Float = 0.50f,
    val bloomRadius: Float = 0.50f,
    val bloomWarmth: Float = 0f,
    val gateWeaveAmount: Float = 0f,
    val gateWeaveFreq: Float = 0.4f,
    val cinematicFrameMode: Int = 0, // 0=Off,1=2.39:1,2=1.85:1,3=4:3,4=1:1,5=WhiteGallery
    val cinematicBorderPx: Float = 0.06f,
    val crtAmount: Float = 0f,
    val crtScanlines: Float = 0.45f,
    val crtCurvature: Float = 0.25f,
    val chromaticAberration: Float = 0f,
    val lensDistortion: Float = 0f,
    val vignetteAmount: Float = 0f,
    val vignetteMidpoint: Float = 0.5f,
    val vignetteFeather: Float = 0.5f
) {
    fun isIdentity(): Boolean =
        grainAmount <= 0f && halationAmount <= 0f && diffusionAmount <= 0f &&
            bloomIntensity <= 0f && gateWeaveAmount <= 0f && cinematicFrameMode == 0 &&
            crtAmount <= 0f && chromaticAberration <= 0f && lensDistortion == 0f && vignetteAmount == 0f
}

enum class CropAspectPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    FREE("Free", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_1_1("1:1", 1f),
    RATIO_SCOPE("2.39:1", 2.39f)
}

data class CropTransformParams(
    val aspectPreset: CropAspectPreset = CropAspectPreset.ORIGINAL,
    val straightenDeg: Float = 0f,
    val rotate90Count: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    fun isIdentity(): Boolean =
        aspectPreset == CropAspectPreset.ORIGINAL &&
            abs(straightenDeg) < 0.01f &&
            (rotate90Count % 4) == 0 &&
            !flipH && !flipV &&
            left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f
}

data class ColorGradeParams(
    val exposure: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val fade: Float = 0f,
    val liftWheel: ColorWheelValue = ColorWheelValue(),
    val gammaWheel: ColorWheelValue = ColorWheelValue(),
    val gainWheel: ColorWheelValue = ColorWheelValue(),
    val offsetWheel: ColorWheelValue = ColorWheelValue(),
    val lumMix: Float = 1f,
    val toneWheels: ToneWheelsParams = ToneWheelsParams(),
    val colorGradeTool: ColorGradeToolParams = ColorGradeToolParams(),
    val colorRanges: ColorRangesParams = ColorRangesParams(),
    val cst: CstParams = CstParams(),
    val channelMixer: ChannelMixerParams = ChannelMixerParams(),
    val colorSeparation: ColorSeparationParams = ColorSeparationParams(),
    val details: DetailsParams = DetailsParams(),
    val masterCurve: List<CurvePoint> = defaultCurve(),
    val redCurve: List<CurvePoint> = defaultCurve(),
    val greenCurve: List<CurvePoint> = defaultCurve(),
    val blueCurve: List<CurvePoint> = defaultCurve(),
    val hueVsHueCurve: List<CurvePoint> = defaultSecondaryCurve(),
    val hueVsSatCurve: List<CurvePoint> = defaultSecondaryCurve(),
    val hueVsLumCurve: List<CurvePoint> = defaultSecondaryCurve(),
    val lumVsSatCurve: List<CurvePoint> = defaultSecondaryCurve(),
    val curvesBypassed: Boolean = false,
    val hslBands: List<HslBandAdjustment> = List(8) { HslBandAdjustment() },
    val colorLuminance: List<Float> = List(8) { 0f },
    val filmLook: FilmLookParams = FilmLookParams(),
    val super8: Super8Params = Super8Params(),
    val filmDensity: FilmDensityParams = FilmDensityParams(),
    val filmSat: FilmSatParams = FilmSatParams(),
    val dirCouplers: DirCouplersParams = DirCouplersParams(),
    val tetraMix: TetraMixParams = TetraMixParams(),
    val filmicSplit: FilmicSplitParams = FilmicSplitParams(),
    val bleachBypass: BleachBypassParams = BleachBypassParams(),
    val saturateTool: SaturateToolParams = SaturateToolParams(),
    val threeStrip: ThreeStripParams = ThreeStripParams(),
    val foliage: FoliageParams = FoliageParams(),
    val printSim: PrintSimParams = PrintSimParams(),
    val effects: OpticalEffectsParams = OpticalEffectsParams(),
    val crop: CropTransformParams = CropTransformParams(),
    val mask: MaskParams = MaskParams(),
    val maskLayers: List<MaskLayer> = emptyList(),
    val lutId: String? = null,
    val lutName: String? = null,
    val lutIntensity: Float = 1f,
    val lutStackEnabled: Boolean = false,
    val lut2Id: String? = null,
    val lut2Name: String? = null,
    val lut2Intensity: Float = 0.65f,
    val nodeWorkflow: ColorNodeGraph = ColorNodeGraph()
) {
    fun hasActiveWheels(): Boolean =
        !liftWheel.isIdentity() || !gammaWheel.isIdentity() || !gainWheel.isIdentity() || !offsetWheel.isIdentity()

    fun activeEditingGrade(): ColorGradeParams {
        if (!nodeWorkflow.enabled) return this
        val active = nodeWorkflow.activeEditableNode() ?: return this
        return active.params.copy(crop = crop, nodeWorkflow = ColorNodeGraph())
    }

    fun withEditedNodeParams(nextEdited: ColorGradeParams): ColorGradeParams {
        if (!nodeWorkflow.enabled) return nextEdited
        val active = nodeWorkflow.activeEditableNode() ?: return copy(crop = nextEdited.crop)
        val cleanNodeGrade = nextEdited.copy(crop = CropTransformParams(), nodeWorkflow = ColorNodeGraph())
        val updatedNodes = nodeWorkflow.nodes.map { n ->
            if (n.id == active.id) n.copy(params = cleanNodeGrade) else n
        }
        return copy(
            crop = nextEdited.crop,
            nodeWorkflow = nodeWorkflow.copy(nodes = updatedNodes)
        )
    }

    fun hasNodeWorkflowEdits(): Boolean {
        if (!nodeWorkflow.enabled) return false
        return nodeWorkflow.nodes.any {
            (it.type.isEditableGrade && !it.bypassed && !it.params.isIdentity()) ||
                it.type == ColorNodeType.PARALLEL ||
                it.type == ColorNodeType.LAYER ||
                it.type == ColorNodeType.COMPOUND ||
                it.type == ColorNodeType.SPLITTER
        }
    }

    fun effectiveMaskLayers(): List<MaskLayer> {
        if (maskLayers.isNotEmpty()) return maskLayers.filter { it.enabled && it.type != MaskShapeType.NONE }
        if (mask.type != MaskShapeType.NONE) {
            return listOf(
                MaskLayer(
                    id = "legacy_mask",
                    type = mask.type,
                    enabled = true,
                    invert = mask.invert,
                    feather = mask.feather,
                    centerX = mask.centerX,
                    centerY = mask.centerY,
                    radiusX = mask.radiusX,
                    radiusY = mask.radiusY,
                    angleDeg = mask.angleDeg
                )
            )
        }
        return emptyList()
    }

    fun isIdentity(): Boolean {
        return exposure == 0f &&
            brightness == 0f &&
            contrast == 0f &&
            highlights == 0f &&
            shadows == 0f &&
            whites == 0f &&
            blacks == 0f &&
            temperature == 0f &&
            tint == 0f &&
            saturation == 0f &&
            vibrance == 0f &&
            fade == 0f &&
            !hasActiveWheels() &&
            toneWheels.isIdentity() &&
            colorGradeTool.isIdentity() &&
            colorRanges.isIdentity() &&
            cst.isIdentity() &&
            channelMixer.isIdentity() &&
            colorSeparation.isIdentity() &&
            details.isIdentity() &&
            isIdentityCurve(masterCurve) &&
            isIdentityCurve(redCurve) &&
            isIdentityCurve(greenCurve) &&
            isIdentityCurve(blueCurve) &&
            isFlatHalfCurve(hueVsHueCurve) &&
            isFlatHalfCurve(hueVsSatCurve) &&
            isFlatHalfCurve(hueVsLumCurve) &&
            isFlatHalfCurve(lumVsSatCurve) &&
            hslBands.all { it.hueShift == 0f && it.satShift == 0f && it.lumShift == 0f } &&
            colorLuminance.all { it == 0f } &&
            filmLook.isIdentity() &&
            super8.isIdentity() &&
            filmDensity.isIdentity() &&
            filmSat.isIdentity() &&
            dirCouplers.isIdentity() &&
            tetraMix.isIdentity() &&
            filmicSplit.isIdentity() &&
            bleachBypass.isIdentity() &&
            saturateTool.isIdentity() &&
            threeStrip.isIdentity() &&
            foliage.isIdentity() &&
            printSim.isIdentity() &&
            effects.isIdentity() &&
            crop.isIdentity() &&
            effectiveMaskLayers().isEmpty() &&
            (lutId == null || lutIntensity == 0f) &&
            (!lutStackEnabled || lut2Id == null || lut2Intensity == 0f) &&
            !hasNodeWorkflowEdits()
    }

    fun hasBalanceEdits(): Boolean = temperature != 0f || tint != 0f || saturation != 0f || vibrance != 0f

    fun hasLightEdits(): Boolean =
        exposure != 0f || brightness != 0f || contrast != 0f ||
            highlights != 0f || shadows != 0f || whites != 0f || blacks != 0f || fade != 0f

    fun hasCurvesEdits(): Boolean =
        !isIdentityCurve(masterCurve) || !isIdentityCurve(redCurve) ||
            !isIdentityCurve(greenCurve) || !isIdentityCurve(blueCurve) ||
            !isFlatHalfCurve(hueVsHueCurve) || !isFlatHalfCurve(hueVsSatCurve) ||
            !isFlatHalfCurve(hueVsLumCurve) || !isFlatHalfCurve(lumVsSatCurve)

    fun hasActiveHsl(): Boolean = hslBands.any { it.hueShift != 0f || it.satShift != 0f || it.lumShift != 0f }

    fun wheelFor(role: ColorWheelRole): ColorWheelValue = when (role) {
        ColorWheelRole.LIFT -> liftWheel
        ColorWheelRole.GAMMA -> gammaWheel
        ColorWheelRole.GAIN -> gainWheel
        ColorWheelRole.OFFSET -> offsetWheel
    }

    fun withWheel(role: ColorWheelRole, value: ColorWheelValue): ColorGradeParams = when (role) {
        ColorWheelRole.LIFT -> copy(liftWheel = value)
        ColorWheelRole.GAMMA -> copy(gammaWheel = value)
        ColorWheelRole.GAIN -> copy(gainWheel = value)
        ColorWheelRole.OFFSET -> copy(offsetWheel = value)
    }

    fun toBasicFloatArray(): FloatArray = floatArrayOf(
        exposure,
        brightness,
        contrast,
        highlights,
        shadows,
        whites,
        blacks,
        temperature,
        tint,
        saturation,
        vibrance,
        fade,
        lutIntensity
    )

    fun toWheelsFloatArray(): FloatArray = floatArrayOf(
        liftWheel.r, liftWheel.g, liftWheel.b, liftWheel.luma,
        gammaWheel.r, gammaWheel.g, gammaWheel.b, gammaWheel.luma,
        gainWheel.r, gainWheel.g, gainWheel.b, gainWheel.luma,
        offsetWheel.r, offsetWheel.g, offsetWheel.b, offsetWheel.luma
    )

    fun toHslFloatArray(): FloatArray {
        val arr = FloatArray(24)
        for (i in 0 until 8) {
            val b = hslBands.getOrNull(i) ?: HslBandAdjustment()
            arr[i * 3 + 0] = b.hueShift
            arr[i * 3 + 1] = b.satShift
            arr[i * 3 + 2] = b.lumShift
        }
        return arr
    }

    /** 130-float ABI consumed by C++ NDK and Kotlin engine */
    fun toExtraFloatArray(): FloatArray {
        val out = FloatArray(130)
        out[0] = cst.inputSpace.id.toFloat()
        out[1] = cst.outputSpace.id.toFloat()
        out[2] = cst.toneMap.id.toFloat()
        out[3] = lumMix

        out[4] = toneWheels.shadow.r; out[5] = toneWheels.shadow.g; out[6] = toneWheels.shadow.b; out[7] = toneWheels.shadow.luma
        out[8] = toneWheels.midtone.r; out[9] = toneWheels.midtone.g; out[10] = toneWheels.midtone.b; out[11] = toneWheels.midtone.luma
        out[12] = toneWheels.highlight.r; out[13] = toneWheels.highlight.g; out[14] = toneWheels.highlight.b; out[15] = toneWheels.highlight.luma
        out[16] = toneWheels.lowRange
        out[17] = toneWheels.highRange

        val cgActive = !colorGradeTool.bypassed
        out[18] = colorGradeTool.shadows.r; out[19] = colorGradeTool.shadows.g; out[20] = colorGradeTool.shadows.b; out[21] = colorGradeTool.shadows.luma
        out[22] = colorGradeTool.midtones.r; out[23] = colorGradeTool.midtones.g; out[24] = colorGradeTool.midtones.b; out[25] = colorGradeTool.midtones.luma
        out[26] = colorGradeTool.highlights.r; out[27] = colorGradeTool.highlights.g; out[28] = colorGradeTool.highlights.b; out[29] = colorGradeTool.highlights.luma
        out[30] = colorGradeTool.global.r; out[31] = colorGradeTool.global.g; out[32] = colorGradeTool.global.b; out[33] = colorGradeTool.global.luma
        out[34] = if (cgActive && colorGradeTool.shadowsEnabled) 1f else 0f
        out[35] = if (cgActive && colorGradeTool.midtonesEnabled) 1f else 0f
        out[36] = if (cgActive && colorGradeTool.highlightsEnabled) 1f else 0f
        out[37] = if (cgActive && colorGradeTool.globalEnabled) 1f else 0f
        out[38] = colorGradeTool.blending

        out[39] = colorRanges.shadowContrast
        out[40] = colorRanges.midContrast
        out[41] = colorRanges.highContrast
        out[42] = colorRanges.shadowSat
        out[43] = colorRanges.highSat
        out[44] = colorRanges.pivotShift

        out[45] = channelMixer.redR; out[46] = channelMixer.redG; out[47] = channelMixer.redB; out[48] = channelMixer.redConst
        out[49] = channelMixer.greenR; out[50] = channelMixer.greenG; out[51] = channelMixer.greenB; out[52] = channelMixer.greenConst
        out[53] = channelMixer.blueR; out[54] = channelMixer.blueG; out[55] = channelMixer.blueB; out[56] = channelMixer.blueConst
        out[57] = if (channelMixer.monochrome) 1f else 0f
        out[58] = if (channelMixer.preserveLuminance) 1f else 0f

        out[59] = colorSeparation.cyanRed
        out[60] = colorSeparation.magentaGreen
        out[61] = colorSeparation.yellowBlue
        out[62] = colorSeparation.spread

        for (i in 0 until 8) out[63 + i] = colorLuminance.getOrElse(i) { 0f }

        out[71] = filmLook.blend
        out[72] = filmLook.stockIndex.toFloat()
        out[73] = filmLook.printStockIndex.toFloat()
        out[74] = filmLook.sceneLightIndex.toFloat()
        out[75] = filmLook.lensFilterIndex.toFloat()
        out[76] = filmLook.rollOff
        out[77] = filmLook.toe
        out[78] = filmLook.warmth
        out[79] = filmLook.printContrast

        out[80] = super8.amount
        out[81] = super8.emulsionIndex.toFloat()

        out[82] = filmDensity.density
        out[83] = filmDensity.deepBluesReds
        out[84] = filmDensity.rollOff
        out[85] = filmDensity.toe

        out[86] = filmSat.intensity
        out[87] = filmSat.blend
        out[88] = filmSat.softness
        out[89] = filmSat.midpoint

        out[90] = dirCouplers.strength
        out[91] = dirCouplers.colorContrast
        out[92] = dirCouplers.warmCool

        for (i in 0 until 6) {
            out[93 + i] = tetraMix.hues.getOrElse(i) { 0f }
            out[99 + i] = tetraMix.sats.getOrElse(i) { 0f }
        }

        out[105] = filmicSplit.shadowHue
        out[106] = filmicSplit.shadowSat
        out[107] = filmicSplit.highlightHue
        out[108] = filmicSplit.highlightSat
        out[109] = filmicSplit.balance

        out[110] = bleachBypass.amount
        out[111] = bleachBypass.contrastBoost
        out[112] = bleachBypass.desat
        out[113] = bleachBypass.highlightProtect

        out[114] = saturateTool.amount
        out[115] = saturateTool.skinProtect
        out[116] = saturateTool.shadowSat

        out[117] = threeStrip.strength
        out[118] = threeStrip.redCyan
        out[119] = threeStrip.greenMagenta
        out[120] = threeStrip.warmth

        out[121] = foliage.shift
        out[122] = foliage.richness
        out[123] = foliage.warmth
        out[124] = foliage.lum

        out[125] = printSim.density
        out[126] = printSim.blackPoint
        out[127] = printSim.rollOff
        out[128] = printSim.contrast

        out[129] = if (lutStackEnabled) lut2Intensity else 0f
        return out
    }

    /**
     * 256x2 RGBA8 byte buffer:
     * Row 0 (bytes 0..1023): R, G, B, Master curves (identity = i)
     * Row 1 (bytes 1024..2047): HueVsHue, HueVsSat, HueVsLum, LumVsSat (neutral = 128)
     */
    fun buildCurveRgbaBytes(): ByteArray {
        val rTable = if (curvesBypassed) identityByteTable else evaluateMonotoneCurve256(redCurve)
        val gTable = if (curvesBypassed) identityByteTable else evaluateMonotoneCurve256(greenCurve)
        val bTable = if (curvesBypassed) identityByteTable else evaluateMonotoneCurve256(blueCurve)
        val mTable = if (curvesBypassed) identityByteTable else evaluateMonotoneCurve256(masterCurve)

        val hh = if (curvesBypassed) neutralHalfTable else evaluateSecondaryCurve256(hueVsHueCurve)
        val hs = if (curvesBypassed) neutralHalfTable else evaluateSecondaryCurve256(hueVsSatCurve)
        val hl = if (curvesBypassed) neutralHalfTable else evaluateSecondaryCurve256(hueVsLumCurve)
        val ls = if (curvesBypassed) neutralHalfTable else evaluateSecondaryCurve256(lumVsSatCurve)

        val bytes = ByteArray(256 * 8)
        for (i in 0 until 256) {
            bytes[i * 4 + 0] = rTable[i]
            bytes[i * 4 + 1] = gTable[i]
            bytes[i * 4 + 2] = bTable[i]
            bytes[i * 4 + 3] = mTable[i]

            val off = 256 * 4 + i * 4
            bytes[off + 0] = hh[i]
            bytes[off + 1] = hs[i]
            bytes[off + 2] = hl[i]
            bytes[off + 3] = ls[i]
        }
        return bytes
    }

    fun curveFor(channel: CurveChannel): List<CurvePoint> = when (channel) {
        CurveChannel.MASTER -> masterCurve
        CurveChannel.RED -> redCurve
        CurveChannel.GREEN -> greenCurve
        CurveChannel.BLUE -> blueCurve
    }

    fun withCurve(channel: CurveChannel, points: List<CurvePoint>): ColorGradeParams = when (channel) {
        CurveChannel.MASTER -> copy(masterCurve = points)
        CurveChannel.RED -> copy(redCurve = points)
        CurveChannel.GREEN -> copy(greenCurve = points)
        CurveChannel.BLUE -> copy(blueCurve = points)
    }

    fun secondaryCurveFor(mode: CurveMode): List<CurvePoint> = when (mode) {
        CurveMode.HUE_VS_HUE -> hueVsHueCurve
        CurveMode.HUE_VS_SAT -> hueVsSatCurve
        CurveMode.HUE_VS_LUM -> hueVsLumCurve
        CurveMode.LUM_VS_SAT -> lumVsSatCurve
        CurveMode.CUSTOM -> masterCurve
    }

    fun withSecondaryCurve(mode: CurveMode, points: List<CurvePoint>): ColorGradeParams = when (mode) {
        CurveMode.HUE_VS_HUE -> copy(hueVsHueCurve = points)
        CurveMode.HUE_VS_SAT -> copy(hueVsSatCurve = points)
        CurveMode.HUE_VS_LUM -> copy(hueVsLumCurve = points)
        CurveMode.LUM_VS_SAT -> copy(lumVsSatCurve = points)
        CurveMode.CUSTOM -> copy(masterCurve = points)
    }

    companion object {
        private val identityByteTable = ByteArray(256) { it.toByte() }
        private val neutralHalfTable = ByteArray(256) { 128.toByte() }

        fun defaultCurve(): List<CurvePoint> = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))

        fun defaultSecondaryCurve(): List<CurvePoint> = List(7) { idx ->
            CurvePoint(idx / 6f, 0.5f)
        }

        fun isIdentityCurve(points: List<CurvePoint>): Boolean {
            if (points.size < 2) return true
            return points.all { abs(it.x - it.y) < 1e-4f }
        }

        fun isFlatHalfCurve(points: List<CurvePoint>): Boolean {
            if (points.isEmpty()) return true
            return points.all { abs(it.y - 0.5f) < 1e-3f }
        }

        fun evaluateSecondaryCurve256(rawPoints: List<CurvePoint>): ByteArray {
            if (isFlatHalfCurve(rawPoints)) return neutralHalfTable.copyOf()
            return evaluateMonotoneCurve256(rawPoints)
        }

        fun evaluateMonotoneCurve256(rawPoints: List<CurvePoint>): ByteArray {
            val out = ByteArray(256)
            if (rawPoints.isEmpty()) {
                for (i in 0 until 256) out[i] = i.toByte()
                return out
            }
            val sorted = rawPoints
                .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
                .sortedBy { it.x }
                .fold(mutableListOf<CurvePoint>()) { acc, pt ->
                    if (acc.isEmpty() || abs(acc.last().x - pt.x) > 1e-4f) {
                        acc.add(pt)
                    } else {
                        acc[acc.lastIndex] = pt
                    }
                    acc
                }
            if (sorted.size < 2) {
                val y = (sorted.first().y * 255f).toInt().coerceIn(0, 255).toByte()
                for (i in 0 until 256) out[i] = y
                return out
            }

            if (isIdentityCurve(sorted)) {
                for (i in 0 until 256) out[i] = i.toByte()
                return out
            }

            val n = sorted.size
            val dx = FloatArray(n - 1)
            val dy = FloatArray(n - 1)
            val slopes = FloatArray(n - 1)
            for (i in 0 until n - 1) {
                dx[i] = (sorted[i + 1].x - sorted[i].x).coerceAtLeast(1e-5f)
                dy[i] = sorted[i + 1].y - sorted[i].y
                slopes[i] = dy[i] / dx[i]
            }

            val tangents = FloatArray(n)
            tangents[0] = slopes[0]
            tangents[n - 1] = slopes[n - 2]
            for (i in 1 until n - 1) {
                if (slopes[i - 1] * slopes[i] <= 0f) {
                    tangents[i] = 0f
                } else {
                    val w1 = 2f * dx[i] + dx[i - 1]
                    val w2 = dx[i] + 2f * dx[i - 1]
                    tangents[i] = (w1 + w2) / (w1 / slopes[i - 1] + w2 / slopes[i])
                }
            }

            for (i in 0 until n - 1) {
                if (abs(slopes[i]) < 1e-6f) {
                    tangents[i] = 0f
                    tangents[i + 1] = 0f
                } else {
                    val a = tangents[i] / slopes[i]
                    val b = tangents[i + 1] / slopes[i]
                    val sq = a * a + b * b
                    if (sq > 9f) {
                        val tau = 3f / kotlin.math.sqrt(sq)
                        tangents[i] = tau * a * slopes[i]
                        tangents[i + 1] = tau * b * slopes[i]
                    }
                }
            }

            for (i in 0 until 256) {
                val x = i / 255f
                val y = when {
                    x <= sorted.first().x -> sorted.first().y
                    x >= sorted.last().x -> sorted.last().y
                    else -> {
                        var seg = 0
                        while (seg < n - 2 && x > sorted[seg + 1].x) seg++
                        val h = dx[seg]
                        val t = (x - sorted[seg].x) / h
                        val t2 = t * t
                        val t3 = t2 * t
                        val h00 = 2f * t3 - 3f * t2 + 1f
                        val h10 = t3 - 2f * t2 + t
                        val h01 = -2f * t3 + 3f * t2
                        val h11 = t3 - t2
                        h00 * sorted[seg].y +
                            h10 * h * tangents[seg] +
                            h01 * sorted[seg + 1].y +
                            h11 * h * tangents[seg + 1]
                    }
                }
                out[i] = kotlin.math.round(y.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255).toByte()
            }
            return out
        }
    }
}
