package com.seelut.app.color

import java.util.Locale
import kotlin.math.cbrt
import kotlin.math.roundToInt

data class Lut3D(
    val id: String,
    val title: String,
    val category: String,
    val size: Int,
    /** Packed RGB float32 in standard .cube order: ((b * size + g) * size + r) * 3 */
    val rgb: FloatArray,
    val isBuiltIn: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Lut3D) return false
        return id == other.id && title == other.title && size == other.size && rgb.contentEquals(other.rgb)
    }

    override fun hashCode(): Int = 31 * id.hashCode() + size
}

object LutParser {

    fun createIdentity(size: Int = 33, id: String = "identity", title: String = "Neutral Identity"): Lut3D {
        require(size in 2..65) { "LUT size must be 2..65" }
        val rgb = FloatArray(size * size * size * 3)
        val denom = (size - 1).toFloat()
        for (b in 0 until size) {
            val fb = b / denom
            for (g in 0 until size) {
                val fg = g / denom
                for (r in 0 until size) {
                    val idx = ((b * size + g) * size + r) * 3
                    rgb[idx + 0] = r / denom
                    rgb[idx + 1] = fg
                    rgb[idx + 2] = fb
                }
            }
        }
        return Lut3D(id = id, title = title, category = "Natural", size = size, rgb = rgb, isBuiltIn = true)
    }

    fun parseByExtension(fileName: String, content: String): Lut3D {
        val lower = fileName.lowercase(Locale.US)
        val baseTitle = fileName.substringBeforeLast('.').ifBlank { "Imported LUT" }
        return when {
            lower.endsWith(".cube") -> parseCube(content, baseTitle)
            lower.endsWith(".3dl") -> parse3dl(content, baseTitle)
            lower.endsWith(".look") -> parseLook(content, baseTitle)
            else -> parseCube(content, baseTitle)
        }
    }

    fun parseCube(content: String, fallbackTitle: String = "Imported Cube"): Lut3D {
        var title = fallbackTitle
        var size3d = -1
        var size1d = -1
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val values = ArrayList<Float>(33 * 33 * 33 * 3)

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach

            val tokens = line.split(Regex("\\s+"))
            when (tokens[0].uppercase(Locale.US)) {
                "TITLE" -> {
                    title = line.substringAfter("TITLE", "").trim().trim('"').ifBlank { fallbackTitle }
                }
                "LUT_3D_SIZE" -> {
                    size3d = tokens.getOrNull(1)?.toIntOrNull()
                        ?: throw IllegalArgumentException("Invalid LUT_3D_SIZE")
                }
                "LUT_1D_SIZE" -> {
                    size1d = tokens.getOrNull(1)?.toIntOrNull()
                        ?: throw IllegalArgumentException("Invalid LUT_1D_SIZE")
                }
                "DOMAIN_MIN" -> {
                    if (tokens.size >= 4) {
                        domainMin[0] = tokens[1].toFloatOrNull() ?: 0f
                        domainMin[1] = tokens[2].toFloatOrNull() ?: 0f
                        domainMin[2] = tokens[3].toFloatOrNull() ?: 0f
                    }
                }
                "DOMAIN_MAX" -> {
                    if (tokens.size >= 4) {
                        domainMax[0] = tokens[1].toFloatOrNull() ?: 1f
                        domainMax[1] = tokens[2].toFloatOrNull() ?: 1f
                        domainMax[2] = tokens[3].toFloatOrNull() ?: 1f
                    }
                }
                "LUT_3D_INPUT_RANGE", "LUT_1D_INPUT_RANGE" -> {
                    if (tokens.size >= 3) {
                        val minV = tokens[1].toFloatOrNull() ?: 0f
                        val maxV = tokens[2].toFloatOrNull() ?: 1f
                        domainMin.fill(minV)
                        domainMax.fill(maxV)
                    }
                }
                else -> {
                    if (tokens.size >= 3) {
                        val r = tokens[0].toFloatOrNull()
                        val g = tokens[1].toFloatOrNull()
                        val b = tokens[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            values.add(normalizeDomain(r, domainMin[0], domainMax[0]))
                            values.add(normalizeDomain(g, domainMin[1], domainMax[1]))
                            values.add(normalizeDomain(b, domainMin[2], domainMax[2]))
                        }
                    }
                }
            }
        }

