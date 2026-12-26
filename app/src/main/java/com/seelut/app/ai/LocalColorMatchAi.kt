package com.seelut.app.ai

import android.graphics.Bitmap
import com.seelut.app.color.*
import com.seelut.app.project.SavedProject
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class AiColorMatchOptions(
    val strength: Float = 0.85f,
    val matchToneAndCurves: Boolean = true,
    val matchWheelsAndBalance: Boolean = true,
    val matchHslAndPalette: Boolean = true,
    val matchOpticsAndTexture: Boolean = true,
    val generateNodeWorkflow: Boolean = true,
    val inheritReferenceNodesAndLuts: Boolean = true
)

data class AiColorMatchResult(
    val matchedGrade: ColorGradeParams,
    val summaryTitle: String,
    val summaryLines: List<String>,
    val targetSignature: FloatArray,
    val referenceSignature: FloatArray
)

/**
 * 100% On-Device Reference Color Transfer & Node Graph Synthesis AI.
 * Extracts 68-dim tone/CDF/3-zone-LGG/8-band-HSL/optics fingerprints via Rust multi-core engine
 * and synthesizes complete DaVinci Resolve multi-node grading pipelines cleanly.
 */
object LocalColorMatchAi {

    fun matchFromBitmaps(
        targetBitmap: Bitmap,
        referenceBitmap: Bitmap,
        referenceLabel: String,
        luts: List<Lut3D> = BuiltInLuts.all,
        referenceProject: SavedProject? = null,
        options: AiColorMatchOptions = AiColorMatchOptions()
    ): AiColorMatchResult {
        val tgtSig = extractSignature(targetBitmap)
        val refSig = extractSignature(referenceBitmap)
        return matchFromSignatures(
            tgtSig = tgtSig,
            refSig = refSig,
            referenceLabel = referenceLabel,
            luts = luts,
            referenceProject = referenceProject,
            options = options
        )
    }

