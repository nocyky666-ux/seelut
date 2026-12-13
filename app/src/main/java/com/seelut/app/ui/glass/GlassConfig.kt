package com.seelut.app.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class GlassPreset(val label: String, val subtitle: String) {
    CLEAR("Clear", "iOS Clear"),
    FROSTED("Frosted", "Satin"),
    BLUR("Blur", "Soft"),
    CUSTOM("Custom", "Tersuai")
}

@Immutable
data class GlassConfig(
    val preset: GlassPreset = GlassPreset.CLEAR,
    /** 0f = solid opaque, 1f = 100% transparent */
    val transparency: Float = 0.92f,
    /** 0f..40f dp */
    val blurDp: Float = 2f,
    /** 0f..100f lens refraction strength */
    val refraction: Float = 70f,
    /** 0f..3f dp */
    val rimWidthDp: Float = 0.8f,
    /** 0f..1f rim highlight intensity */
    val rimShine: Float = 0.75f,
    /** 0f..1f chromatic dispersion */
    val chromaticDispersion: Float = 0.15f,
    val tintColorArgb: Int = 0xFFFFFFFF.toInt(),
    /** 0f..0.6f surface tint opacity */
    val tintStrength: Float = 0.08f,
    /** 0.5f..2.0f backdrop saturation */
    val backdropSaturation: Float = 1.25f,
    /** 4f..40f dp */
    val cornerRadiusDp: Float = 28f,
    /** 0f..0.6f shadow opacity */
    val shadowStrength: Float = 0.22f,
    /** 0.5f..1.5f animation speed multiplier */
    val animationSpeed: Float = 1.0f,
    /** 0.2f..1.0f spring damping/flexibility */
    val springFlexibility: Float = 0.6f
) {
    fun surfaceVeilAlpha(): Float {
        // Higher transparency means lower dark/tint veil over backdrop; Clear (92%) stays crystal clear with thin protective legibility scrim
        return ((1f - transparency) * 0.65f + tintStrength * 0.35f).coerceIn(0.03f, 0.88f)
    }

    fun tintColor(): Color = Color(tintColorArgb)

    fun effectiveForEnvironment(reduceMotion: Boolean, powerSaveMode: Boolean): GlassConfig {
        if (!reduceMotion && !powerSaveMode) return this
        return copy(
            refraction = if (powerSaveMode) (refraction * 0.35f) else refraction,
            blurDp = if (powerSaveMode) (blurDp * 0.5f) else blurDp,
            chromaticDispersion = if (powerSaveMode) 0f else chromaticDispersion,
            animationSpeed = if (reduceMotion) 1.5f else animationSpeed
        )
    }

    companion object {
        val Clear = GlassConfig(
            preset = GlassPreset.CLEAR,
            transparency = 0.92f,
            blurDp = 2f,
            refraction = 70f,
            rimWidthDp = 0.8f,
            rimShine = 0.78f,
            chromaticDispersion = 0.18f,
            tintColorArgb = 0xFFFFFFFF.toInt(),
            tintStrength = 0.06f,
            backdropSaturation = 1.25f,
            cornerRadiusDp = 28f,
            shadowStrength = 0.24f,
            animationSpeed = 1.0f,
            springFlexibility = 0.6f
        )

        val Frosted = GlassConfig(
            preset = GlassPreset.FROSTED,
            transparency = 0.55f,
            blurDp = 24f,
            refraction = 30f,
            rimWidthDp = 0.8f,
            rimShine = 0.60f,
            chromaticDispersion = 0.05f,
            tintColorArgb = 0xFF1E2024.toInt(),
            tintStrength = 0.28f,
            backdropSaturation = 1.35f,
            cornerRadiusDp = 28f,
            shadowStrength = 0.26f,
            animationSpeed = 1.0f,
            springFlexibility = 0.6f
        )

        val Blur = GlassConfig(
            preset = GlassPreset.BLUR,
            transparency = 0.65f,
            blurDp = 32f,
            refraction = 0f,
            rimWidthDp = 0.6f,
            rimShine = 0.42f,
            chromaticDispersion = 0f,
            tintColorArgb = 0xFF141518.toInt(),
            tintStrength = 0.24f,
            backdropSaturation = 1.15f,
            cornerRadiusDp = 28f,
            shadowStrength = 0.20f,
            animationSpeed = 1.0f,
            springFlexibility = 0.6f
        )

        fun fromPreset(preset: GlassPreset): GlassConfig = when (preset) {
            GlassPreset.CLEAR -> Clear
            GlassPreset.FROSTED -> Frosted
            GlassPreset.BLUR -> Blur
            GlassPreset.CUSTOM -> Clear.copy(preset = GlassPreset.CUSTOM)
        }
    }
}