        if (size3d in 2..65) {
            val expected = size3d * size3d * size3d * 3
            require(values.size >= expected) {
                "Cube data incomplete: expected $expected floats, got ${values.size}"
            }
            val out = FloatArray(expected)
            for (i in 0 until expected) out[i] = values[i]
            return Lut3D(
                id = "custom_${title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}",
                title = title,
                category = "Custom",
                size = size3d,
                rgb = out
            )
        }

        if (size1d >= 2 && values.size >= size1d * 3) {
            val outSize = 17
            val out = FloatArray(outSize * outSize * outSize * 3)
            for (b in 0 until outSize) {
                for (g in 0 until outSize) {
                    for (r in 0 until outSize) {
                        val idx = ((b * outSize + g) * outSize + r) * 3
                        out[idx + 0] = sample1D(values, size1d, 0, r / (outSize - 1f))
                        out[idx + 1] = sample1D(values, size1d, 1, g / (outSize - 1f))
                        out[idx + 2] = sample1D(values, size1d, 2, b / (outSize - 1f))
                    }
                }
            }
            return Lut3D(
                id = "custom_${title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}",
                title = title,
                category = "Custom",
                size = outSize,
                rgb = out
            )
        }

        val inferred = cbrt((values.size / 3).toDouble()).roundToInt()
        require(inferred in 2..65 && inferred * inferred * inferred * 3 == values.size) {
            "Unsupported or malformed .cube file"
        }
        return Lut3D(
            id = "custom_${title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}",
            title = title,
            category = "Custom",
            size = inferred,
            rgb = values.toFloatArray()
        )
    }

    fun parse3dl(content: String, fallbackTitle: String = "Imported 3DL"): Lut3D {
        val rows = ArrayList<FloatArray>()
        var headerMeshCount = -1
        var maxValue = 0f

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("3DMESH", ignoreCase = true) || line.startsWith("Mesh", ignoreCase = true)) {
                return@forEach
            }
            val nums = line.split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }
            if (nums.isEmpty()) return@forEach
            if (rows.isEmpty() && headerMeshCount < 0 && nums.size != 3) {
                headerMeshCount = nums.size
                return@forEach
            }
            if (nums.size >= 3) {
                rows.add(floatArrayOf(nums[0], nums[1], nums[2]))
                maxValue = maxOf(maxValue, nums[0], nums[1], nums[2])
            }
        }

        // Handle 3-element shaper header (e.g. "0 2048 4095") when total rows == 3^3 + 1
        if (headerMeshCount < 0 && rows.size == 28) {
            rows.removeAt(0)
            headerMeshCount = 3
            maxValue = rows.maxOf { maxOf(it[0], it[1], it[2]) }
        }

        val inferred = if (headerMeshCount in 2..65 && headerMeshCount * headerMeshCount * headerMeshCount == rows.size) {
            headerMeshCount
        } else {
            cbrt(rows.size.toDouble()).roundToInt()
        }
        require(inferred in 2..65 && inferred * inferred * inferred == rows.size) {
            "Invalid .3dl LUT row count: ${rows.size}"
        }

        val scale = when {
            maxValue <= 1.05f -> 1f
            maxValue <= 255.5f -> 255f
            maxValue <= 1023.5f -> 1023f
            maxValue <= 4095.5f -> 4095f
            else -> 65535f
        }

        // Convert standard .3dl (often R outer, G middle, B inner) to .cube order (B outer, G middle, R inner)
        val out = FloatArray(inferred * inferred * inferred * 3)
        var srcIdx = 0
        for (r in 0 until inferred) {
            for (g in 0 until inferred) {
                for (b in 0 until inferred) {
                    val triplet = rows[srcIdx++]
                    val dstIdx = ((b * inferred + g) * inferred + r) * 3
                    out[dstIdx + 0] = (triplet[0] / scale).coerceIn(0f, 1f)
                    out[dstIdx + 1] = (triplet[1] / scale).coerceIn(0f, 1f)
                    out[dstIdx + 2] = (triplet[2] / scale).coerceIn(0f, 1f)
                }
            }
        }

        return Lut3D(
            id = "custom_${fallbackTitle.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}",
            title = fallbackTitle,
            category = "Custom",
            size = inferred,
            rgb = out
        )
    }

    fun parseLook(content: String, fallbackTitle: String = "Imported Look"): Lut3D {
        // Supports XML .look files containing inline <LUT_3D_SIZE> or embedded <LUT><data> text
        val sizeMatch = Regex("<size>(\\d+)</size>", RegexOption.IGNORE_CASE).find(content)
            ?: Regex("LUT_3D_SIZE\\s+(\\d+)", RegexOption.IGNORE_CASE).find(content)
        val embeddedCube = Regex("<data[^>]*>([\\s\\S]*?)</data>", RegexOption.IGNORE_CASE).find(content)
        if (embeddedCube != null) {
            val inner = embeddedCube.groupValues[1].trim()
            if (inner.contains("LUT_3D_SIZE")) {
                return parseCube(inner, fallbackTitle)
            }
            val nums = inner.split(Regex("[\\s,;]+")).mapNotNull { it.toFloatOrNull() }
            val n = sizeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: cbrt((nums.size / 3).toDouble()).roundToInt()
            if (n in 2..65 && nums.size >= n * n * n * 3) {
                val arr = FloatArray(n * n * n * 3)
                for (i in arr.indices) arr[i] = nums[i].coerceIn(0f, 1f)
                return Lut3D(
                    id = "custom_${fallbackTitle.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}",
                    title = fallbackTitle,
                    category = "Custom",
                    size = n,
                    rgb = arr
                )
            }
        }
        return parseCube(content, fallbackTitle)
    }

    /**
     * Parses a standard square Hald CLUT PNG image (width == height == L^3, cube size N = L^2).
     */
    fun parseHaldPng(argbPixels: IntArray, width: Int, height: Int, title: String = "Hald LUT"): Lut3D {
        require(width == height && width >= 8) { "Hald PNG must be square (e.g. 64x64 or 512x512)" }
        val level = cbrt(width.toDouble()).roundToInt()
        require(level * level * level == width) {
            "Hald PNG dimension $width is not a valid cube level^3 (e.g., 64, 125, 216, 512)"
        }
        val cubeSize = level * level
        require(argbPixels.size >= width * height) { "Pixel buffer smaller than Hald dimensions" }

        val out = FloatArray(cubeSize * cubeSize * cubeSize * 3)
        for (b in 0 until cubeSize) {
            for (g in 0 until cubeSize) {
                for (r in 0 until cubeSize) {
                    val haldIdx = r + cubeSize * g + cubeSize * cubeSize * b
                    val argb = argbPixels[haldIdx]
                    val dstIdx = ((b * cubeSize + g) * cubeSize + r) * 3
                    out[dstIdx + 0] = ((argb ushr 16) and 0xFF) / 255f
                    out[dstIdx + 1] = ((argb ushr 8) and 0xFF) / 255f
                    out[dstIdx + 2] = (argb and 0xFF) / 255f
                }
            }
        }
        return Lut3D(
            id = "hald_${title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}",
            title = title,
            category = "Custom",
            size = cubeSize,
            rgb = out
        )
    }

    fun exportCube(lut: Lut3D): String {
        val sb = StringBuilder(lut.size * lut.size * lut.size * 28)
        sb.append("# Created by See LUT\n")
        sb.append("TITLE \"${lut.title.replace("\"", "'")}\"\n")
        sb.append("LUT_3D_SIZE ${lut.size}\n")
        sb.append("DOMAIN_MIN 0.0 0.0 0.0\n")
        sb.append("DOMAIN_MAX 1.0 1.0 1.0\n\n")
        val n = lut.size
        for (b in 0 until n) {
            for (g in 0 until n) {
                for (r in 0 until n) {
                    val idx = ((b * n + g) * n + r) * 3
                    sb.append(
                        String.format(
                            Locale.US,
                            "%.6f %.6f %.6f\n",
                            lut.rgb[idx + 0].coerceIn(0f, 1f),
                            lut.rgb[idx + 1].coerceIn(0f, 1f),
                            lut.rgb[idx + 2].coerceIn(0f, 1f)
                        )
                    )
                }
            }
        }
        return sb.toString()
    }

    private fun normalizeDomain(v: Float, minV: Float, maxV: Float): Float {
        val span = maxV - minV
        if (kotlin.math.abs(span) < 1e-6f) return v.coerceIn(0f, 1f)
        return ((v - minV) / span).coerceIn(0f, 1f)
    }

    private fun sample1D(values: List<Float>, size1d: Int, channel: Int, x: Float): Float {
        val pos = x.coerceIn(0f, 1f) * (size1d - 1)
        val i0 = pos.toInt().coerceIn(0, size1d - 2)
        val f = pos - i0
        val v0 = values[i0 * 3 + channel]
        val v1 = values[(i0 + 1) * 3 + channel]
        return v0 * (1f - f) + v1 * f
    }
}
