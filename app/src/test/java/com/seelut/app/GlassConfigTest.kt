package com.seelut.app.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassConfigTest {

    @Test
    fun clearPresetMatchesSpecificationDefaults() {
        val clear = GlassConfig.Clear
        assertEquals(GlassPreset.CLEAR, clear.preset)
        assertEquals(0.92f, clear.transparency, 1e-4f)
        assertEquals(2f, clear.blurDp, 1e-4f)
        assertEquals(70f, clear.refraction, 1e-4f)
    }

    @Test
    fun frostedAndBlurPresetsMatchSpecification() {
        val frosted = GlassConfig.fromPreset(GlassPreset.FROSTED)
        assertEquals(0.55f, frosted.transparency, 1e-4f)
        assertEquals(24f, frosted.blurDp, 1e-4f)
        assertEquals(30f, frosted.refraction, 1e-4f)

        val blur = GlassConfig.fromPreset(GlassPreset.BLUR)
        assertEquals(0.65f, blur.transparency, 1e-4f)
        assertEquals(32f, blur.blurDp, 1e-4f)
        assertEquals(0f, blur.refraction, 1e-4f)
    }

    @Test
    fun powerSaveDegradesRefractionAndBlurAutomatically() {
        val adapted = GlassConfig.Clear.effectiveForEnvironment(reduceMotion = true, powerSaveMode = true)
        assertTrue(adapted.refraction < GlassConfig.Clear.refraction)
        assertTrue(adapted.blurDp < GlassConfig.Clear.blurDp)
        assertEquals(0f, adapted.chromaticDispersion, 1e-4f)
    }
}
