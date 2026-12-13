package com.seelut.app.color

import kotlin.math.pow

/**
 * Original non-trademarked procedural LUT presets covering Phase 1 categories.
 */
object BuiltInLuts {

    val all: List<Lut3D> by lazy {
        listOf(
            LutParser.createIdentity(size = 33, id = "identity", title = "Neutral Identity"),
            buildLut("amber_tide", "Amber Tide", "Teal & Orange") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val warmWeight = smoothstep(0.35f, 0.85f, luma)
                val coolWeight = 1f - smoothstep(0.05f, 0.55f, luma)
                val nr = (r + warmWeight * 0.09f - coolWeight * 0.07f).coerceIn(0f, 1f)
                val ng = (g + warmWeight * 0.02f + coolWeight * 0.01f).coerceIn(0f, 1f)
                val nb = (b - warmWeight * 0.08f + coolWeight * 0.09f).coerceIn(0f, 1f)
                sCurve(nr, 0.14f) toTriple sCurve(ng, 0.14f) toTripleEnd sCurve(nb, 0.12f)
            },
            buildLut("obsidian_noir", "Obsidian Noir", "Moody") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val desatR = luma + (r - luma) * 0.65f
                val desatG = luma + (g - luma) * 0.65f
                val desatB = luma + (b - luma) * 0.72f
                val lifted = 0.04f
                Triple(
                    lifted + sCurve(desatR, 0.22f) * (1f - lifted),
                    lifted + sCurve(desatG, 0.22f) * (1f - lifted),
                    lifted + sCurve(desatB, 0.18f) * (1f - lifted) + 0.015f * (1f - luma)
                )
            },
            buildLut("silver_halide", "Silver Halide", "Film Emulation") { r, g, b ->
                val sr = 0.025f + sCurve(r, 0.18f) * 0.96f
                val sg = 0.020f + sCurve(g, 0.16f) * 0.96f
                val sb = 0.030f + sCurve(b, 0.14f) * 0.93f
                val luma = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
                Triple(
                    (luma + (sr - luma) * 0.92f).coerceIn(0f, 1f),
                    (luma + (sg - luma) * 0.92f).coerceIn(0f, 1f),
                    (luma + (sb - luma) * 0.88f).coerceIn(0f, 1f)
                )
            },
            buildLut("morning_mist", "Morning Mist", "Clean") { r, g, b ->
                val lift = 0.035f
                val nr = (lift + r.pow(0.95f) * 0.94f).coerceIn(0f, 1f)
                val ng = (lift + g.pow(0.95f) * 0.95f).coerceIn(0f, 1f)
                val nb = (lift + b.pow(0.92f) * 0.96f).coerceIn(0f, 1f)
                Triple(nr, ng, nb)
            },
            buildLut("sunlit_copper", "Sunlit Copper", "Vintage") { r, g, b ->
                val nr = (0.04f + sCurve(r, 0.10f) * 0.98f).coerceIn(0f, 1f)
                val ng = (0.025f + sCurve(g, 0.10f) * 0.92f).coerceIn(0f, 1f)
                val nb = (0.03f + sCurve(b, 0.08f) * 0.80f).coerceIn(0f, 1f)
                Triple(nr, ng, nb)
            },
            buildLut("nordic_slate", "Nordic Slate", "Cinematic") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val coolR = luma + (r - luma) * 0.78f - 0.02f
                val coolG = luma + (g - luma) * 0.82f
                val coolB = luma + (b - luma) * 0.90f + 0.035f
                Triple(
                    sCurve(coolR.coerceIn(0f, 1f), 0.12f),
                    sCurve(coolG.coerceIn(0f, 1f), 0.12f),
                    sCurve(coolB.coerceIn(0f, 1f), 0.10f)
                )
            },
            buildLut("velvet_portrait", "Velvet Portrait", "Portrait") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val softR = (r + 0.018f * (1f - r)).coerceIn(0f, 1f)
                val softG = (g + 0.008f * (1f - g)).coerceIn(0f, 1f)
                val softB = (b * 0.97f + 0.015f).coerceIn(0f, 1f)
                Triple(
                    (luma + (softR - luma) * 0.94f).coerceIn(0f, 1f),
                    (luma + (softG - luma) * 0.94f).coerceIn(0f, 1f),
                    (luma + (softB - luma) * 0.92f).coerceIn(0f, 1f)
                )
            }
        )
    }

    private fun buildLut(
        id: String,
        title: String,
        category: String,
        size: Int = 17,
        transform: (Float, Float, Float) -> Triple<Float, Float, Float>
    ): Lut3D {
        val rgb = FloatArray(size * size * size * 3)
        val denom = (size - 1).toFloat()
        for (b in 0 until size) {
            val fb = b / denom
            for (g in 0 until size) {
                val fg = g / denom
                for (r in 0 until size) {
                    val (or, og, ob) = transform(r / denom, fg, fb)
                    val idx = ((b * size + g) * size + r) * 3
                    rgb[idx + 0] = or.coerceIn(0f, 1f)
                    rgb[idx + 1] = og.coerceIn(0f, 1f)
                    rgb[idx + 2] = ob.coerceIn(0f, 1f)
                }
            }
        }
        return Lut3D(id = id, title = title, category = category, size = size, rgb = rgb, isBuiltIn = true)
    }

    private fun sCurve(x: Float, amount: Float): Float {
        val t = x.coerceIn(0f, 1f)
        val s = t * t * (3f - 2f * t)
        return (t * (1f - amount) + s * amount).coerceIn(0f, 1f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private infix fun Float.toTriple(second: Float): Pair<Float, Float> = Pair(this, second)
    private infix fun Pair<Float, Float>.toTripleEnd(third: Float): Triple<Float, Float, Float> =
        Triple(first, second, third)
}