    fun matchFromSignatures(
        tgtSig: FloatArray,
        refSig: FloatArray,
        referenceLabel: String,
        luts: List<Lut3D> = BuiltInLuts.all,
        referenceProject: SavedProject? = null,
        options: AiColorMatchOptions = AiColorMatchOptions()
    ): AiColorMatchResult {
        val k = options.strength.coerceIn(0f, 1.25f)
        val summary = mutableListOf<String>()

        // 1. Tone CDF + Exposure / Contrast / Blacks Fade Fit
        var exp = 0f
        var contrast = 0f
        var highlights = 0f
        var shadows = 0f
        var whites = 0f
        var blacks = 0f
        var fade = 0f
        var masterCurve = ColorGradeParams.defaultCurve()

        if (options.matchToneAndCurves) {
            val tgtMed = tgtSig[6].coerceIn(0.06f, 0.94f)
            val refMed = refSig[6].coerceIn(0.06f, 0.94f)
            exp = ((ln(refMed / tgtMed) / ln(2f)) * 0.65f * k).coerceIn(-1.6f, 1.6f)

            val stdDelta = (refSig[14] - tgtSig[14]) * 2.15f * k
            contrast = stdDelta.coerceIn(-0.65f, 0.65f)

            fade = max(0f, (refSig[0] - tgtSig[0]) * 3.5f * k).coerceIn(0f, 0.68f)
            blacks = ((refSig[2] - tgtSig[2]) * 1.1f * k).coerceIn(-0.45f, 0.45f)
            shadows = ((refSig[4] - tgtSig[4]) * 1.15f * k).coerceIn(-0.55f, 0.55f)
            highlights = ((refSig[9] - tgtSig[9]) * 1.15f * k).coerceIn(-0.55f, 0.55f)
            whites = ((refSig[12] - tgtSig[12]) * 0.95f * k).coerceIn(-0.40f, 0.40f)

            // Smooth 5-anchor monotonic curve matching ref percentile shape relative to target
            val wC = (0.48f * k).coerceIn(0f, 0.72f)
            val y0 = (fade * 0.14f).coerceIn(0f, 0.14f)
            val y25 = (0.25f + (refSig[4] - tgtSig[4]) * wC).coerceIn(y0 + 0.04f, 0.42f)
            val y50 = (0.50f + (refSig[6] - tgtSig[6]) * wC * 0.6f).coerceIn(y25 + 0.08f, 0.72f)
            val y75 = (0.75f + (refSig[8] - tgtSig[8]) * wC).coerceIn(y50 + 0.08f, 0.93f)
            val y1 = (1.0f - max(0f, tgtSig[12] - refSig[12]) * 0.25f * k).coerceIn(y75 + 0.04f, 1.0f)
            masterCurve = listOf(
                CurvePoint(0f, y0),
                CurvePoint(0.25f, y25),
                CurvePoint(0.50f, y50),
                CurvePoint(0.75f, y75),
                CurvePoint(1f, y1)
            )
            summary += String.format(
                Locale.US,
                "Tone Fit: EV %+.2f · Contrast %+.0f%% · Fade %.0f%%",
                exp, contrast * 100f, fade * 100f
            )
        }

        // 2. White Balance + 3-Zone (Shadow/Mid/High) Lift/Gamma/Gain Wheels + Filmic Split
        var temp = 0f
        var tint = 0f
        var liftWheel = ColorWheelValue()
        var gammaWheel = ColorWheelValue()
        var gainWheel = ColorWheelValue()
        var filmicSplit = FilmicSplitParams()

        if (options.matchWheelsAndBalance) {
            val tgtWarm = tgtSig[20] - tgtSig[22]
            val refWarm = refSig[20] - refSig[22]
            temp = ((refWarm - tgtWarm) * 1.65f * k).coerceIn(-0.80f, 0.80f)

            val tgtMag = (tgtSig[20] + tgtSig[22]) * 0.5f - tgtSig[21]
            val refMag = (refSig[20] + refSig[22]) * 0.5f - refSig[21]
            tint = ((refMag - tgtMag) * 1.80f * k).coerceIn(-0.75f, 0.75f)

            liftWheel = zoneCastWheel(tgtSig, refSig, offset = 16, gainScale = 1.25f * k, maxMag = 0.48f)
            gammaWheel = zoneCastWheel(tgtSig, refSig, offset = 20, gainScale = 0.95f * k, maxMag = 0.36f)
            gainWheel = zoneCastWheel(tgtSig, refSig, offset = 24, gainScale = 1.15f * k, maxMag = 0.46f)

            val shHue = dominantRgbHueDeg(refSig[16], refSig[17], refSig[18])
            val shChroma = hypot(refSig[16] - refSig[17], refSig[17] - refSig[18])
            val hiHue = dominantRgbHueDeg(refSig[24], refSig[25], refSig[26])
            val hiChroma = hypot(refSig[24] - refSig[25], refSig[25] - refSig[26])
            filmicSplit = FilmicSplitParams(
                shadowHue = shHue,
                shadowSat = (shChroma * 1.4f * k).coerceIn(0f, 0.45f),
                highlightHue = hiHue,
                highlightSat = (hiChroma * 1.4f * k).coerceIn(0f, 0.45f),
                balance = 0f
            )
            summary += String.format(
                Locale.US,
                "3-Zone Wheels: Temp %+.0f%% · Tint %+.0f%% · Split %d°/%d°",
                temp * 100f, tint * 100f, shHue.toInt(), hiHue.toInt()
            )
        }

        // 3. 8-Band HSL Color Palette & Saturation Envelope (with skin-hue guard on Orange band)
        var satShift = 0f
        var vibShift = 0f
        val hslBands = MutableList(8) { HslBandAdjustment() }
        if (options.matchHslAndPalette) {
            satShift = ((refSig[63] - tgtSig[63]) * 2.1f * k).coerceIn(-0.65f, 0.65f)
            vibShift = ((refSig[64] - tgtSig[64]) * 1.6f * k).coerceIn(-0.55f, 0.70f)

            var topBandMsg = ""
            var bestWeight = 0f
            for (bi in 0 until 8) {
                val base = 28 + bi * 4
                val rw = refSig[base]
                val tw = tgtSig[base]
                val weight = max(rw, tw)
                if (weight > 0.008f) {
                    val skinDamp = if (bi == HslBandName.ORANGE.ordinal) 0.45f else 1.0f
                    val hDiff = ((refSig[base + 1] - tgtSig[base + 1]) * 5.2f * skinDamp * k).coerceIn(-0.75f, 0.75f)
                    val sDiff = ((refSig[base + 2] - tgtSig[base + 2]) * 1.85f * k).coerceIn(-0.70f, 0.70f)
                    val lDiff = ((refSig[base + 3] - tgtSig[base + 3]) * 1.45f * k).coerceIn(-0.55f, 0.55f)
                    hslBands[bi] = HslBandAdjustment(hueShift = hDiff, satShift = sDiff, lumShift = lDiff)
                    if (weight > bestWeight) {
                        bestWeight = weight
                        topBandMsg = "${HslBandName.entries[bi].label} (H${if (hDiff >= 0) "+" else ""}${(hDiff * 30).toInt()}°)"
                    }
                }
            }
            summary += String.format(
                Locale.US,
                "Palette: Sat %+.0f%% · Vib %+.0f%%%s",
                satShift * 100f, vibShift * 100f,
                if (topBandMsg.isNotEmpty()) " · $topBandMsg" else ""
            )
        }

        // 4. Optical Texture, Diffusion & Vignette Signature
        var effects = OpticalEffectsParams()
        var details = DetailsParams()
        if (options.matchOpticsAndTexture) {
            val vig = max(0f, (tgtSig[67] - refSig[67]) * 1.4f * k).coerceIn(0f, 0.65f)
            val grain = max(0f, (refSig[66] - tgtSig[66]) * 4.5f * k).coerceIn(0f, 0.42f)
            val sharpDelta = (refSig[65] - tgtSig[65]) * 2.4f
            val sharpen = max(0f, sharpDelta * k).coerceIn(0f, 0.45f)
            val diff = max(0f, -sharpDelta * k).coerceIn(0f, 0.38f)
            effects = OpticalEffectsParams(
                vignetteAmount = vig,
                vignetteMidpoint = 0.52f,
                vignetteFeather = 0.58f,
                grainAmount = grain,
                diffusionAmount = diff,
                bloomIntensity = if (refSig[11] > 0.85f && diff > 0.08f) diff * 0.65f else 0f
            )
            details = DetailsParams(sharpen = sharpen)
            if (vig > 0.05f || grain > 0.05f || diff > 0.05f) {
                summary += String.format(
                    Locale.US,
                    "Optics: Vignette %.0f%% · Grain %.0f%% · Soft/Sharp %.0f%%",
                    vig * 100f, grain * 100f, max(diff, sharpen) * 100f
                )
            }
        }

        // 5. Inherit LUT / Film Look from Reference Project OR pick subtle closest Built-In LUT
        val refGrade = referenceProject?.grade
        val inheritedLutId = if (options.inheritReferenceNodesAndLuts && refGrade != null) {
            refGrade.lutId
        } else {
            recommendSubtleLutId(refSig, luts)
        }
        val inheritedLut = luts.firstOrNull { it.id == inheritedLutId }
        val inheritedLutIntensity = when {
            refGrade != null && options.inheritReferenceNodesAndLuts && inheritedLut != null ->
                (refGrade.lutIntensity * k).coerceIn(0f, 1f)
            inheritedLut != null -> (0.28f * k).coerceIn(0f, 0.45f)
            else -> 0f
        }
        val inheritedFilmLook = if (refGrade != null && options.inheritReferenceNodesAndLuts && !refGrade.filmLook.isIdentity()) {
            refGrade.filmLook.copy(blend = (refGrade.filmLook.blend * k).coerceIn(0f, 1f))
        } else {
            FilmLookParams(blend = 0f)
        }

        if (inheritedLut != null) {
            summary += "LUT Look: ${inheritedLut.title} (${(inheritedLutIntensity * 100).toInt()}%)"
        }

        // 6. Synthesize full DaVinci Resolve Multi-Node Workflow (preserving Ref Project nodes if present!)
        val nodeGraph = if (options.generateNodeWorkflow) {
            buildSynthesizedNodeGraph(
                referenceLabel = referenceLabel,
                refGrade = if (options.inheritReferenceNodesAndLuts) refGrade else null,
                exp = exp, contrast = contrast, highlights = highlights, shadows = shadows,
                whites = whites, blacks = blacks, fade = fade, masterCurve = masterCurve,
                temp = temp, tint = tint, lift = liftWheel, gamma = gammaWheel, gain = gainWheel,
                hslBands = hslBands, saturation = satShift, vibrance = vibShift,
                filmicSplit = filmicSplit, filmLook = inheritedFilmLook,
                lut = inheritedLut, lutIntensity = inheritedLutIntensity,
                effects = effects, details = details
            )
        } else {
            ColorNodeGraph()
        }

        val combinedFlatGrade = ColorGradeParams(
            exposure = exp,
            contrast = contrast,
            highlights = highlights,
            shadows = shadows,
            whites = whites,
            blacks = blacks,
            fade = fade,
            masterCurve = masterCurve,
            temperature = temp,
            tint = tint,
            liftWheel = liftWheel,
            gammaWheel = gammaWheel,
            gainWheel = gainWheel,
            saturation = satShift,
            vibrance = vibShift,
            hslBands = hslBands,
            filmicSplit = filmicSplit,
            filmLook = inheritedFilmLook,
            details = details,
            effects = effects,
            lutId = inheritedLut?.id,
            lutName = inheritedLut?.title,
            lutIntensity = inheritedLutIntensity,
            nodeWorkflow = nodeGraph
        )

        val title = if (options.generateNodeWorkflow) {
            "AI Match · ${nodeGraph.nodes.size - 2} Nodes from $referenceLabel"
        } else {
            "AI Color Match from $referenceLabel"
        }

        return AiColorMatchResult(
            matchedGrade = combinedFlatGrade,
            summaryTitle = title,
            summaryLines = summary,
            targetSignature = tgtSig,
            referenceSignature = refSig
        )
    }

