package com.seelut.app.color

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt

enum class ScopeMode(val label: String) {
    HISTOGRAM("Histogram"),
    PARADE("RGB Parade"),
    WAVEFORM("Waveform"),
    VECTORSCOPE("Vectorscope"),
    HIDDEN("Off")
}

data class ScopesData(
    val histLuma: FloatArray = FloatArray(64),
    val histRed: FloatArray = FloatArray(64),
    val histGreen: FloatArray = FloatArray(64),
    val histBlue: FloatArray = FloatArray(64),
    val waveLuma: FloatArray = FloatArray(48 * 32),
    val paradeRed: FloatArray = FloatArray(24 * 32),
    val paradeGreen: FloatArray = FloatArray(24 * 32),
    val paradeBlue: FloatArray = FloatArray(24 * 32),
    val vectorscope: FloatArray = FloatArray(48 * 48)
)

object ScopesComputer {

    fun compute(bitmap: Bitmap): ScopesData {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return ScopesData()

        val stepX = max(1, w / 96)
        val stepY = max(1, h / 72)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val rgba = ByteArray(((w + stepX - 1) / stepX) * ((h + stepY - 1) / stepY) * 4)
        var sw = 0
        var sh = 0
        var outIdx = 0
        for (y in 0 until h step stepY) {
            sh++
            var rowCount = 0
            val rowOff = y * w
            for (x in 0 until w step stepX) {
                rowCount++
                val c = pixels[rowOff + x]
                rgba[outIdx++] = ((c ushr 16) and 0xFF).toByte()
                rgba[outIdx++] = ((c ushr 8) and 0xFF).toByte()
                rgba[outIdx++] = (c and 0xFF).toByte()
                rgba[outIdx++] = (-1).toByte()
            }
            if (sw == 0) sw = rowCount
        }
        return computeFromRgba(rgba, sw.coerceAtLeast(1), sh.coerceAtLeast(1))
    }

    fun computeFromRgba(rgba: ByteArray, w: Int, h: Int): ScopesData {
        if (w <= 0 || h <= 0 || rgba.size < w * h * 4) return ScopesData()

        NativeColorBridge.computeScopesNative(rgba, w, h)?.let { flat ->
            if (flat.size >= 6400) {
                var off = 0
                fun take(len: Int): FloatArray = FloatArray(len) { flat[off++] }
                return ScopesData(
                    histLuma = take(64),
                    histRed = take(64),
                    histGreen = take(64),
                    histBlue = take(64),
                    waveLuma = take(48 * 32),
                    paradeRed = take(24 * 32),
                    paradeGreen = take(24 * 32),
                    paradeBlue = take(24 * 32),
                    vectorscope = take(48 * 48)
                )
            }
        }

        val lRaw = IntArray(64)
        val rRaw = IntArray(64)
        val gRaw = IntArray(64)
        val bRaw = IntArray(64)
        val waveRaw = IntArray(48 * 32)
        val parRRaw = IntArray(24 * 32)
        val parGRaw = IntArray(24 * 32)
        val parBRaw = IntArray(24 * 32)
        val vecRaw = IntArray(48 * 48)

        for (y in 0 until h) {
            val rowOff = y * w * 4
            for (x in 0 until w) {
                val p = rowOff + x * 4
                val r = rgba[p + 0].toInt() and 0xFF
                val g = rgba[p + 1].toInt() and 0xFF
                val b = rgba[p + 2].toInt() and 0xFF
                val yLuma = (0.2126f * r + 0.7152f * g + 0.0722f * b).roundToInt().coerceIn(0, 255)

                lRaw[yLuma ushr 2]++
                rRaw[r ushr 2]++
                gRaw[g ushr 2]++
                bRaw[b ushr 2]++

                val col48 = ((x.toFloat() / w) * 48f).toInt().coerceIn(0, 47)
                val row32 = (yLuma ushr 3).coerceIn(0, 31)
                waveRaw[col48 * 32 + row32]++

                val col24 = ((x.toFloat() / w) * 24f).toInt().coerceIn(0, 23)
                parRRaw[col24 * 32 + (r ushr 3).coerceIn(0, 31)]++
                parGRaw[col24 * 32 + (g ushr 3).coerceIn(0, 31)]++
                parBRaw[col24 * 32 + (b ushr 3).coerceIn(0, 31)]++

                val rf = r / 255f
                val gf = g / 255f
                val bf = b / 255f
                val yf = 0.2126f * rf + 0.7152f * gf + 0.0722f * bf
                val cb = (bf - yf) / 1.8556f
                val cr = (rf - yf) / 1.5748f
                val vx = ((cb + 0.5f) * 47f).roundToInt().coerceIn(0, 47)
                val vy = ((0.5f - cr) * 47f).roundToInt().coerceIn(0, 47)
                vecRaw[vy * 48 + vx]++
            }
        }

        val maxHist = max(1, max(max(lRaw.max(), rRaw.max()), max(gRaw.max(), bRaw.max()))).toFloat()

        return ScopesData(
            histLuma = FloatArray(64) { lRaw[it] / maxHist },
            histRed = FloatArray(64) { rRaw[it] / maxHist },
            histGreen = FloatArray(64) { gRaw[it] / maxHist },
            histBlue = FloatArray(64) { bRaw[it] / maxHist },
            waveLuma = normalizeGrid(waveRaw),
            paradeRed = normalizeGrid(parRRaw),
            paradeGreen = normalizeGrid(parGRaw),
            paradeBlue = normalizeGrid(parBRaw),
            vectorscope = normalizeGrid(vecRaw)
        )
    }

    private fun normalizeGrid(raw: IntArray): FloatArray {
        val m = max(1, raw.max()).toFloat()
        return FloatArray(raw.size) { (raw[it] / m * 2.4f).coerceIn(0f, 1f) }
    }
}
