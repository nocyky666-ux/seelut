package com.seelut.app.color

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bridge to libseelut_color.so (C++ NDK) with pure-Kotlin parity fallback for JVM unit tests and masking.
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
        curveRgbaBytes: ByteArray,
        lutRgbArray: FloatArray?,
        lutSize: Int
    ): Int

    private external fun nativeBakeLut3D(
        basicArray: FloatArray,
        wheelsArray: FloatArray,
        hslArray: FloatArray,
        curveRgbaBytes: ByteArray,
        baseLutRgbArray: FloatArray?,
        baseLutSize: Int,
        outLutSize: Int
    ): FloatArray?

    fun gradeBitmap(
        src: Bitmap,
        dst: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        includeMaskOverlay: Boolean = false
    ): Boolean {
        val basic = params.toBasicFloatArray()
        val wheels = params.toWheelsFloatArray()
        val hsl = params.toHslFloatArray()
        val curves = params.buildCurveRgbaBytes()
        if (isNativeLoaded && params.mask.type == MaskShapeType.NONE) {
            val rc = nativeGradeBitmap(
                src,
                dst,
                basic,
                wheels,
                hsl,
                curves,
                lut?.rgb,
                lut?.size ?: 0
            )
            if (rc == 0) return true
        }
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        gradeArgbPixelsKotlin(pixels, w, h, params, lut, includeMaskOverlay)
        dst.setPixels(pixels, 0, w, 0, 0, w, h)
        return true
    }

    fun bakeToLut3D(
        params: ColorGradeParams,
        baseLut: Lut3D?,
        outSize: Int,
        title: String
    ): Lut3D {
        require(outSize in setOf(17, 33, 65)) { "Supported LUT sizes are 17, 33, or 65" }
        val basic = params.toBasicFloatArray()
        val wheels = params.toWheelsFloatArray()
        val hsl = params.toHslFloatArray()
        val curves = params.buildCurveRgbaBytes()
        val nativeBaked = if (isNativeLoaded) {
            nativeBakeLut3D(basic, wheels, hsl, curves, baseLut?.rgb, baseLut?.size ?: 0, outSize)
        } else {
            null
        }
        val rgb = nativeBaked ?: bakeToLut3DKotlin(params, baseLut, outSize)
        return Lut3D(
            id = "baked_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
            title = title,
            category = "Custom",
            size = outSize,
            rgb = rgb
        )
    }

    fun gradeArgbPixelsKotlin(
        pixels: IntArray,
        width: Int,
        height: Int,
        params: ColorGradeParams,
        lut: Lut3D?,
        includeMaskOverlay: Boolean = false
    ) {
        val curves = params.buildCurveRgbaBytes()
        val out = FloatArray(3)
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        val hasMask = params.mask.type != MaskShapeType.NONE
        for (y in 0 until height) {
            val v = (y + 0.5f) / height.toFloat()
            for (x in 0 until width) {
                val i = y * width + x
                val argb = pixels[i]
                val a = (argb ushr 24) and 0xFF
                val r = ((argb ushr 16) and 0xFF) / 255f
                val g = ((argb ushr 8) and 0xFF) / 255f
                val b = (argb and 0xFF) / 255f
                gradePixelKotlin(r, g, b, params, curves, lut, out)
                var fr = out[0]
                var fg = out[1]
                var fb = out[2]
                if (hasMask) {
                    val u = (x + 0.5f) / width.toFloat()
                    val mw = computeMaskWeight(u, v, aspect, params.mask)
                    fr = r * (1f - mw) + fr * mw
                    fg = g * (1f - mw) + fg * mw
                    fb = b * (1f - mw) + fb * mw
                    if (includeMaskOverlay && params.mask.showOverlay) {
                        val tintW = (1f - mw) * 0.35f
                        fr = fr * (1f - tintW) + 0.88f * tintW
                        fg = fg * (1f - tintW) + 0.16f * tintW
                        fb = fb * (1f - tintW) + 0.22f * tintW
                    }
                }
                val ir = (fr * 255f).roundToInt().coerceIn(0, 255)
                val ig = (fg * 255f).roundToInt().coerceIn(0, 255)
                val ib = (fb * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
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
        val f = max(mask.feather, 0.005f)
        val raw = when (mask.type) {
            MaskShapeType.NONE -> 1f
            MaskShapeType.CIRCLE -> {
                val rX = max(mask.radiusX * aspect, 0.01f)
                val rY = max(mask.radiusY, 0.01f)
                val dist = hypot(rx / rX, ry / rY)
                1f - smoothstep(max(0f, 1f - f), 1f + f, dist)
            }
            MaskShapeType.LINEAR -> smoothstep(-f, f, ry)
            MaskShapeType.RECT -> {
                val hW = max(mask.radiusX * aspect, 0.01f)
                val hH = max(mask.radiusY, 0.01f)
                val qx = abs(rx) - hW
                val qy = abs(ry) - hH
                val sdf = hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f)
                1f - smoothstep(-f * 0.5f, f * 0.5f, sdf)
            }
        }
        return if (mask.invert) 1f - raw else raw
    }

    fun bakeToLut3DKotlin(params: ColorGradeParams, baseLut: Lut3D?, outSize: Int): FloatArray {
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
                    gradePixelKotlin(r, g, b, params, curves, baseLut, out)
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
        outRgb: FloatArray
    ) {
        var lr = srgbToLinear(inR.coerceIn(0f, 1f))
        var lg = srgbToLinear(inG.coerceIn(0f, 1f))
        var lb = srgbToLinear(inB.coerceIn(0f, 1f))

        if (params.exposure != 0f) {
            val gain = 2.0.pow(params.exposure.toDouble()).toFloat()
            lr *= gain
            lg *= gain
            lb *= gain
        }
        if (params.temperature != 0f || params.tint != 0f) {
            val tWarm = params.temperature * 0.22f
            val tMagenta = params.tint * 0.16f
            lr *= max(0.2f, 1f + tWarm + tMagenta * 0.45f)
            lg *= max(0.2f, 1f - tMagenta)
            lb *= max(0.2f, 1f - tWarm + tMagenta * 0.45f)
        }
        if (lr > 1f || lg > 1f || lb > 1f) {
            lr = softCap(lr).coerceIn(0f, 1f)
            lg = softCap(lg).coerceIn(0f, 1f)
            lb = softCap(lb).coerceIn(0f, 1f)
        }

        var sr = linearToSrgb(lr)
        var sg = linearToSrgb(lg)
        var sb = linearToSrgb(lb)

        sr = (sr + params.brightness * 0.25f).coerceIn(0f, 1f)
        sg = (sg + params.brightness * 0.25f).coerceIn(0f, 1f)
        sb = (sb + params.brightness * 0.25f).coerceIn(0f, 1f)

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
            val gR = max(0.05f, 1f + (params.gainWheel.r + params.gainWheel.luma) * 0.65f)
            val gG = max(0.05f, 1f + (params.gainWheel.g + params.gainWheel.luma) * 0.65f)
            val gB = max(0.05f, 1f + (params.gainWheel.b + params.gainWheel.luma) * 0.65f)
            sr = (sr * gR).coerceIn(0f, 1f)
            sg = (sg * gG).coerceIn(0f, 1f)
            sb = (sb * gB).coerceIn(0f, 1f)

            val lR = (params.liftWheel.r + params.liftWheel.luma) * 0.28f
            val lG = (params.liftWheel.g + params.liftWheel.luma) * 0.28f
            val lB = (params.liftWheel.b + params.liftWheel.luma) * 0.28f
            sr = (sr + lR * (1f - sr)).coerceIn(0f, 1f)
            sg = (sg + lG * (1f - sg)).coerceIn(0f, 1f)
            sb = (sb + lB * (1f - sb)).coerceIn(0f, 1f)

            if (!params.gammaWheel.isIdentity()) {
                val gmR = 1f / (1f + (params.gammaWheel.r + params.gammaWheel.luma) * 0.85f).coerceIn(0.2f, 4f)
                val gmG = 1f / (1f + (params.gammaWheel.g + params.gammaWheel.luma) * 0.85f).coerceIn(0.2f, 4f)
                val gmB = 1f / (1f + (params.gammaWheel.b + params.gammaWheel.luma) * 0.85f).coerceIn(0.2f, 4f)
                sr = sr.toDouble().pow(gmR.toDouble()).toFloat().coerceIn(0f, 1f)
                sg = sg.toDouble().pow(gmG.toDouble()).toFloat().coerceIn(0f, 1f)
                sb = sb.toDouble().pow(gmB.toDouble()).toFloat().coerceIn(0f, 1f)
            }

            sr = (sr + (params.offsetWheel.r + params.offsetWheel.luma) * 0.25f).coerceIn(0f, 1f)
            sg = (sg + (params.offsetWheel.g + params.offsetWheel.luma) * 0.25f).coerceIn(0f, 1f)
            sb = (sb + (params.offsetWheel.b + params.offsetWheel.luma) * 0.25f).coerceIn(0f, 1f)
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

        if (params.hasActiveHsl()) {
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
                    dL += w * band.lumShift
                }
                val satMask = smoothstep(0.02f, 0.14f, s)
                h = ((h + dH * (30f / 360f) * satMask) % 1f + 1f) % 1f
                s = (s * max(0f, 1f + dS * satMask)).coerceIn(0f, 1f)
                l = (l + dL * 0.28f * satMask).coerceIn(0f, 1f)
                val rgb = hslToRgb(h, s, l)
                sr = rgb[0]
                sg = rgb[1]
                sb = rgb[2]
            }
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

    private fun softCap(x: Float): Float {
        if (x <= 0.85f) return max(0f, x)
        val t = x - 0.85f
        return 0.85f + (0.15f * t) / (0.15f + t)
    }

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    private fun linearToSrgb(c: Float): Float {
        val v = max(0f, c)
        return if (v <= 0.0031308f) v * 12.92f else (1.055 * v.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun sampleCurve(curvesRgba: ByteArray, channel: Int, x: Float): Float {
        val pos = x.coerceIn(0f, 1f) * 255f
        val i0 = min(pos.toInt(), 254)
        val f = pos - i0
        val v0 = (curvesRgba[i0 * 4 + channel].toInt() and 0xFF) / 255f
        val v1 = (curvesRgba[(i0 + 1) * 4 + channel].toInt() and 0xFF) / 255f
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
