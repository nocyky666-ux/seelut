package com.seelut.app.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class LutIdentityAndAccuracyTest {

    @Test
    fun identityLutDoesNotAlterPixelsMoreThanOneLevel() {
        val identity = LutParser.createIdentity(size = 33)
        val params = ColorGradeParams(lutId = identity.id, lutName = identity.title, lutIntensity = 1f)
        val curves = params.buildCurveRgbaBytes()
        val out = FloatArray(3)
        var maxDelta = 0

        for (r in 0..255 step 5) {
            for (g in 0..255 step 5) {
                for (b in 0..255 step 5) {
                    NativeColorBridge.gradePixelKotlin(
                        r / 255f,
                        g / 255f,
                        b / 255f,
                        params,
                        curves,
                        identity,
                        out
                    )
                    val dr = abs((out[0] * 255f).roundToInt() - r)
                    val dg = abs((out[1] * 255f).roundToInt() - g)
                    val db = abs((out[2] * 255f).roundToInt() - b)
                    maxDelta = maxOf(maxDelta, dr, dg, db)
                }
            }
        }
        assertTrue("Identity LUT max 8-bit delta was $maxDelta (must be <= 1)", maxDelta <= 1)
    }

    @Test
    fun cubeRoundTripPreservesLutValues() {
        val original = BuiltInLuts.all.first { it.id == "amber_tide" }
        val exported = LutParser.exportCube(original)
        val reparsed = LutParser.parseCube(exported, "Amber Tide")

        assertEquals(original.size, reparsed.size)
        assertEquals(original.rgb.size, reparsed.rgb.size)
        for (i in original.rgb.indices) {
            assertTrue(abs(original.rgb[i] - reparsed.rgb[i]) < 1e-4f)
        }
    }

    @Test
    fun parse3dl12BitTableNormalizesCorrectly() {
        val sb = StringBuilder("0 4095\n")
        for (r in 0..1) {
            for (g in 0..1) {
                for (b in 0..1) {
                    sb.append("${r * 4095} ${g * 4095} ${b * 4095}\n")
                }
            }
        }
        val lut = LutParser.parse3dl(sb.toString(), "Test3DL")
        assertEquals(2, lut.size)
        val sample = NativeColorBridge.sampleLut3D(lut, 1f, 0f, 1f)
        assertTrue(abs(sample[0] - 1f) < 1e-4f)
        assertTrue(abs(sample[1] - 0f) < 1e-4f)
        assertTrue(abs(sample[2] - 1f) < 1e-4f)
    }

    @Test
    fun parse3dlThreePointMeshHeaderNormalizesCorrectly() {
        val sb = StringBuilder("0 2048 4095\n")
        val vals = intArrayOf(0, 2048, 4095)
        for (r in 0..2) {
            for (g in 0..2) {
                for (b in 0..2) {
                    sb.append("${vals[r]} ${vals[g]} ${vals[b]}\n")
                }
            }
        }
        val lut = LutParser.parse3dl(sb.toString(), "Test3DL3")
        assertEquals(3, lut.size)
        val mid = NativeColorBridge.sampleLut3D(lut, 0.5f, 0.5f, 0.5f)
        assertTrue(abs(mid[0] - 2048f / 4095f) < 1e-3f)
        assertTrue(abs(mid[1] - 2048f / 4095f) < 1e-3f)
        assertTrue(abs(mid[2] - 2048f / 4095f) < 1e-3f)
    }

    @Test
    fun parseHaldPngLevel4Produces16CubeIdentity() {
        val level = 4
        val dim = level * level * level // 64
        val cubeSize = level * level // 16
        val pixels = IntArray(dim * dim)
        for (b in 0 until cubeSize) {
            for (g in 0 until cubeSize) {
                for (r in 0 until cubeSize) {
                    val idx = r + cubeSize * g + cubeSize * cubeSize * b
                    val ir = (r * 255f / (cubeSize - 1)).roundToInt()
                    val ig = (g * 255f / (cubeSize - 1)).roundToInt()
                    val ib = (b * 255f / (cubeSize - 1)).roundToInt()
                    pixels[idx] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
                }
            }
        }
        val lut = LutParser.parseHaldPng(pixels, dim, dim, "HaldIdentity")
        assertEquals(16, lut.size)
        val sample = NativeColorBridge.sampleLut3D(lut, 0.5f, 0.25f, 0.75f)
        assertTrue(abs(sample[0] - 0.5f) <= 1f / 255f + 1e-4f)
        assertTrue(abs(sample[1] - 0.25f) <= 1f / 255f + 1e-4f)
        assertTrue(abs(sample[2] - 0.75f) <= 1f / 255f + 1e-4f)
    }

    @Test
    fun bakeToLut3DReflectsExposureChange() {
        val params = ColorGradeParams(exposure = 1.0f)
        val baked = NativeColorBridge.bakeToLut3D(params, null, outSize = 17, title = "PlusOneEV")
        assertEquals(17, baked.size)
        val mid = NativeColorBridge.sampleLut3D(baked, 0.25f, 0.25f, 0.25f)
        assertTrue("Expected brighter output after +1 EV", mid[0] > 0.30f)
    }
}