    private fun buildSynthesizedNodeGraph(
        referenceLabel: String,
        refGrade: ColorGradeParams?,
        exp: Float, contrast: Float, highlights: Float, shadows: Float,
        whites: Float, blacks: Float, fade: Float, masterCurve: List<CurvePoint>,
        temp: Float, tint: Float, lift: ColorWheelValue, gamma: ColorWheelValue, gain: ColorWheelValue,
        hslBands: List<HslBandAdjustment>, saturation: Float, vibrance: Float,
        filmicSplit: FilmicSplitParams, filmLook: FilmLookParams,
        lut: Lut3D?, lutIntensity: Float,
        effects: OpticalEffectsParams, details: DetailsParams
    ): ColorNodeGraph {
        val src = ColorWorkflowNode(NodeGraphEngine.NODE_SRC_ID, 0, ColorNodeType.SOURCE, "Source")
        val out = ColorWorkflowNode(NodeGraphEngine.NODE_OUT_ID, 99, ColorNodeType.OUTPUT, "Output")

        val n1 = ColorWorkflowNode(
            id = "n1",
            indexNumber = 1,
            type = ColorNodeType.SERIAL,
            label = "AI Exposure & Curve",
            params = ColorGradeParams(
                exposure = exp,
                contrast = contrast,
                highlights = highlights,
                shadows = shadows,
                whites = whites,
                blacks = blacks,
                fade = fade,
                masterCurve = masterCurve
            )
        )

        val n2 = ColorWorkflowNode(
            id = "n2",
            indexNumber = 2,
            type = ColorNodeType.SERIAL,
            label = "AI WB & 3-Zone LGG",
            params = ColorGradeParams(
                temperature = temp,
                tint = tint,
                liftWheel = lift,
                gammaWheel = gamma,
                gainWheel = gain
            )
        )

        val n3 = ColorWorkflowNode(
            id = "n3",
            indexNumber = 3,
            type = ColorNodeType.SERIAL,
            label = "AI 8-Band HSL",
            params = ColorGradeParams(
                hslBands = hslBands,
                saturation = saturation,
                vibrance = vibrance
            )
        )

        val n4 = ColorWorkflowNode(
            id = "n4",
            indexNumber = 4,
            type = ColorNodeType.LUT,
            label = lut?.title ?: "AI Split Tone",
            params = ColorGradeParams(
                filmicSplit = filmicSplit,
                filmLook = filmLook,
                lutId = lut?.id,
                lutName = lut?.title,
                lutIntensity = lutIntensity
            )
        )

        val n5 = ColorWorkflowNode(
            id = "n5",
            indexNumber = 5,
            type = ColorNodeType.PARALLEL,
            label = "Parallel Palette Mix"
        )

        // If reference project already had a complex DaVinci Node Workflow, encapsulate it cleanly
        // into an editable Compound Node right after Parallel Look!
        val refCompound = if (refGrade != null && refGrade.nodeWorkflow.enabled && refGrade.nodeWorkflow.nodes.size > 2) {
            ColorWorkflowNode(
                id = "n6_ref",
                indexNumber = 6,
                type = ColorNodeType.COMPOUND,
                label = "Ref Tree ($referenceLabel)",
                subNodes = refGrade.nodeWorkflow.nodes,
                subLinks = refGrade.nodeWorkflow.links
            )
        } else null

        val fxIdx = if (refCompound != null) 7 else 6
        val nFx = ColorWorkflowNode(
            id = "n_fx",
            indexNumber = fxIdx,
            type = ColorNodeType.FILM_FX,
            label = "AI Optics & Grain",
            params = ColorGradeParams(
                details = details,
                effects = effects
            )
        )

        val nodes = buildList {
            add(src); add(n1); add(n2); add(n3); add(n4); add(n5)
            if (refCompound != null) add(refCompound)
            add(nFx); add(out)
        }

        val links = buildList {
            add(ColorNodeLink("ai_l1", NodeGraphEngine.NODE_SRC_ID, n1.id))
            add(ColorNodeLink("ai_l2", n1.id, n2.id))
            add(ColorNodeLink("ai_l3a", n2.id, n3.id))
            add(ColorNodeLink("ai_l3b", n2.id, n4.id))
            add(ColorNodeLink("ai_l4a", n3.id, n5.id, NodePinType.RGB, 0))
            add(ColorNodeLink("ai_l4b", n4.id, n5.id, NodePinType.RGB, 1))
            if (refCompound != null) {
                add(ColorNodeLink("ai_l5r", n5.id, refCompound.id))
                add(ColorNodeLink("ai_l6r", refCompound.id, nFx.id))
            } else {
                add(ColorNodeLink("ai_l5f", n5.id, nFx.id))
            }
            add(ColorNodeLink("ai_l7", nFx.id, NodeGraphEngine.NODE_OUT_ID))
        }

        return NodeGraphEngine.autoLayout(
            ColorNodeGraph(
                enabled = true,
                selectedNodeId = n2.id,
                nodes = nodes,
                links = links
            )
        )
    }

