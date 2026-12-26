package com.seelut.app.color

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bridge to libseelut_color.so (C++ NDK) with matching pure-Kotlin parity engine
 * supporting JVM unit tests, full PeekLUT non-spatial grading, and multi-layer masking.
 */
object NativeColorBridge {

    val isNativeLoaded: Boolean = try {
        System.loadLibrary("seelut_color")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeGradeBitmap(
        srcBitmap: Bitmap,
        dstBitmap: Bitmap,
        basicArray: FloatArray,
        wheelsArray: FloatArray,
        hslArray: FloatArray,
        extraArray: FloatArray,
        curveRgbaBytes: ByteArray,
        lutRgbArray: FloatArray?,
        lutSize: Int,
        lut2RgbArray: FloatArray?,
        lut2Size: Int
    ): Int

    private external fun nativeBakeLut3D(
        basicArray: FloatArray,
        wheelsArray: FloatArray,
        hslArray: FloatArray,
        extraArray: FloatArray,
        curveRgbaBytes: ByteArray,
        baseLutRgbArray: FloatArray?,
        baseLutSize: Int,
        lut2RgbArray: FloatArray?,
        lut2Size: Int,
        outLutSize: Int
    ): FloatArray?

    private external fun nativeRasterizeDrawMask(
        strokeFlat: FloatArray,
        feather: Float,
        width: Int,
        height: Int
    ): ByteArray?

    private external fun nativeComputeScopes(
        rgbaBytes: ByteArray,
        width: Int,
        height: Int
    ): FloatArray?

    private external fun nativeAnalyzeColorSignature(
        rgbaBytes: ByteArray,
        width: Int,
        height: Int
    ): FloatArray?

    fun gradeBitmap(
        src: Bitmap,
        dst: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        lut2: Lut3D? = null,
        includeMaskOverlay: Boolean = false,
        lutsMap: Map<String, Lut3D> = emptyMap()
    ): Boolean {
        val basic = params.toBasicFloatArray()
        val wheels = params.toWheelsFloatArray()
        val hsl = params.toHslFloatArray()
        val extra = params.toExtraFloatArray()
        val curves = params.buildCurveRgbaBytes()
        val activeLut2 = if (params.lutStackEnabled) lut2 else null

        val hasMasks = params.effectiveMaskLayers().isNotEmpty()
        if (isNativeLoaded && params.nodeWorkflow.isEffectivelyEmpty() &&
            !hasMasks && params.crop.isIdentity() && params.effects.isIdentity() && params.details.isIdentity()
        ) {
            val rc = nativeGradeBitmap(
                src,
                dst,
                basic,
                wheels,
                hsl,
                extra,
                curves,
                lut?.rgb,
                lut?.size ?: 0,
                activeLut2?.rgb,
                activeLut2?.size ?: 0
            )
            if (rc == 0) return true
        }

        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        gradeArgbPixelsKotlin(pixels, w, h, params, lut, activeLut2, includeMaskOverlay, lutsMap)
        dst.setPixels(pixels, 0, w, 0, 0, w, h)
        return true
    }

    fun bakeToLut3D(
        params: ColorGradeParams,
        baseLut: Lut3D?,
        outSize: Int,
        title: String,
        lut2: Lut3D? = null,
        lutsMap: Map<String, Lut3D> = emptyMap()
    ): Lut3D {
        require(outSize in setOf(17, 33, 64, 65)) { "Supported LUT sizes are 17, 33, 64, or 65" }
        val activeLut2 = if (params.lutStackEnabled) lut2 else null
        if (!params.nodeWorkflow.isEffectivelyEmpty()) {
            val rgb = bakeNodeGraphToLut3DKotlin(params, baseLut, outSize, activeLut2, lutsMap)
            return Lut3D(
                id = "baked_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${System.currentTimeMillis()}",
                title = title,
                category = "My LUTs",
                size = outSize,
                rgb = rgb
            )
        }
        val basic = params.toBasicFloatArray()
        val wheels = params.toWheelsFloatArray()
        val hsl = params.toHslFloatArray()
        val extra = params.toExtraFloatArray()
        val curves = params.buildCurveRgbaBytes()

        val nativeBaked = if (isNativeLoaded) {
            nativeBakeLut3D(
                basic,
                wheels,
                hsl,
                extra,
                curves,
                baseLut?.rgb,
                baseLut?.size ?: 0,
                activeLut2?.rgb,
                activeLut2?.size ?: 0,
                outSize
            )
        } else {
            null
        }
        val rgb = nativeBaked ?: bakeToLut3DKotlin(params, baseLut, outSize, activeLut2)
        return Lut3D(
            id = "baked_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${System.currentTimeMillis()}",
            title = title,
            category = "My LUTs",
            size = outSize,
            rgb = rgb
        )
    }

    private fun bakeNodeGraphToLut3DKotlin(
        params: ColorGradeParams,
        baseLut: Lut3D?,
        outSize: Int,
        lut2: Lut3D?,
        lutsMap: Map<String, Lut3D>
    ): FloatArray {
        val plan = NodeGraphCpuEvaluator.compile(params.nodeWorkflow)
        val result = FloatArray(outSize * outSize * outSize * 3)
        val denom = (outSize - 1).toFloat()
        val outRgba = FloatArray(4)
        for (ib in 0 until outSize) {
            val b = ib / denom
            for (ig in 0 until outSize) {
                val g = ig / denom
                for (ir in 0 until outSize) {
                    val r = ir / denom
                    NodeGraphCpuEvaluator.evaluatePixel(
                        plan = plan,
                        u = 0.5f,
                        v = 0.5f,
                        aspect = 1f,
                        srcR = r,
                        srcG = g,
                        srcB = b,
                        lutsMap = lutsMap,
                        fallbackLut1 = baseLut,
                        fallbackLut2 = lut2,
                        outRgba = outRgba
                    )
                    val idx = ((ib * outSize + ig) * outSize + ir) * 3
                    result[idx + 0] = outRgba[0]
                    result[idx + 1] = outRgba[1]
                    result[idx + 2] = outRgba[2]
                }
            }
        }
        return result
    }

    fun gradeArgbPixelsKotlin(
        pixels: IntArray,
        width: Int,
        height: Int,
        params: ColorGradeParams,
        lut: Lut3D?,
        lut2: Lut3D? = null,
        includeMaskOverlay: Boolean = false,
        lutsMap: Map<String, Lut3D> = emptyMap()
    ) {
        if (!params.nodeWorkflow.isEffectivelyEmpty()) {
            val plan = NodeGraphCpuEvaluator.compile(params.nodeWorkflow)
            val drawMaps = HashMap<String, FloatArray>()
            plan.ordered.forEach { n ->
                val dLayer = n.params.effectiveMaskLayers().firstOrNull { it.type == MaskShapeType.DRAW }
                if (dLayer != null) {
                    drawMaps[n.id] = rasterizeDrawMaskAlpha(dLayer, 256, 256)
                }
            }
            val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
            val outRgba = FloatArray(4)
            for (y in 0 until height) {
                val v = (y + 0.5f) / height.toFloat()
                for (x in 0 until width) {
                    val u = (x + 0.5f) / width.toFloat()
                    val i = y * width + x
                    val argb = pixels[i]
                    val a = (argb ushr 24) and 0xFF
                    val r = ((argb ushr 16) and 0xFF) / 255f
                    val g = ((argb ushr 8) and 0xFF) / 255f
                    val b = (argb and 0xFF) / 255f
                    NodeGraphCpuEvaluator.evaluatePixel(
                        plan = plan,
                        u = u,
                        v = v,
                        aspect = aspect,
                        srcR = r,
                        srcG = g,
                        srcB = b,
                        lutsMap = lutsMap,
                        fallbackLut1 = lut,
                        fallbackLut2 = lut2,
                        outRgba = outRgba,
                        spatialDrawMaps = drawMaps,
                        drawSize = 256
                    )
                    val ir = (outRgba[0] * 255f).roundToInt().coerceIn(0, 255)
                    val ig = (outRgba[1] * 255f).roundToInt().coerceIn(0, 255)
                    val ib = (outRgba[2] * 255f).roundToInt().coerceIn(0, 255)
                    pixels[i] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
                }
            }
            return
        }
        val curves = params.buildCurveRgbaBytes()
        val out = FloatArray(3)
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        val layers = params.effectiveMaskLayers()
        val activeDrawLayer = layers.firstOrNull { it.type == MaskShapeType.DRAW }
        val drawSize = 256
        val drawMaskMap = if (activeDrawLayer != null) {
            rasterizeDrawMaskAlpha(activeDrawLayer, drawSize, drawSize)
        } else {
            null
        }

        for (y in 0 until height) {
            val v = (y + 0.5f) / height.toFloat()
            for (x in 0 until width) {
                val u = (x + 0.5f) / width.toFloat()
                val i = y * width + x
                val argb = pixels[i]
                val a = (argb ushr 24) and 0xFF
                val r = ((argb ushr 16) and 0xFF) / 255f
                val g = ((argb ushr 8) and 0xFF) / 255f
                val b = (argb and 0xFF) / 255f

                gradePixelKotlin(r, g, b, params, curves, lut, out, lut2)
                var fr = out[0]
                var fg = out[1]
                var fb = out[2]

                if (layers.isNotEmpty()) {
                    var anyWeight = 0f
                    for (layer in layers) {
                        val w = computeMaskLayerWeight(u, v, aspect, r, g, b, layer, drawMaskMap, drawSize, drawSize)
                        anyWeight = max(anyWeight, w)
                        if (w > 1e-4f && !layer.localGrade.isIdentity()) {
                            val local = applyLocalMaskGrade(fr, fg, fb, layer.localGrade)
                            fr = fr + (local[0] - fr) * w
                            fg = fg + (local[1] - fg) * w
                            fb = fb + (local[2] - fb) * w
                        }
                    }
                    // If mask layers have no local grade override, they gate the main grade just like traditional adjustment masks
                    val hasLocalGrades = layers.any { !it.localGrade.isIdentity() }
                    if (!hasLocalGrades) {
                        fr = r * (1f - anyWeight) + fr * anyWeight
                        fg = g * (1f - anyWeight) + fg * anyWeight
                        fb = b * (1f - anyWeight) + fb * anyWeight
                    }
                    if (includeMaskOverlay && params.mask.showOverlay) {
                        val tintW = anyWeight * 0.36f
                        fr = fr * (1f - tintW) + 0.92f * tintW
                        fg = fg * (1f - tintW) + 0.22f * tintW
                        fb = fb * (1f - tintW) + 0.24f * tintW
                    }
                }

                // Spatial Vignette & Gate Weave / Film Grain in CPU fallback
                val fx = params.effects
                if (fx.vignetteAmount != 0f) {
                    val dx = u - 0.5f
                    val dy = v - 0.5f
                    val dist = hypot(dx, dy) * 1.414f
                    val edge = smoothstep(fx.vignetteMidpoint, fx.vignetteMidpoint + max(0.08f, fx.vignetteFeather * 0.7f), dist)
                    val vFactor = (1f - fx.vignetteAmount * edge * 0.85f).coerceIn(0f, 1.5f)
                    fr = (fr * vFactor).coerceIn(0f, 1f)
                    fg = (fg * vFactor).coerceIn(0f, 1f)
                    fb = (fb * vFactor).coerceIn(0f, 1f)
                }

                val ir = (fr * 255f).roundToInt().coerceIn(0, 255)
                val ig = (fg * 255f).roundToInt().coerceIn(0, 255)
                val ib = (fb * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
    }

    fun applyLocalMaskGrade(r: Float, g: Float, b: Float, local: MaskLocalGrade): FloatArray {
        var nr = r
        var ng = g
        var nb = b
        if (local.exposure != 0f) {
            val scale = 2.0.pow(local.exposure.toDouble()).toFloat()
            nr = (nr * scale).coerceIn(0f, 1f)
            ng = (ng * scale).coerceIn(0f, 1f)
            nb = (nb * scale).coerceIn(0f, 1f)
        }
        if (local.temperature != 0f || local.tint != 0f) {
            val tw = local.temperature * 0.20f
            val tm = local.tint * 0.14f
            nr = (nr * max(0.2f, 1f + tw + tm * 0.4f)).coerceIn(0f, 1f)
            ng = (ng * max(0.2f, 1f - tm)).coerceIn(0f, 1f)
            nb = (nb * max(0.2f, 1f - tw + tm * 0.4f)).coerceIn(0f, 1f)
        }
        if (local.contrast != 0f) {
            val c = 1f + local.contrast * 0.75f
            nr = ((nr - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
            ng = ((ng - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
            nb = ((nb - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
        }
        if (local.highlights != 0f || local.shadows != 0f) {
            val y = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
            val sW = 1f - smoothstep(0f, 0.55f, y)
            val hW = smoothstep(0.45f, 1f, y)
            val d = local.shadows * 0.32f * sW + local.highlights * 0.32f * hW
            nr = (nr + d).coerceIn(0f, 1f)
            ng = (ng + d).coerceIn(0f, 1f)
            nb = (nb + d).coerceIn(0f, 1f)
        }
        if (local.wheelR != 0f || local.wheelG != 0f || local.wheelB != 0f) {
            nr = (nr + local.wheelR * 0.28f).coerceIn(0f, 1f)
            ng = (ng + local.wheelG * 0.28f).coerceIn(0f, 1f)
            nb = (nb + local.wheelB * 0.28f).coerceIn(0f, 1f)
        }
        if (local.saturation != 0f) {
            val y = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
            val sf = max(0f, 1f + local.saturation)
            nr = (y + (nr - y) * sf).coerceIn(0f, 1f)
            ng = (y + (ng - y) * sf).coerceIn(0f, 1f)
            nb = (y + (nb - y) * sf).coerceIn(0f, 1f)
        }
        return floatArrayOf(nr, ng, nb)
    }

    fun rasterizeDrawMaskRgba(layer: MaskLayer?, w: Int, h: Int): ByteArray {
        val count = w * h
        if (layer == null || layer.drawStrokes.isEmpty()) return ByteArray(count * 4)
        val strokes = layer.drawStrokes
        if (isNativeLoaded) {
            val flat = FloatArray(strokes.size * 5)
            for (i in strokes.indices) {
                val s = strokes[i]
                val b = i * 5
                flat[b] = s.x
                flat[b + 1] = s.y
                flat[b + 2] = s.radius
                flat[b + 3] = if (s.erase) 1f else 0f
                flat[b + 4] = if (s.newStroke) 1f else 0f
            }
            nativeRasterizeDrawMask(flat, layer.feather, w, h)?.let {
                if (it.size == count * 4) return it
            }
        }
        val alpha = rasterizeDrawMaskAlpha(layer, w, h)
        val rgba = ByteArray(count * 4)
        for (i in 0 until count) {
            val v = (alpha[i] * 255f).roundToInt().coerceIn(0, 255).toByte()
            rgba[i * 4 + 0] = v
            rgba[i * 4 + 1] = v
            rgba[i * 4 + 2] = v
            rgba[i * 4 + 3] = 255.toByte()
        }
        return rgba
    }

    fun computeScopesNative(rgba: ByteArray, w: Int, h: Int): FloatArray? {
        if (!isNativeLoaded || w <= 0 || h <= 0 || rgba.size < w * h * 4) return null
        return runCatching { nativeComputeScopes(rgba, w, h) }.getOrNull()
    }

    fun analyzeColorSignature(rgba: ByteArray, w: Int, h: Int): FloatArray {
        if (isNativeLoaded && w >= 2 && h >= 2 && rgba.size >= w * h * 4) {
            runCatching { nativeAnalyzeColorSignature(rgba, w, h) }.getOrNull()?.let {
                if (it.size == 68) return it
            }
        }
        return analyzeColorSignatureKotlin(rgba, w, h)
    }

    fun analyzeColorSignatureKotlin(rgba: ByteArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(68)
        if (w < 2 || h < 2 || rgba.size < w * h * 4) return out
        val lumaHist = IntArray(256)
        val satHist = IntArray(128)
        var lumaSum = 0.0; var lumaSqSum = 0.0; var logSum = 0.0
        val shSum = DoubleArray(3); var shCnt = 0L
        val midSum = DoubleArray(3); var midCnt = 0L
        val hiSum = DoubleArray(3); var hiCnt = 0L
        val gSum = DoubleArray(3); var satSum = 0.0
        val bwSum = DoubleArray(8); val bhSum = DoubleArray(8)
        val bsSum = DoubleArray(8); val blSum = DoubleArray(8)
        var centerLuma = 0.0; var centerCnt = 0L
        var cornerLuma = 0.0; var cornerCnt = 0L
        var gradSum = 0.0; var lapSum = 0.0
        val n = (w * h).toDouble()

        for (y in 0 until h) {
            val ny = y.toFloat() / h
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val p = (y * w + x) * 4
                val r = (rgba[p].toInt() and 0xFF) / 255f
                val g = (rgba[p + 1].toInt() and 0xFF) / 255f
                val b = (rgba[p + 2].toInt() and 0xFF) / 255f
                val yv = 0.2126f * r + 0.7152f * g + 0.0722f * b
                lumaHist[(yv * 255f).roundToInt().coerceIn(0, 255)]++
                val yd = yv.toDouble()
                lumaSum += yd; lumaSqSum += yd * yd; logSum += ln(max(yd, 0.005))
                gSum[0] += r; gSum[1] += g; gSum[2] += b
                when {
                    yv < 0.30f -> { shSum[0] += r; shSum[1] += g; shSum[2] += b; shCnt++ }
                    yv <= 0.70f -> { midSum[0] += r; midSum[1] += g; midSum[2] += b; midCnt++ }
                    else -> { hiSum[0] += r; hiSum[1] += g; hiSum[2] += b; hiCnt++ }
                }
                val hsl = rgbToHsl(r, g, b)
                satSum += hsl[1]
                satHist[(hsl[1] * 127f).roundToInt().coerceIn(0, 127)]++
                if (hsl[1] > 0.08f) {
                    for (bi in 0 until 8) {
                        val bw = BAND_WIDTHS[bi]
                        var diff = hsl[0] - BAND_CENTERS[bi]
                        if (diff > 0.5f) diff -= 1f else if (diff < -0.5f) diff += 1f
                        val d = abs(diff)
                        if (d < bw) {
                            val wb = (1f - smootherstep(0f, bw, d)) * hsl[1].coerceIn(0.1f, 1f)
                            bwSum[bi] += wb; bhSum[bi] += diff * wb
                            bsSum[bi] += hsl[1] * wb; blSum[bi] += hsl[2] * wb
                        }
                    }
                }
                val dc = hypot(nx - 0.5f, ny - 0.5f) * 1.4142f
                if (dc < 0.35f) { centerLuma += yd; centerCnt++ }
                else if (dc > 0.78f) { cornerLuma += yd; cornerCnt++ }

                if (x in 1 until w - 1 && y in 1 until h - 1) {
                    fun lu(px: Int, py: Int): Float {
                        val k = (py * w + px) * 4
                        return (0.2126f * (rgba[k].toInt() and 0xFF) + 0.7152f * (rgba[k + 1].toInt() and 0xFF) + 0.0722f * (rgba[k + 2].toInt() and 0xFF)) / 255f
                    }
                    val yr = lu(x + 1, y); val yl = lu(x - 1, y); val yb = lu(x, y + 1); val yt = lu(x, y - 1)
                    gradSum += (abs(yr - yl) + abs(yb - yt)) * 0.5
                    lapSum += abs(yv - 0.25f * (yr + yb + yl + yt))
                }
            }
        }
        fun pct(t: Double): Float {
            val goal = max(n * t, 1.0)
            var acc = 0.0
            for (i in 0 until 256) {
                acc += lumaHist[i]
                if (acc >= goal) return i / 255f
            }
            return 1f
        }
        val targets = doubleArrayOf(0.02, 0.05, 0.10, 0.20, 0.25, 0.35, 0.50, 0.65, 0.75, 0.80, 0.90, 0.95, 0.98)
        targets.forEachIndexed { idx, t -> out[idx] = pct(t) }
        val meanY = lumaSum / n
        out[13] = meanY.toFloat()
        out[14] = sqrt(max(0.0, lumaSqSum / n - meanY * meanY)).toFloat()
        out[15] = (logSum / n).toFloat()
        if (shCnt > 0) { val d = shCnt.toDouble(); out[16] = (shSum[0]/d).toFloat(); out[17] = (shSum[1]/d).toFloat(); out[18] = (shSum[2]/d).toFloat(); out[19] = (d/n).toFloat() }
        if (midCnt > 0) { val d = midCnt.toDouble(); out[20] = (midSum[0]/d).toFloat(); out[21] = (midSum[1]/d).toFloat(); out[22] = (midSum[2]/d).toFloat(); out[23] = (d/n).toFloat() }
        if (hiCnt > 0) { val d = hiCnt.toDouble(); out[24] = (hiSum[0]/d).toFloat(); out[25] = (hiSum[1]/d).toFloat(); out[26] = (hiSum[2]/d).toFloat(); out[27] = (d/n).toFloat() }
        for (bi in 0 until 8) {
            val b = 28 + bi * 4
            val ws = bwSum[bi]
            out[b] = (ws / n).toFloat()
            if (ws > 1e-4) {
                out[b + 1] = (bhSum[bi] / ws).toFloat()
                out[b + 2] = (bsSum[bi] / ws).toFloat()
                out[b + 3] = (blSum[bi] / ws).toFloat()
            }
        }
        out[60] = (gSum[0]/n).toFloat(); out[61] = (gSum[1]/n).toFloat(); out[62] = (gSum[2]/n).toFloat()
        out[63] = (satSum/n).toFloat()
        var sacc = 0.0; var p90Sat = out[63]
        for (i in 0 until 128) { sacc += satHist[i]; if (sacc >= n * 0.90) { p90Sat = i / 127f; break } }
        out[64] = p90Sat
        out[65] = (gradSum / n).toFloat().coerceIn(0f, 1f)
        out[66] = (lapSum / n).toFloat().coerceIn(0f, 1f)
        val cAvg = if (centerCnt > 0) centerLuma / centerCnt else meanY
        val kAvg = if (cornerCnt > 0) cornerLuma / cornerCnt else meanY
        out[67] = (kAvg / max(cAvg, 0.03)).toFloat().coerceIn(0.1f, 1.5f)
        return out
    }

    fun rasterizeDrawMaskAlpha(layer: MaskLayer, w: Int, h: Int): FloatArray {
        val alpha = FloatArray(w * h)
        val strokes = layer.drawStrokes
        if (strokes.isEmpty() || w <= 0 || h <= 0) return alpha
        val soft = layer.feather.coerceIn(0.12f, 0.95f)
        for (idx in strokes.indices) {
            val s1 = strokes[idx]
            val rad = max(s1.radius, 0.015f)
            val (x0, y0) = if (idx > 0 && !s1.newStroke && strokes[idx - 1].erase == s1.erase) {
                strokes[idx - 1].x to strokes[idx - 1].y
            } else {
                s1.x to s1.y
            }
            val minX = ((min(x0, s1.x) - rad) * w).toInt().coerceIn(0, w - 1)
            val maxX = ((max(x0, s1.x) + rad) * w).toInt().coerceIn(0, w - 1)
            val minY = ((min(y0, s1.y) - rad) * h).toInt().coerceIn(0, h - 1)
            val maxY = ((max(y0, s1.y) + rad) * h).toInt().coerceIn(0, h - 1)
            val segDx = s1.x - x0
            val segDy = s1.y - y0
            val segLenSq = segDx * segDx + segDy * segDy
            for (py in minY..maxY) {
                val vy = (py + 0.5f) / h
                for (px in minX..maxX) {
                    val vx = (px + 0.5f) / w
                    val t = if (segLenSq > 1e-8f) {
                        (((vx - x0) * segDx + (vy - y0) * segDy) / segLenSq).coerceIn(0f, 1f)
                    } else 0f
                    val cx = x0 + segDx * t
                    val cy = y0 + segDy * t
                    val dist = hypot(vx - cx, vy - cy) / rad
                    if (dist <= 1f) {
                        val falloff = 1f - smootherstep(max(0f, 1f - soft), 1f, dist)
                        val cell = py * w + px
                        alpha[cell] = if (s1.erase) {
                            (alpha[cell] * (1f - falloff)).coerceIn(0f, 1f)
                        } else {
                            max(alpha[cell], falloff)
                        }
                    }
                }
            }
        }
        return alpha
    }

    fun computeMaskLayerWeight(
        u: Float,
        v: Float,
        aspect: Float,
        r: Float,
        g: Float,
        b: Float,
        layer: MaskLayer,
        drawMap: FloatArray?,
        drawW: Int,
        drawH: Int
    ): Float {
        if (!layer.enabled || layer.type == MaskShapeType.NONE) return 0f
        val raw = when (layer.type) {
            MaskShapeType.DRAW -> {
                if (drawMap == null) 0f else {
                    val ix = (u * drawW).toInt().coerceIn(0, drawW - 1)
                    val iy = (v * drawH).toInt().coerceIn(0, drawH - 1)
                    drawMap[iy * drawW + ix]
                }
            }
            MaskShapeType.QUALIFIER -> {
                val hsl = rgbToHsl(r, g, b)
                val q = layer.qualifier
                val hDist = min(abs(hsl[0] - q.hueCenter), 1f - abs(hsl[0] - q.hueCenter))
                val soft = max(0.045f, q.softness * 0.35f)
                val hw = 1f - smootherstep(q.hueWidth * 0.5f, q.hueWidth * 0.5f + soft, hDist)
                val sw = smootherstep(q.satMin - soft, q.satMin, hsl[1]) * (1f - smootherstep(q.satMax, q.satMax + soft, hsl[1]))
                val lw = smootherstep(q.lumMin - soft, q.lumMin, hsl[2]) * (1f - smootherstep(q.lumMax, q.lumMax + soft, hsl[2]))
                (hw * sw * lw).coerceIn(0f, 1f)
            }
            else -> computeMaskWeight(
                u, v, aspect,
                MaskParams(
                    type = layer.type,
                    centerX = layer.centerX,
                    centerY = layer.centerY,
                    radiusX = layer.radiusX,
                    radiusY = layer.radiusY,
                    angleDeg = layer.angleDeg,
                    feather = layer.feather,
                    invert = false
                )
            )
        }
        val m = if (layer.invert) 1f - raw else raw
        return (m * layer.opacity).coerceIn(0f, 1f)
    }

    fun computeMaskWeight(u: Float, v: Float, aspect: Float, mask: MaskParams): Float {
        if (mask.type == MaskShapeType.NONE) return 1f
        val dx = (u - mask.centerX) * aspect
        val dy = v - mask.centerY
        val rad = Math.toRadians(mask.angleDeg.toDouble())
        val ca = cos(rad).toFloat()
        val sa = sin(rad).toFloat()
        val rx = dx * ca + dy * sa
        val ry = -dx * sa + dy * ca
        val f = max(mask.feather, 0.04f)
        val raw = when (mask.type) {
            MaskShapeType.NONE, MaskShapeType.DRAW, MaskShapeType.QUALIFIER -> 1f
            MaskShapeType.CIRCLE -> {
                val rX = max(mask.radiusX * aspect, 0.01f)
                val rY = max(mask.radiusY, 0.01f)
                val dist = hypot(rx / rX, ry / rY)
                1f - smootherstep(max(0f, 1f - f), 1f + f, dist)
            }
            MaskShapeType.LINEAR -> smootherstep(-f, f, ry)
            MaskShapeType.RECT -> {
                val hW = max(mask.radiusX * aspect, 0.01f)
                val hH = max(mask.radiusY, 0.01f)
                val qx = abs(rx) - hW
                val qy = abs(ry) - hH
                val sdf = hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f)
                1f - smootherstep(-f * 0.65f, f * 0.65f, sdf)
            }
        }
        return if (mask.invert) 1f - raw else raw
    }

    fun bakeToLut3DKotlin(
        params: ColorGradeParams,
        baseLut: Lut3D?,
        outSize: Int,
        lut2: Lut3D? = null
    ): FloatArray {
        val curves = params.buildCurveRgbaBytes()
        val result = FloatArray(outSize * outSize * outSize * 3)
        val out = FloatArray(3)
        val denom = (outSize - 1).toFloat()
        for (ib in 0 until outSize) {
            val b = ib / denom
            for (ig in 0 until outSize) {
                val g = ig / denom
                for (ir in 0 until outSize) {
                    val r = ir / denom
                    gradePixelKotlin(r, g, b, params, curves, baseLut, out, lut2)
                    val idx = ((ib * outSize + ig) * outSize + ir) * 3
                    result[idx + 0] = out[0]
                    result[idx + 1] = out[1]
                    result[idx + 2] = out[2]
                }
            }
        }
        return result
    }

    fun gradePixelKotlin(
        inR: Float,
        inG: Float,
        inB: Float,
        params: ColorGradeParams,
        curvesRgba: ByteArray,
        lut: Lut3D?,
        outRgb: FloatArray,
        lut2: Lut3D? = null
    ) {
        val cstUsed = !params.cst.isIdentity()
        val linModified = params.exposure != 0f || params.temperature != 0f || params.tint != 0f || cstUsed

        var sr: Float
        var sg: Float
        var sb: Float
        if (linModified) {
            var lr = inR.coerceIn(0f, 1f)
            var lg = inG.coerceIn(0f, 1f)
            var lb = inB.coerceIn(0f, 1f)
            when (params.cst.inputSpace) {
                ColorSpaceOption.GENERIC_LOG -> {
                    lr = logToLinCineon(lr, 0.10f, 5.2f)
                    lg = logToLinCineon(lg, 0.10f, 5.2f)
                    lb = logToLinCineon(lb, 0.10f, 5.2f)
                }
                ColorSpaceOption.CINE_LOG -> {
                    val ar = logToLinCineon(lr, 0.08f, 5.2f)
                    val ag = logToLinCineon(lg, 0.08f, 5.2f)
                    val ab = logToLinCineon(lb, 0.08f, 5.2f)
                    lr = (1.18f * ar - 0.12f * ag - 0.06f * ab).coerceIn(0f, 16f)
                    lg = (-0.04f * ar + 1.10f * ag - 0.06f * ab).coerceIn(0f, 16f)
                    lb = (-0.02f * ar - 0.10f * ag + 1.12f * ab).coerceIn(0f, 16f)
                }
                ColorSpaceOption.SOFT_LOG -> {
                    lr = lr.pow(2.15f) * 1.18f
                    lg = lg.pow(2.15f) * 1.18f
                    lb = lb.pow(2.15f) * 1.18f
                }
                ColorSpaceOption.HLG -> {
                    lr = invHlg(lr); lg = invHlg(lg); lb = invHlg(lb)
                }
                ColorSpaceOption.PQ -> {
                    lr = invPq(lr); lg = invPq(lg); lb = invPq(lb)
                }
                ColorSpaceOption.ACESCCT -> {
                    lr = invACEScct(lr); lg = invACEScct(lg); lb = invACEScct(lb)
                }
                ColorSpaceOption.LINEAR -> Unit
                ColorSpaceOption.SRGB_709 -> {
                    lr = srgbToLinear(lr); lg = srgbToLinear(lg); lb = srgbToLinear(lb)
                }
            }

            if (params.exposure != 0f) {
                val gain = 2.0.pow(params.exposure.toDouble()).toFloat()
                lr *= gain; lg *= gain; lb *= gain
            }
            if (params.temperature != 0f || params.tint != 0f) {
                val tWarm = params.temperature * 0.22f
                val tMagenta = params.tint * 0.16f
                lr *= max(0.2f, 1f + tWarm + tMagenta * 0.45f)
                lg *= max(0.2f, 1f - tMagenta)
                lb *= max(0.2f, 1f - tWarm + tMagenta * 0.45f)
            }

            when (params.cst.toneMap) {
                ToneMapOption.NONE -> if (lr > 1f || lg > 1f || lb > 1f) {
                    lr = softCap(lr); lg = softCap(lg); lb = softCap(lb)
                }
                ToneMapOption.REINHARD -> {
                    lr /= (1f + lr); lg /= (1f + lg); lb /= (1f + lb)
                }
                ToneMapOption.ACES_FILMIC -> {
                    lr = acesFilmic(lr); lg = acesFilmic(lg); lb = acesFilmic(lb)
                }
                ToneMapOption.LUMA_ROLLOFF -> {
                    val l = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
                    if (l > 0.72f) {
                        val newL = 0.72f + (0.28f * (l - 0.72f)) / (0.28f + (l - 0.72f) * 0.9f)
                        val s = newL / max(l, 1e-5f)
                        lr = (lr * s).coerceIn(0f, 1f); lg = (lg * s).coerceIn(0f, 1f); lb = (lb * s).coerceIn(0f, 1f)
                    }
                }
            }

            when (params.cst.outputSpace) {
                OutputColorSpaceOption.DISPLAY_P3 -> {
                    val pr = (0.8225f * lr + 0.1774f * lg + 0.0001f * lb).coerceIn(0f, 1f)
                    val pg = (0.0332f * lr + 0.9669f * lg - 0.0001f * lb).coerceIn(0f, 1f)
                    val pb = (0.0171f * lr + 0.0724f * lg + 0.9105f * lb).coerceIn(0f, 1f)
                    sr = linearToSrgb(pr); sg = linearToSrgb(pg); sb = linearToSrgb(pb)
                }
                OutputColorSpaceOption.REC2020 -> {
                    val rr = (0.6274f * lr + 0.3293f * lg + 0.0433f * lb).coerceIn(0f, 1f)
                    val gg = (0.0691f * lr + 0.9195f * lg + 0.0114f * lb).coerceIn(0f, 1f)
                    val bb = (0.0164f * lr + 0.0880f * lg + 0.8956f * lb).coerceIn(0f, 1f)
                    sr = linearToSrgb(rr); sg = linearToSrgb(gg); sb = linearToSrgb(bb)
                }
                OutputColorSpaceOption.ACESCCT -> {
                    sr = fwdACEScct(lr); sg = fwdACEScct(lg); sb = fwdACEScct(lb)
                }
                OutputColorSpaceOption.PRINT_24 -> {
                    sr = lr.coerceIn(0f, 1f).pow(1f / 2.4f)
                    sg = lg.coerceIn(0f, 1f).pow(1f / 2.4f)
                    sb = lb.coerceIn(0f, 1f).pow(1f / 2.4f)
                }
                OutputColorSpaceOption.LINEAR -> {
                    sr = lr.coerceIn(0f, 1f); sg = lg.coerceIn(0f, 1f); sb = lb.coerceIn(0f, 1f)
                }
                OutputColorSpaceOption.SRGB_709 -> {
                    sr = linearToSrgb(lr); sg = linearToSrgb(lg); sb = linearToSrgb(lb)
                }
            }
        } else {
            sr = inR.coerceIn(0f, 1f)
            sg = inG.coerceIn(0f, 1f)
            sb = inB.coerceIn(0f, 1f)
        }

        if (params.brightness != 0f) {
            val bShift = params.brightness * 0.25f
            sr = (sr + bShift).coerceIn(0f, 1f)
            sg = (sg + bShift).coerceIn(0f, 1f)
            sb = (sb + bShift).coerceIn(0f, 1f)
        }
        if (params.contrast != 0f) {
            val c = 1f + params.contrast * 0.85f
            sr = ((sr - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
            sg = ((sg - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
            sb = ((sb - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
        }
        if (params.highlights != 0f || params.shadows != 0f || params.whites != 0f || params.blacks != 0f) {
            val luma = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val shadowMask = 1f - smoothstep(0f, 0.55f, luma)
            val highMask = smoothstep(0.45f, 1f, luma)
            val blackMask = 1f - smoothstep(0f, 0.25f, luma)
            val whiteMask = smoothstep(0.75f, 1f, luma)
            val delta =
                params.shadows * 0.35f * shadowMask +
                    params.highlights * 0.35f * highMask +
                    params.blacks * 0.25f * blackMask +
                    params.whites * 0.25f * whiteMask
            sr = (sr + delta).coerceIn(0f, 1f)
            sg = (sg + delta).coerceIn(0f, 1f)
            sb = (sb + delta).coerceIn(0f, 1f)
        }
        if (params.fade > 0f) {
            val lift = params.fade * 0.16f
            sr = lift + sr * (1f - lift)
            sg = lift + sg * (1f - lift)
            sb = lift + sb * (1f - lift)
        }

        if (params.hasActiveWheels()) {
            val mixW = 1f - params.lumMix.coerceIn(0f, 1f)
            fun lumMixDelta(w: ColorWheelValue): Triple<Float, Float, Float> {
                val avg = (w.r + w.g + w.b) / 3f
                return Triple(
                    (w.r - avg * mixW) + w.luma,
                    (w.g - avg * mixW) + w.luma,
                    (w.b - avg * mixW) + w.luma
                )
            }
            if (!params.gainWheel.isIdentity()) {
                val (dr, dg, db) = lumMixDelta(params.gainWheel)
                sr = (sr * max(0.05f, 1f + dr * 0.65f)).coerceIn(0f, 1f)
                sg = (sg * max(0.05f, 1f + dg * 0.65f)).coerceIn(0f, 1f)
                sb = (sb * max(0.05f, 1f + db * 0.65f)).coerceIn(0f, 1f)
            }
            if (!params.liftWheel.isIdentity()) {
                val (dr, dg, db) = lumMixDelta(params.liftWheel)
                sr = (sr + dr * 0.28f * (1f - sr)).coerceIn(0f, 1f)
                sg = (sg + dg * 0.28f * (1f - sg)).coerceIn(0f, 1f)
                sb = (sb + db * 0.28f * (1f - sb)).coerceIn(0f, 1f)
            }
            if (!params.gammaWheel.isIdentity()) {
                val (dr, dg, db) = lumMixDelta(params.gammaWheel)
                sr = sr.pow(1f / (1f + dr * 0.85f).coerceIn(0.2f, 4f)).coerceIn(0f, 1f)
                sg = sg.pow(1f / (1f + dg * 0.85f).coerceIn(0.2f, 4f)).coerceIn(0f, 1f)
                sb = sb.pow(1f / (1f + db * 0.85f).coerceIn(0.2f, 4f)).coerceIn(0f, 1f)
            }
            if (!params.offsetWheel.isIdentity()) {
                val (dr, dg, db) = lumMixDelta(params.offsetWheel)
                sr = (sr + dr * 0.25f).coerceIn(0f, 1f)
                sg = (sg + dg * 0.25f).coerceIn(0f, 1f)
                sb = (sb + db * 0.25f).coerceIn(0f, 1f)
            }
        }

        // Tone Wheels
        val tw = params.toneWheels
        if (!tw.isIdentity()) {
            val y = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val lowE = tw.lowRange.coerceIn(0.05f, 0.70f)
            val highE = tw.highRange.coerceIn(lowE + 0.05f, 0.95f)
            val wSh = 1f - smoothstep(0f, lowE + 0.15f, y)
            val wHi = smoothstep(highE - 0.15f, 1f, y)
            val wMid = (1f - wSh - wHi).coerceIn(0f, 1f)
            sr = (sr + ((tw.shadow.r + tw.shadow.luma) * wSh + (tw.midtone.r + tw.midtone.luma) * wMid + (tw.highlight.r + tw.highlight.luma) * wHi) * 0.25f).coerceIn(0f, 1f)
            sg = (sg + ((tw.shadow.g + tw.shadow.luma) * wSh + (tw.midtone.g + tw.midtone.luma) * wMid + (tw.highlight.g + tw.highlight.luma) * wHi) * 0.25f).coerceIn(0f, 1f)
            sb = (sb + ((tw.shadow.b + tw.shadow.luma) * wSh + (tw.midtone.b + tw.midtone.luma) * wMid + (tw.highlight.b + tw.highlight.luma) * wHi) * 0.25f).coerceIn(0f, 1f)
        }

        // Color Grade
        val cg = params.colorGradeTool
        if (!cg.bypassed && !cg.isIdentity()) {
            val y = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val overlap = 0.15f + cg.blending * 0.35f
            val wSh = if (cg.shadowsEnabled) 1f - smoothstep(0.15f, 0.50f + overlap * 0.5f, y) else 0f
            val wHi = if (cg.highlightsEnabled) smoothstep(0.50f - overlap * 0.5f, 0.85f, y) else 0f
            val wMid = if (cg.midtonesEnabled) smoothstep(0f, overlap, y) * (1f - smoothstep(1f - overlap, 1f, y)) else 0f
            val wGl = if (cg.globalEnabled) 1f else 0f
            sr = (sr + (cg.shadows.r * wSh + cg.midtones.r * wMid + cg.highlights.r * wHi + cg.global.r * wGl) * 0.24f).coerceIn(0f, 1f)
            sg = (sg + (cg.shadows.g * wSh + cg.midtones.g * wMid + cg.highlights.g * wHi + cg.global.g * wGl) * 0.24f).coerceIn(0f, 1f)
            sb = (sb + (cg.shadows.b * wSh + cg.midtones.b * wMid + cg.highlights.b * wHi + cg.global.b * wGl) * 0.24f).coerceIn(0f, 1f)
        }

        // Color Ranges
        val cr = params.colorRanges
        if (!cr.isIdentity()) {
            val y = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val piv = (0.5f + cr.pivotShift * 0.25f).coerceIn(0.2f, 0.8f)
            val wSh = 1f - smoothstep(0f, piv, y)
            val wHi = smoothstep(piv, 1f, y)
            val wMid = (1f - wSh - wHi).coerceIn(0f, 1f)
            val cMul = 1f + wSh * cr.shadowContrast * 0.6f + wMid * cr.midContrast * 0.6f + wHi * cr.highContrast * 0.6f
            sr = ((sr - y) + piv + (y - piv) * cMul).coerceIn(0f, 1f)
            sg = ((sg - y) + piv + (y - piv) * cMul).coerceIn(0f, 1f)
            sb = ((sb - y) + piv + (y - piv) * cMul).coerceIn(0f, 1f)
            val ny = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val sMul = max(0f, 1f + wSh * cr.shadowSat + wHi * cr.highSat)
            sr = (ny + (sr - ny) * sMul).coerceIn(0f, 1f)
            sg = (ny + (sg - ny) * sMul).coerceIn(0f, 1f)
            sb = (ny + (sb - ny) * sMul).coerceIn(0f, 1f)
        }

        // Channel Mixer
        val cm = params.channelMixer
        if (!cm.isIdentity()) {
            if (cm.monochrome) {
                var wR = cm.redR; var wG = cm.redG; var wB = cm.redB
                val sum = wR + wG + wB
                if (cm.preserveLuminance && abs(sum) > 1e-4f) {
                    wR /= sum; wG /= sum; wB /= sum
                }
                val m = (sr * wR + sg * wG + sb * wB + cm.redConst).coerceIn(0f, 1f)
                sr = m; sg = m; sb = m
            } else {
                var nr = cm.redR * sr + cm.redG * sg + cm.redB * sb + cm.redConst
                var ng = cm.greenR * sr + cm.greenG * sg + cm.greenB * sb + cm.greenConst
                var nb = cm.blueR * sr + cm.blueG * sg + cm.blueB * sb + cm.blueConst
                if (cm.preserveLuminance) {
                    val dY = (0.2126f * sr + 0.7152f * sg + 0.0722f * sb) - (0.2126f * nr + 0.7152f * ng + 0.0722f * nb)
                    nr += dY; ng += dY; nb += dY
                }
                sr = nr.coerceIn(0f, 1f); sg = ng.coerceIn(0f, 1f); sb = nb.coerceIn(0f, 1f)
            }
        }

        // Color Separation
        val sep = params.colorSeparation
        if (!sep.isIdentity()) {
            val crF = sep.cyanRed * 0.25f
            val mgF = sep.magentaGreen * 0.25f
            val ybF = sep.yellowBlue * 0.25f
            val nr = sr + crF * (sr - 0.5f * (sg + sb))
            val ng = sg + mgF * (sg - 0.5f * (sr + sb))
            val nb = sb + ybF * (sb - 0.5f * (sr + sg))
            sr = nr.coerceIn(0f, 1f); sg = ng.coerceIn(0f, 1f); sb = nb.coerceIn(0f, 1f)
        }

        if (params.saturation != 0f || params.vibrance != 0f) {
            val luma = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val maxC = max(sr, max(sg, sb))
            val minC = min(sr, min(sg, sb))
            val vibWeight = 1f - (maxC - minC).coerceIn(0f, 1f)
            val satFactor = max(0f, 1f + params.saturation + params.vibrance * vibWeight * 0.85f)
            sr = (luma + (sr - luma) * satFactor).coerceIn(0f, 1f)
            sg = (luma + (sg - luma) * satFactor).coerceIn(0f, 1f)
            sb = (luma + (sb - luma) * satFactor).coerceIn(0f, 1f)
        }

        val hasSecCurves = curvesRgba.size >= 2048 && (
            !ColorGradeParams.isFlatHalfCurve(params.hueVsHueCurve) ||
                !ColorGradeParams.isFlatHalfCurve(params.hueVsSatCurve) ||
                !ColorGradeParams.isFlatHalfCurve(params.hueVsLumCurve) ||
                !ColorGradeParams.isFlatHalfCurve(params.lumVsSatCurve)
            )

        if (params.hasActiveHsl() || params.colorLuminance.any { it != 0f } || !params.tetraMix.isIdentity() || !params.foliage.isIdentity() || hasSecCurves) {
            val hsl = rgbToHsl(sr, sg, sb)
            var h = hsl[0]
            var s = hsl[1]
            var l = hsl[2]
            if (s > 1e-4f) {
                var dH = 0f
                var dS = 0f
                var dL = 0f
                for (i in 0 until 8) {
                    var dist = abs(h - BAND_CENTERS[i])
                    dist = min(dist, 1f - dist)
                    val w = 1f - smoothstep(0f, BAND_WIDTHS[i], dist)
                    val band = params.hslBands[i]
                    dH += w * band.hueShift
                    dS += w * band.satShift
                    dL += w * (band.lumShift - params.colorLuminance[i] * 0.45f)
                }
                if (!params.tetraMix.isIdentity()) {
                    for (i in 0 until 6) {
                        var dist = abs(h - i / 6f)
                        dist = min(dist, 1f - dist)
                        val w = 1f - smoothstep(0f, 60f / 360f, dist)
                        dH += w * params.tetraMix.hues[i] * 0.6f
                        dS += w * params.tetraMix.sats[i] * 0.6f
                    }
                }
                if (!params.foliage.isIdentity()) {
                    var distF = abs(h - 118f / 360f)
                    distF = min(distF, 1f - distF)
                    val wF = 1f - smoothstep(0f, 58f / 360f, distF)
                    dH += wF * (params.foliage.shift * 0.8f - params.foliage.warmth * 0.55f)
                    dS += wF * params.foliage.richness
                    dL += wF * params.foliage.lum * 0.65f
                }
                if (hasSecCurves) {
                    dH += (sampleCurveRow1(curvesRgba, 0, h) - 0.5f) * 1.2f
                    dS += (sampleCurveRow1(curvesRgba, 1, h) - 0.5f) * 1.6f
                    dL += (sampleCurveRow1(curvesRgba, 2, h) - 0.5f) * 0.8f
                }
                val satMask = smoothstep(0.02f, 0.14f, s)
                h = ((h + dH * (30f / 360f) * satMask) % 1f + 1f) % 1f
                s = (s * max(0f, 1f + dS * satMask)).coerceIn(0f, 1f)
                l = (l + dL * 0.28f * satMask).coerceIn(0f, 1f)
            }
            if (hasSecCurves) {
                val lumSatDelta = (sampleCurveRow1(curvesRgba, 3, l) - 0.5f) * 1.6f
                s = (s * max(0f, 1f + lumSatDelta)).coerceIn(0f, 1f)
            }
            val rgb = hslToRgb(h, s, l)
            sr = rgb[0]; sg = rgb[1]; sb = rgb[2]
        }

        // Film Look, Super8, Film Density, Film Sat, DIR, Split, Bleach, Saturate, 3-Strip, Print
        if (!params.filmLook.isIdentity()) {
            val fl = params.filmLook
            var br = sr; var bg = sg; var bb = sb
            when (fl.stockIndex) {
                0 -> { br = (br * 0.98f + 0.01f * (1f - br)).coerceIn(0f, 1f); bb = (bb * 1.02f + 0.028f * (1f - bb)).coerceIn(0f, 1f) }
                1 -> { br = (br * 1.03f + 0.015f).coerceIn(0f, 1f); bb = (bb * 0.97f).coerceIn(0f, 1f) }
                2 -> { val l = 0.2126f * br + 0.7152f * bg + 0.0722f * bb; br = (l + (br - l) * 1.14f).coerceIn(0f, 1f); bg = (l + (bg - l) * 1.12f).coerceIn(0f, 1f); bb = (l + (bb - l) * 1.10f).coerceIn(0f, 1f) }
                3 -> { br = (br * 1.02f + 0.018f * (1f - br)).coerceIn(0f, 1f); bb = (bb * 0.98f + 0.014f * (1f - bb)).coerceIn(0f, 1f) }
                4 -> { br = sCurve(br, 0.24f); bg = sCurve(bg, 0.24f); bb = sCurve(bb, 0.22f) }
                else -> { val m = (0.28f * br + 0.58f * bg + 0.14f * bb).coerceIn(0f, 1f); br = m; bg = m; bb = m }
            }
            val blend = fl.blend.coerceIn(0f, 1f)
            sr = (sr + (br - sr) * blend).coerceIn(0f, 1f)
            sg = (sg + (bg - sg) * blend).coerceIn(0f, 1f)
            sb = (sb + (bb - sb) * blend).coerceIn(0f, 1f)
        }

        if (params.bleachBypass.amount > 1e-4f) {
            val bb = params.bleachBypass
            val luma = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
            val protect = 1f - smoothstep(0.65f, 1f, luma) * bb.highlightProtect * 0.65f
            val cf = 1f + bb.contrastBoost * 0.85f * protect
            val bR = (((sr + (luma - sr) * bb.desat) - 0.5f) * cf + 0.5f).coerceIn(0f, 1f)
            val bG = (((sg + (luma - sg) * bb.desat) - 0.5f) * cf + 0.5f).coerceIn(0f, 1f)
            val bB = (((sb + (luma - sb) * bb.desat) - 0.5f) * cf + 0.5f).coerceIn(0f, 1f)
            val a = bb.amount.coerceIn(0f, 1f)
            sr += (bR - sr) * a; sg += (bG - sg) * a; sb += (bB - sb) * a
        }

        if (params.threeStrip.strength > 1e-4f) {
            val ts = params.threeStrip
            val tR = (sr * 1.18f - sg * 0.14f - sb * 0.04f + ts.redCyan * 0.14f + ts.warmth * 0.05f).coerceIn(0f, 1f)
            val tG = (-sr * 0.08f + sg * 1.16f - sb * 0.08f + ts.greenMagenta * 0.14f).coerceIn(0f, 1f)
            val tB = (-sr * 0.06f - sg * 0.12f + sb * 1.18f - ts.warmth * 0.04f).coerceIn(0f, 1f)
            val a = ts.strength.coerceIn(0f, 1f)
            sr += (tR - sr) * a; sg += (tG - sg) * a; sb += (tB - sb) * a
        }

        sr = sampleCurve(curvesRgba, 0, sr)
        sg = sampleCurve(curvesRgba, 1, sg)
        sb = sampleCurve(curvesRgba, 2, sb)
        sr = sampleCurve(curvesRgba, 3, sr)
        sg = sampleCurve(curvesRgba, 3, sg)
        sb = sampleCurve(curvesRgba, 3, sb)

        if (lut != null && lut.size >= 2 && params.lutIntensity > 0f) {
            val lutSample = sampleLut3D(lut, sr, sg, sb)
            val alpha = params.lutIntensity.coerceIn(0f, 1f)
            sr = (sr * (1f - alpha) + lutSample[0] * alpha).coerceIn(0f, 1f)
            sg = (sg * (1f - alpha) + lutSample[1] * alpha).coerceIn(0f, 1f)
            sb = (sb * (1f - alpha) + lutSample[2] * alpha).coerceIn(0f, 1f)
        }

        if (lut2 != null && lut2.size >= 2 && params.lutStackEnabled && params.lut2Intensity > 0f) {
            val lut2Sample = sampleLut3D(lut2, sr, sg, sb)
            val alpha2 = params.lut2Intensity.coerceIn(0f, 1f)
            sr = (sr * (1f - alpha2) + lut2Sample[0] * alpha2).coerceIn(0f, 1f)
            sg = (sg * (1f - alpha2) + lut2Sample[1] * alpha2).coerceIn(0f, 1f)
            sb = (sb * (1f - alpha2) + lut2Sample[2] * alpha2).coerceIn(0f, 1f)
        }

        outRgb[0] = sr.coerceIn(0f, 1f)
        outRgb[1] = sg.coerceIn(0f, 1f)
        outRgb[2] = sb.coerceIn(0f, 1f)
    }

    fun sampleLut3D(lut: Lut3D, r: Float, g: Float, b: Float): FloatArray {
        val n = lut.size
        val scale = (n - 1).toFloat()
        val fr = r.coerceIn(0f, 1f) * scale
        val fg = g.coerceIn(0f, 1f) * scale
        val fb = b.coerceIn(0f, 1f) * scale
        val r0 = min(fr.toInt(), n - 2)
        val g0 = min(fg.toInt(), n - 2)
        val b0 = min(fb.toInt(), n - 2)
        val dr = fr - r0
        val dg = fg - g0
        val db = fb - b0

        fun at(ir: Int, ig: Int, ib: Int, c: Int): Float =
            lut.rgb[((ib * n + ig) * n + ir) * 3 + c]

        val out = FloatArray(3)
        for (c in 0 until 3) {
            val c000 = at(r0, g0, b0, c)
            val c100 = at(r0 + 1, g0, b0, c)
            val c010 = at(r0, g0 + 1, b0, c)
            val c110 = at(r0 + 1, g0 + 1, b0, c)
            val c001 = at(r0, g0, b0 + 1, c)
            val c101 = at(r0 + 1, g0, b0 + 1, c)
            val c011 = at(r0, g0 + 1, b0 + 1, c)
            val c111 = at(r0 + 1, g0 + 1, b0 + 1, c)

            val c00 = c000 + (c100 - c000) * dr
            val c10 = c010 + (c110 - c010) * dr
            val c01 = c001 + (c101 - c001) * dr
            val c11 = c011 + (c111 - c011) * dr

            val c0 = c00 + (c10 - c00) * dg
            val c1 = c01 + (c11 - c01) * dg
            out[c] = (c0 + (c1 - c0) * db).coerceIn(0f, 1f)
        }
        return out
    }

    private fun sCurve(x: Float, str: Float): Float =
        (x + str * (x - 0.5f) * x * (1f - x) * 4f).coerceIn(0f, 1f)

    private fun logToLinCineon(v: Float, toe: Float, slope: Float): Float {
        val x = v.coerceIn(0f, 1f)
        val cut = exp(((x - 0.386f) / 0.145f).toDouble()).toFloat() - 0.01f
        return max(0f, cut * 0.18f + toe * x * (1f / slope))
    }

    private fun invHlg(e: Float): Float {
        val a = 0.17883277f; val bC = 0.28466892f; val c = 0.55991073f
        return if (e <= 0.5f) (e * e / 3f) else ((exp(((e - c) / a).toDouble()).toFloat() + bC) / 12f)
    }

    private fun invPq(n: Float): Float {
        val m1 = 0.1593017578125f; val m2 = 78.84375f
        val c1 = 0.8359375f; val c2 = 18.8515625f; val c3 = 18.6875f
        val p = n.coerceIn(0f, 1f).pow(1f / m2)
        val num = max(p - c1, 0f)
        val den = max(c2 - c3 * p, 1e-5f)
        return (num / den).pow(1f / m1) * 12f
    }

    private fun invACEScct(v: Float): Float = max(
        0f,
        if (v <= 0.155251f) ((v - 0.0729055f) / 10.5402f) else 2.0.pow((v * 17.52f - 9.72f).toDouble()).toFloat()
    )

    private fun fwdACEScct(x: Float): Float =
        (if (x <= 0.0078125f) (10.5402f * x + 0.0729055f) else ((ln(max(x, 1e-5f)) / ln(2f) + 9.72f) / 17.52f)).coerceIn(0f, 1f)

    private fun acesFilmic(x: Float): Float {
        val v = max(0f, x)
        return ((v * (2.51f * v + 0.03f)) / (v * (2.43f * v + 0.59f) + 0.14f)).coerceIn(0f, 1f)
    }

    private fun softCap(x: Float): Float {
        if (x <= 0.85f) return max(0f, x)
        val t = x - 0.85f
        return (0.85f + (0.15f * t) / (0.15f + t)).coerceIn(0f, 1f)
    }

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    private fun linearToSrgb(c: Float): Float {
        val v = max(0f, c)
        return if (v <= 0.0031308f) v * 12.92f else (1.055 * v.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val denom = edge1 - edge0
        if (abs(denom) < 1e-7f) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / denom).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun smootherstep(edge0: Float, edge1: Float, x: Float): Float {
        val denom = edge1 - edge0
        if (abs(denom) < 1e-7f) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / denom).coerceIn(0f, 1f)
        return t * t * t * (t * (t * 6f - 15f) + 10f)
    }

    private fun sampleCurve(curvesRgba: ByteArray, channel: Int, x: Float): Float {
        val pos = x.coerceIn(0f, 1f) * 255f
        val i0 = min(pos.toInt(), 254)
        val f = pos - i0
        val v0 = (curvesRgba[i0 * 4 + channel].toInt() and 0xFF) / 255f
        val v1 = (curvesRgba[(i0 + 1) * 4 + channel].toInt() and 0xFF) / 255f
        return v0 * (1f - f) + v1 * f
    }

    private fun sampleCurveRow1(curvesRgba: ByteArray, channel: Int, x: Float): Float {
        if (curvesRgba.size < 2048) return 0.5f
        val pos = x.coerceIn(0f, 1f) * 255f
        val i0 = min(pos.toInt(), 254)
        val f = pos - i0
        val off = 256 * 4
        val v0 = (curvesRgba[off + i0 * 4 + channel].toInt() and 0xFF) / 255f
        val v1 = (curvesRgba[off + (i0 + 1) * 4 + channel].toInt() and 0xFF) / 255f
        return v0 * (1f - f) + v1 * f
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = 0.5f * (maxC + minC)
        val d = maxC - minC
        if (d <= 1e-6f) return floatArrayOf(0f, 0f, l)
        val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
        var h = when (maxC) {
            r -> (g - b) / d + (if (g < b) 6f else 0f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        h /= 6f
        return floatArrayOf(h, s, l)
    }

    private fun hue2rgb(p: Float, q: Float, tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    private fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
        if (s <= 1e-6f) return floatArrayOf(l, l, l)
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        return floatArrayOf(
            hue2rgb(p, q, h + 1f / 3f),
            hue2rgb(p, q, h),
            hue2rgb(p, q, h - 1f / 3f)
        )
    }

    private val BAND_CENTERS = floatArrayOf(
        0f / 360f, 30f / 360f, 60f / 360f, 120f / 360f,
        180f / 360f, 240f / 360f, 275f / 360f, 320f / 360f
    )

    private val BAND_WIDTHS = floatArrayOf(
        35f / 360f, 30f / 360f, 40f / 360f, 55f / 360f,
        55f / 360f, 45f / 360f, 40f / 360f, 40f / 360f
    )
}
