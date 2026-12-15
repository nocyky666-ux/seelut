package com.seelut.app.color

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/**
 * Original non-trademarked procedural 3D LUT collection spanning Creative, Film,
 * Log Transform, and Print categories.
 */
object BuiltInLuts {

    val all: List<Lut3D> by lazy {
        listOf(
            LutParser.createIdentity(size = 33, id = "identity", title = "Neutral Identity"),
            buildLut("deep_cine", "Deep Cine", "Creative") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val coolSh = 1f - smoothstep(0.04f, 0.45f, luma)
                val warmHi = smoothstep(0.45f, 0.90f, luma)
                val nr = sCurve((r - coolSh * 0.04f + warmHi * 0.07f).coerceIn(0f, 1f), 0.20f)
                val ng = sCurve((g + coolSh * 0.01f + warmHi * 0.02f).coerceIn(0f, 1f), 0.18f)
                val nb = sCurve((b + coolSh * 0.06f - warmHi * 0.06f).coerceIn(0f, 1f), 0.16f)
                Triple(0.02f + nr * 0.96f, 0.02f + ng * 0.96f, 0.025f + nb * 0.95f)
            },
            buildLut("tealer", "Tealer", "Creative") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val sh = 1f - smoothstep(0.08f, 0.52f, luma)
                val nr = (r - sh * 0.08f + (r - luma) * 0.10f).coerceIn(0f, 1f)
                val ng = (g + sh * 0.03f).coerceIn(0f, 1f)
                val nb = (b + sh * 0.09f - (r - b) * 0.05f).coerceIn(0f, 1f)
                sCurve(nr, 0.16f) toTriple sCurve(ng, 0.14f) toTripleEnd sCurve(nb, 0.12f)
            },
            buildLut("amber_tide", "Amber Tide", "Creative") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val warmWeight = smoothstep(0.35f, 0.85f, luma)
                val coolWeight = 1f - smoothstep(0.05f, 0.55f, luma)
                val nr = (r + warmWeight * 0.09f - coolWeight * 0.07f).coerceIn(0f, 1f)
                val ng = (g + warmWeight * 0.02f + coolWeight * 0.01f).coerceIn(0f, 1f)
                val nb = (b - warmWeight * 0.08f + coolWeight * 0.09f).coerceIn(0f, 1f)
                sCurve(nr, 0.14f) toTriple sCurve(ng, 0.14f) toTripleEnd sCurve(nb, 0.12f)
            },
            buildLut("obsidian_noir", "Obsidian Noir", "Creative") { r, g, b ->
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
            buildLut("silver_halide", "Silver Halide", "Film") { r, g, b ->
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
            buildLut("cine_500t", "Cine 500T Emulsion", "Film") { r, g, b ->
                val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val nr = sCurve((r * 0.98f + 0.015f * (1f - l)).coerceIn(0f, 1f), 0.18f)
                val ng = sCurve((g * 1.01f + 0.012f * (1f - l)).coerceIn(0f, 1f), 0.17f)
                val nb = sCurve((b * 1.03f + 0.035f * (1f - l)).coerceIn(0f, 1f), 0.16f)
                Triple(nr, ng, nb)
            },
            buildLut("daylight_250d", "Daylight 250D", "Film") { r, g, b ->
                val nr = (0.02f + sCurve(r, 0.15f) * 0.99f).coerceIn(0f, 1f)
                val ng = (0.018f + sCurve(g, 0.15f) * 0.96f).coerceIn(0f, 1f)
                val nb = (0.015f + sCurve(b, 0.12f) * 0.91f).coerceIn(0f, 1f)
                Triple(nr, ng, nb)
            },
            buildLut("fine_50d", "Fine Grain 50D", "Film") { r, g, b ->
                val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val cr = (l + (r - l) * 1.15f).coerceIn(0f, 1f)
                val cg = (l + (g - l) * 1.12f).coerceIn(0f, 1f)
                val cb = (l + (b - l) * 1.10f).coerceIn(0f, 1f)
                Triple(sCurve(cr, 0.14f), sCurve(cg, 0.14f), sCurve(cb, 0.12f))
            },
            buildLut("morning_mist", "Morning Mist", "Film") { r, g, b ->
                val lift = 0.035f
                Triple(
                    (lift + r.pow(0.95f) * 0.94f).coerceIn(0f, 1f),
                    (lift + g.pow(0.95f) * 0.95f).coerceIn(0f, 1f),
                    (lift + b.pow(0.92f) * 0.96f).coerceIn(0f, 1f)
                )
            },
            buildLut("sunlit_copper", "Sunlit Copper", "Film") { r, g, b ->
                Triple(
                    (0.04f + sCurve(r, 0.10f) * 0.98f).coerceIn(0f, 1f),
                    (0.025f + sCurve(g, 0.10f) * 0.92f).coerceIn(0f, 1f),
                    (0.03f + sCurve(b, 0.08f) * 0.80f).coerceIn(0f, 1f)
                )
            },
            buildLut("nordic_slate", "Nordic Slate", "Creative") { r, g, b ->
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
            buildLut("velvet_portrait", "Velvet Portrait", "Creative") { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val softR = (r + 0.018f * (1f - r)).coerceIn(0f, 1f)
                val softG = (g + 0.008f * (1f - g)).coerceIn(0f, 1f)
                val softB = (b * 0.97f + 0.015f).coerceIn(0f, 1f)
                Triple(
                    (luma + (softR - luma) * 0.94f).coerceIn(0f, 1f),
                    (luma + (softG - luma) * 0.94f).coerceIn(0f, 1f),
                    (luma + (softB - luma) * 0.92f).coerceIn(0f, 1f)
                )
            },
            buildLut("print_2383_d65", "Print 2383 D65", "Print Stock") { r, g, b ->
                val nr = sCurve(r * 0.99f, 0.30f)
                val ng = sCurve(g * 1.00f, 0.29f)
                val nb = sCurve((b * 0.96f + 0.02f).coerceIn(0f, 1f), 0.27f)
                Triple(0.015f + nr * 0.97f, 0.015f + ng * 0.97f, 0.018f + nb * 0.95f)
            },
            buildLut("print_2393_cool", "Print 2393 Cold", "Print Stock") { r, g, b ->
                val nr = sCurve((r * 0.95f).coerceIn(0f, 1f), 0.28f)
                val ng = sCurve((g * 0.99f + 0.01f).coerceIn(0f, 1f), 0.28f)
                val nb = sCurve((b * 1.04f + 0.02f).coerceIn(0f, 1f), 0.26f)
                Triple(0.018f + nr * 0.96f, 0.018f + ng * 0.96f, 0.022f + nb * 0.96f)
            },
            buildLut("logc_to_709", "Log-C to Rec.709", "Log Transforms") { r, g, b ->
                Triple(logTo709Channel(r), logTo709Channel(g), logTo709Channel(b))
            },
            buildLut("cinelog_to_709", "Cine-Log to 709", "Log Transforms") { r, g, b ->
                val lr = logTo709Channel((r - 0.04f).coerceIn(0f, 1f))
                val lg = logTo709Channel((g - 0.04f).coerceIn(0f, 1f))
                val lb = logTo709Channel((b - 0.04f).coerceIn(0f, 1f))
                val luma = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
                Triple(
                    (luma + (lr - luma) * 1.15f).coerceIn(0f, 1f),
                    (luma + (lg - luma) * 1.15f).coerceIn(0f, 1f),
                    (luma + (lb - luma) * 1.15f).coerceIn(0f, 1f)
                )
            }
        )
    }

    private fun logTo709Channel(v: Float): Float {
        val lin = max(0f, (exp(((v - 0.386f) / 0.145f).toDouble()).toFloat() - 0.01f) * 0.18f)
        val tm = lin / (1f + lin * 0.85f)
        return tm.coerceIn(0f, 1f).pow(1f / 2.2f)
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
