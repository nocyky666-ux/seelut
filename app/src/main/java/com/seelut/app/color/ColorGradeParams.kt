package com.seelut.app.color

import kotlin.math.abs

data class CurvePoint(val x: Float, val y: Float)

enum class CurveChannel(val label: String) {
    MASTER("Master"),
    RED("Red"),
    GREEN("Green"),
    BLUE("Blue")
}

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
    val masterCurve: List<CurvePoint> = defaultCurve(),
    val redCurve: List<CurvePoint> = defaultCurve(),
    val greenCurve: List<CurvePoint> = defaultCurve(),
    val blueCurve: List<CurvePoint> = defaultCurve(),
    val hslBands: List<HslBandAdjustment> = List(8) { HslBandAdjustment() },
    val lutId: String? = null,
    val lutName: String? = null,
    val lutIntensity: Float = 1f
) {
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
            isIdentityCurve(masterCurve) &&
            isIdentityCurve(redCurve) &&
            isIdentityCurve(greenCurve) &&
            isIdentityCurve(blueCurve) &&
            hslBands.all { it.hueShift == 0f && it.satShift == 0f && it.lumShift == 0f } &&
            (lutId == null || lutIntensity == 0f)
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

    fun hasActiveHsl(): Boolean =
        hslBands.any { it.hueShift != 0f || it.satShift != 0f || it.lumShift != 0f }

    fun buildCurveRgbaBytes(): ByteArray {
        val rTable = evaluateMonotoneCurve256(redCurve)
        val gTable = evaluateMonotoneCurve256(greenCurve)
        val bTable = evaluateMonotoneCurve256(blueCurve)
        val mTable = evaluateMonotoneCurve256(masterCurve)
        val bytes = ByteArray(256 * 4)
        for (i in 0 until 256) {
            bytes[i * 4 + 0] = rTable[i]
            bytes[i * 4 + 1] = gTable[i]
            bytes[i * 4 + 2] = bTable[i]
            bytes[i * 4 + 3] = mTable[i]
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

    companion object {
        fun defaultCurve(): List<CurvePoint> = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))

        fun isIdentityCurve(points: List<CurvePoint>): Boolean {
            if (points.size < 2) return true
            return points.all { abs(it.x - it.y) < 1e-4f }
        }

        /**
         * Fritsch-Carlson monotone cubic Hermite interpolation sampled to 256 8-bit entries.
         * Guarantees exact identity when points lie on y == x and prevents spline overshoot.
         */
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
