package com.seelut.app.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorMathAndCurveTest {

    @Test
    fun defaultParamsAreIdentity() {
        val params = ColorGradeParams()
        assertTrue(params.isIdentity())
        val curveBytes = params.buildCurveRgbaBytes()
        for (i in 0 until 256) {
            assertEquals(i, curveBytes[i * 4 + 0].toInt() and 0xFF)
            assertEquals(i, curveBytes[i * 4 + 1].toInt() and 0xFF)
            assertEquals(i, curveBytes[i * 4 + 2].toInt() and 0xFF)
            assertEquals(i, curveBytes[i * 4 + 3].toInt() and 0xFF)
        }
    }

    @Test
    fun monotoneCubicCurveNeverOvershootsOrInverts() {
        val sCurve = listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.25f, 0.15f),
            CurvePoint(0.75f, 0.85f),
            CurvePoint(1f, 1f)
        )
        val table = ColorGradeParams.evaluateMonotoneCurve256(sCurve)
        var prev = 0
        for (i in 0 until 256) {
            val v = table[i].toInt() and 0xFF
            assertTrue("Curve dipped below previous value at $i: $v < $prev", v >= prev)
            prev = v
        }
    }

    @Test
    fun hslRedBandShiftsRedWithoutChangingNeutralGray() {
        val hsl = MutableList(8) { HslBandAdjustment() }
        hsl[0] = HslBandAdjustment(hueShift = 0.5f, satShift = 0.25f, lumShift = 0f)
        val params = ColorGradeParams(hslBands = hsl)
        assertFalse(params.isIdentity())
        val curves = params.buildCurveRgbaBytes()

        val grayOut = FloatArray(3)
        NativeColorBridge.gradePixelKotlin(0.5f, 0.5f, 0.5f, params, curves, null, grayOut)
        assertTrue(abs(grayOut[0] - 0.5f) < 1e-4f)
        assertTrue(abs(grayOut[1] - 0.5f) < 1e-4f)
        assertTrue(abs(grayOut[2] - 0.5f) < 1e-4f)

        val redOut = FloatArray(3)
        NativeColorBridge.gradePixelKotlin(0.8f, 0.1f, 0.1f, params, curves, null, redOut)
        assertTrue("Expected positive hue shift on red to raise green channel", redOut[1] > 0.12f)
    }

    @Test
    fun ieeeHalfFloatConversionMatchesStandardConstants() {
        assertEquals(0x0000.toShort(), GlesColorRenderer.floatToHalfBits(0f))
        assertEquals(0x3C00.toShort(), GlesColorRenderer.floatToHalfBits(1f))
        assertEquals(0x3800.toShort(), GlesColorRenderer.floatToHalfBits(0.5f))
    }

    @Test
    fun colorWheelsModifyToneAndStayIdentityWhenZero() {
        val neutral = ColorGradeParams(
            liftWheel = ColorWheelValue(),
            gammaWheel = ColorWheelValue(),
            gainWheel = ColorWheelValue(),
            offsetWheel = ColorWheelValue()
        )
        assertTrue(neutral.isIdentity())

        val warmedGain = ColorGradeParams(
            gainWheel = ColorWheelValue(r = 0.4f, g = 0.0f, b = -0.3f, luma = 0f)
        )
        assertFalse(warmedGain.isIdentity())
        val out = FloatArray(3)
        NativeColorBridge.gradePixelKotlin(0.7f, 0.7f, 0.7f, warmedGain, warmedGain.buildCurveRgbaBytes(), null, out)
        assertTrue("Expected positive red gain to boost red over blue", out[0] > out[2] + 0.15f)
    }

    @Test
    fun circularAndInvertedMaskWeightsRespectBounds() {
        val circleMask = MaskParams(
            type = MaskShapeType.CIRCLE,
            centerX = 0.5f,
            centerY = 0.5f,
            radiusX = 0.3f,
            radiusY = 0.3f,
            feather = 0.1f,
            invert = false
        )
        val centerWeight = NativeColorBridge.computeMaskWeight(0.5f, 0.5f, 16f / 9f, circleMask)
        val cornerWeight = NativeColorBridge.computeMaskWeight(0.02f, 0.02f, 16f / 9f, circleMask)
        assertTrue("Center weight should be ~1.0, was $centerWeight", centerWeight > 0.98f)
        assertTrue("Corner weight should be ~0.0, was $cornerWeight", cornerWeight < 0.02f)

        val inverted = circleMask.copy(invert = true)
        val invCenter = NativeColorBridge.computeMaskWeight(0.5f, 0.5f, 16f / 9f, inverted)
        val invCorner = NativeColorBridge.computeMaskWeight(0.02f, 0.02f, 16f / 9f, inverted)
        assertTrue("Inverted center should be ~0.0", invCenter < 0.02f)
        assertTrue("Inverted corner should be ~1.0", invCorner > 0.98f)
    }
}
