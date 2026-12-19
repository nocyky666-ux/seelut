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

    @Test
    fun channelMixerMonochromeProducesEqualChannels() {
        val params = ColorGradeParams(
            channelMixer = ChannelMixerParams(redR = 0.3f, redG = 0.59f, redB = 0.11f, monochrome = true)
        )
        assertFalse(params.isIdentity())
        val out = FloatArray(3)
        NativeColorBridge.gradePixelKotlin(0.9f, 0.2f, 0.4f, params, params.buildCurveRgbaBytes(), null, out)
        assertTrue(abs(out[0] - out[1]) < 1e-4f)
        assertTrue(abs(out[1] - out[2]) < 1e-4f)
    }

    @Test
    fun dualLutStackAndCube64BakeProduceValidCube() {
        val lut1 = BuiltInLuts.all.first { it.id == "amber_tide" }
        val lut2 = BuiltInLuts.all.first { it.id == "tealer" }
        val params = ColorGradeParams(
            lutId = lut1.id,
            lutName = lut1.title,
            lutIntensity = 0.8f,
            lutStackEnabled = true,
            lut2Id = lut2.id,
            lut2Name = lut2.title,
            lut2Intensity = 0.5f,
            bleachBypass = BleachBypassParams(amount = 0.25f)
        )
        val baked64 = NativeColorBridge.bakeToLut3D(params, lut1, 64, "Test64", lut2)
        assertEquals(64, baked64.size)
        assertEquals(64 * 64 * 64 * 3, baked64.rgb.size)
        assertTrue(baked64.rgb.all { it in 0f..1f })
    }

    @Test
    fun drawMaskAndHslQualifierComputeValidWeights() {
        val drawLayer = MaskLayer(
            id = "d1",
            type = MaskShapeType.DRAW,
            drawStrokes = listOf(
                MaskStrokePoint(0.2f, 0.5f, radius = 0.08f, newStroke = true),
                MaskStrokePoint(0.8f, 0.5f, radius = 0.08f, newStroke = false)
            )
        )
        val map = NativeColorBridge.rasterizeDrawMaskAlpha(drawLayer, 64, 64)
        val centerAlpha = map[32 * 64 + 32]
        val cornerAlpha = map[0]
        assertTrue("Continuous capsule draw midpoint should be > 0.9, was $centerAlpha", centerAlpha > 0.9f)
        assertTrue("Draw corner weight should be < 0.05, was $cornerAlpha", cornerAlpha < 0.05f)

        val qualLayer = MaskLayer(
            id = "q1",
            type = MaskShapeType.QUALIFIER,
            qualifier = MaskQualifierParams(hueCenter = 0f, hueWidth = 0.16f, satMin = 0.2f)
        )
        val redW = NativeColorBridge.computeMaskLayerWeight(0.5f, 0.5f, 1f, 0.9f, 0.1f, 0.1f, qualLayer, null, 0, 0)
        val cyanW = NativeColorBridge.computeMaskLayerWeight(0.5f, 0.5f, 1f, 0.1f, 0.9f, 0.9f, qualLayer, null, 0, 0)
        assertTrue("Red pixel should match red qualifier, was $redW", redW > 0.7f)
        assertTrue("Cyan pixel should not match red qualifier, was $cyanW", cyanW < 0.1f)
    }

    @Test
    fun scopesComputerFromRgbaDistinguishesRedVsNeutral() {
        val w = 8
        val h = 8
        val redRgba = ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            redRgba[i * 4 + 0] = 240.toByte()
            redRgba[i * 4 + 1] = 20.toByte()
            redRgba[i * 4 + 2] = 20.toByte()
            redRgba[i * 4 + 3] = 255.toByte()
        }
        val redScopes = ScopesComputer.computeFromRgba(redRgba, w, h)
        assertTrue("High red histogram bin should peak", redScopes.histRed.slice(50..63).max() > 0.9f)
        assertTrue("High blue histogram bin should stay near 0", redScopes.histBlue.slice(50..63).max() < 0.05f)
        assertTrue("Vectorscope center should be quiet for pure saturated red", redScopes.vectorscope[24 * 48 + 24] < 0.1f)
    }
}