    private fun extractSignature(bmp: Bitmap): FloatArray {
        val w = 160
        val h = 160
        val scaled = if (bmp.width == w && bmp.height == h && bmp.config == Bitmap.Config.ARGB_8888) {
            bmp
        } else {
            val soft = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
            Bitmap.createScaledBitmap(soft, w, h, true).also {
                if (soft !== bmp) soft.recycle()
            }
        }
        val rgba = ByteArray(w * h * 4)
        val buf = ByteBuffer.wrap(rgba)
        scaled.copyPixelsToBuffer(buf)
        if (scaled !== bmp) scaled.recycle()
        return NativeColorBridge.analyzeColorSignature(rgba, w, h)
    }

    private fun zoneCastWheel(
        tgtSig: FloatArray,
        refSig: FloatArray,
        offset: Int,
        gainScale: Float,
        maxMag: Float
    ): ColorWheelValue {
        // Compute pure chromatic cast delta relative to each zone's own mean luma
        val tMean = (tgtSig[offset] + tgtSig[offset + 1] + tgtSig[offset + 2]) / 3f
        val rMean = (refSig[offset] + refSig[offset + 1] + refSig[offset + 2]) / 3f
        val dr = (((refSig[offset] - rMean) - (tgtSig[offset] - tMean)) * gainScale).coerceIn(-maxMag, maxMag)
        val dg = (((refSig[offset + 1] - rMean) - (tgtSig[offset + 1] - tMean)) * gainScale).coerceIn(-maxMag, maxMag)
        val db = (((refSig[offset + 2] - rMean) - (tgtSig[offset + 2] - tMean)) * gainScale).coerceIn(-maxMag, maxMag)
        return ColorWheelValue(r = dr, g = dg, b = db, luma = 0f)
    }

    private fun dominantRgbHueDeg(r: Float, g: Float, b: Float): Float {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val d = maxC - minC
        if (d < 1e-4f) return 35f
        val h = when (maxC) {
            r -> ((g - b) / d + if (g < b) 6f else 0f)
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        } * 60f
        return ((h % 360f) + 360f) % 360f
    }

    private fun recommendSubtleLutId(refSig: FloatArray, luts: List<Lut3D>): String? {
        if (luts.isEmpty()) return null
        val shWarmCool = refSig[16] - refSig[18] // positive = warm, negative = teal/cool shadows
        val hiWarmCool = refSig[24] - refSig[26]
        val desiredId = when {
            refSig[63] < 0.08f -> "mono_silver"
            shWarmCool < -0.025f && hiWarmCool > 0.02f -> "tealer"
            shWarmCool > 0.025f -> "amber_tide"
            refSig[0] > 0.045f -> "pastel_film"
            else -> "deep_cine"
        }
        return luts.firstOrNull { it.id == desiredId }?.id ?: luts.first().id
    }
}
