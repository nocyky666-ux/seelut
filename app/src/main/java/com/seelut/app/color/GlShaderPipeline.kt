package com.seelut.app.color

import android.content.Context
import android.opengl.GLES30
import com.seelut.app.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared OpenGL ES 3.0 shader compiler & uniform binder used identically by:
 * - GlesColorRenderer (offline FBO export & still frames via sampler2D)
 * - GlMediaStageController (zero-copy TextureView stage via sampler2D photo OR samplerExternalOES video)
 */
internal class GlPipelineProgram(val program: Int) {
    private val uSourceTex = GLES30.glGetUniformLocation(program, "uSourceTex")
    private val uCurveTex = GLES30.glGetUniformLocation(program, "uCurveTex")
    private val uLutTex = GLES30.glGetUniformLocation(program, "uLutTex")
    private val uLut2Tex = GLES30.glGetUniformLocation(program, "uLut2Tex")
    private val uDrawMaskTex = GLES30.glGetUniformLocation(program, "uDrawMaskTex")
    private val uTexMatrix = GLES30.glGetUniformLocation(program, "uTexMatrix")
    private val uTexelSize = GLES30.glGetUniformLocation(program, "uTexelSize")
    private val uTimeSec = GLES30.glGetUniformLocation(program, "uTimeSec")

    private val uExposure = GLES30.glGetUniformLocation(program, "uExposure")
    private val uBrightness = GLES30.glGetUniformLocation(program, "uBrightness")
    private val uContrast = GLES30.glGetUniformLocation(program, "uContrast")
    private val uHighlights = GLES30.glGetUniformLocation(program, "uHighlights")
    private val uShadows = GLES30.glGetUniformLocation(program, "uShadows")
    private val uWhites = GLES30.glGetUniformLocation(program, "uWhites")
    private val uBlacks = GLES30.glGetUniformLocation(program, "uBlacks")
    private val uTemperature = GLES30.glGetUniformLocation(program, "uTemperature")
    private val uTint = GLES30.glGetUniformLocation(program, "uTint")
    private val uSaturation = GLES30.glGetUniformLocation(program, "uSaturation")
    private val uVibrance = GLES30.glGetUniformLocation(program, "uVibrance")
    private val uFade = GLES30.glGetUniformLocation(program, "uFade")

    private val uWheelLift = GLES30.glGetUniformLocation(program, "uWheelLift")
    private val uWheelGamma = GLES30.glGetUniformLocation(program, "uWheelGamma")
    private val uWheelGain = GLES30.glGetUniformLocation(program, "uWheelGain")
    private val uWheelOffset = GLES30.glGetUniformLocation(program, "uWheelOffset")
    private val uLumMix = GLES30.glGetUniformLocation(program, "uLumMix")
    private val uHasWheels = GLES30.glGetUniformLocation(program, "uHasWheels")

    private val uHasLut = GLES30.glGetUniformLocation(program, "uHasLut")
    private val uLutSize = GLES30.glGetUniformLocation(program, "uLutSize")
    private val uLutIntensity = GLES30.glGetUniformLocation(program, "uLutIntensity")
    private val uHasLut2 = GLES30.glGetUniformLocation(program, "uHasLut2")
    private val uLut2Size = GLES30.glGetUniformLocation(program, "uLut2Size")
    private val uLut2Intensity = GLES30.glGetUniformLocation(program, "uLut2Intensity")

    private val uSplitPos = GLES30.glGetUniformLocation(program, "uSplitPos")
    private val uSplitAxis = GLES30.glGetUniformLocation(program, "uSplitAxis")
    private val uAlphaMode = GLES30.glGetUniformLocation(program, "uAlphaMode")
    private val uHslShifts = GLES30.glGetUniformLocation(program, "uHslShifts")
    private val uExtra = GLES30.glGetUniformLocation(program, "uExtra")
    private val uEffects = GLES30.glGetUniformLocation(program, "uEffects")
    private val uCrop = GLES30.glGetUniformLocation(program, "uCrop")

    private val uMaskCount = GLES30.glGetUniformLocation(program, "uMaskCount")
    private val uMaskOverlay = GLES30.glGetUniformLocation(program, "uMaskOverlay")
    private val uMaskMeta = GLES30.glGetUniformLocation(program, "uMaskMeta")
    private val uMaskGeo = GLES30.glGetUniformLocation(program, "uMaskGeo")
    private val uMaskAngle = GLES30.glGetUniformLocation(program, "uMaskAngle")
    private val uMaskQual = GLES30.glGetUniformLocation(program, "uMaskQual")
    private val uMaskQual2 = GLES30.glGetUniformLocation(program, "uMaskQual2")
    private val uMaskLocalA = GLES30.glGetUniformLocation(program, "uMaskLocalA")
    private val uMaskLocalB = GLES30.glGetUniformLocation(program, "uMaskLocalB")
    private val uMaskLocalC = GLES30.glGetUniformLocation(program, "uMaskLocalC")

    fun bindUniforms(
        width: Int,
        height: Int,
        texMatrix: FloatArray,
        params: ColorGradeParams,
        lut: Lut3D?,
        lut2: Lut3D?,
        splitPos: Float,
        splitAxis: Int,
        includeMaskOverlay: Boolean,
        timeSec: Float,
        alphaMode: Int = 0
    ) {
        GLES30.glUniform1i(uSourceTex, 0)
        GLES30.glUniform1i(uCurveTex, 1)
        GLES30.glUniform1i(uLutTex, 2)
        GLES30.glUniform1i(uLut2Tex, 3)
        GLES30.glUniform1i(uDrawMaskTex, 4)

        GLES30.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
        GLES30.glUniform2f(uTexelSize, 1f / width.coerceAtLeast(1), 1f / height.coerceAtLeast(1))
        GLES30.glUniform1f(uTimeSec, timeSec)

        GLES30.glUniform1f(uExposure, params.exposure)
        GLES30.glUniform1f(uBrightness, params.brightness)
        GLES30.glUniform1f(uContrast, params.contrast)
        GLES30.glUniform1f(uHighlights, params.highlights)
        GLES30.glUniform1f(uShadows, params.shadows)
        GLES30.glUniform1f(uWhites, params.whites)
        GLES30.glUniform1f(uBlacks, params.blacks)
        GLES30.glUniform1f(uTemperature, params.temperature)
        GLES30.glUniform1f(uTint, params.tint)
        GLES30.glUniform1f(uSaturation, params.saturation)
        GLES30.glUniform1f(uVibrance, params.vibrance)
        GLES30.glUniform1f(uFade, params.fade)

        GLES30.glUniform1i(uHasWheels, if (params.hasActiveWheels()) 1 else 0)
        GLES30.glUniform4f(uWheelLift, params.liftWheel.r, params.liftWheel.g, params.liftWheel.b, params.liftWheel.luma)
        GLES30.glUniform4f(uWheelGamma, params.gammaWheel.r, params.gammaWheel.g, params.gammaWheel.b, params.gammaWheel.luma)
        GLES30.glUniform4f(uWheelGain, params.gainWheel.r, params.gainWheel.g, params.gainWheel.b, params.gainWheel.luma)
        GLES30.glUniform4f(uWheelOffset, params.offsetWheel.r, params.offsetWheel.g, params.offsetWheel.b, params.offsetWheel.luma)
        GLES30.glUniform1f(uLumMix, params.lumMix)

        val hasLut = lut != null && lut.size >= 2 && params.lutIntensity > 0f
        GLES30.glUniform1i(uHasLut, if (hasLut) 1 else 0)
        GLES30.glUniform1i(uLutSize, lut?.size ?: 0)
        GLES30.glUniform1f(uLutIntensity, params.lutIntensity)

        val activeLut2 = if (params.lutStackEnabled) lut2 else null
        val hasLut2 = activeLut2 != null && activeLut2.size >= 2 && params.lut2Intensity > 0f
        GLES30.glUniform1i(uHasLut2, if (hasLut2) 1 else 0)
        GLES30.glUniform1i(uLut2Size, activeLut2?.size ?: 0)
        GLES30.glUniform1f(uLut2Intensity, params.lut2Intensity)

        GLES30.glUniform1f(uSplitPos, splitPos)
        GLES30.glUniform1i(uSplitAxis, splitAxis)
        GLES30.glUniform1i(uAlphaMode, alphaMode)

        GLES30.glUniform3fv(uHslShifts, 8, params.toHslFloatArray(), 0)
        GLES30.glUniform1fv(uExtra, 130, params.toExtraFloatArray(), 0)
        GLES30.glUniform1fv(uEffects, 28, GlShaderHelpers.buildEffectsArray(params), 0)
        GLES30.glUniform1fv(uCrop, 8, GlShaderHelpers.buildCropArray(params.crop), 0)

        val layers = params.effectiveMaskLayers().take(4)
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        GLES30.glUniform1i(uMaskCount, layers.size)
        GLES30.glUniform1i(uMaskOverlay, if (includeMaskOverlay && params.mask.showOverlay && layers.isNotEmpty()) 1 else 0)
        if (layers.isNotEmpty()) {
            val meta = FloatArray(16)
            val geo = FloatArray(16)
            val angle = FloatArray(16)
            val qual = FloatArray(16)
            val qual2 = FloatArray(16)
            val locA = FloatArray(16)
            val locB = FloatArray(16)
            val locC = FloatArray(16)
            layers.forEachIndexed { idx, l ->
                val b = idx * 4
                meta[b + 0] = l.type.id.toFloat()
                meta[b + 1] = l.feather
                meta[b + 2] = if (l.invert) 1f else 0f
                meta[b + 3] = l.opacity
                geo[b + 0] = l.centerX
                geo[b + 1] = l.centerY
                geo[b + 2] = l.radiusX
                geo[b + 3] = l.radiusY
                angle[b + 0] = Math.toRadians(l.angleDeg.toDouble()).toFloat()
                angle[b + 1] = aspect
                qual[b + 0] = l.qualifier.hueCenter
                qual[b + 1] = l.qualifier.hueWidth
                qual[b + 2] = l.qualifier.satMin
                qual[b + 3] = l.qualifier.satMax
                qual2[b + 0] = l.qualifier.lumMin
                qual2[b + 1] = l.qualifier.lumMax
                qual2[b + 2] = l.qualifier.softness
                val g = l.localGrade
                locA[b + 0] = g.exposure; locA[b + 1] = g.contrast; locA[b + 2] = g.highlights; locA[b + 3] = g.shadows
                locB[b + 0] = g.temperature; locB[b + 1] = g.tint; locB[b + 2] = g.saturation
                locB[b + 3] = if (!g.isIdentity()) 1f else 0f
                locC[b + 0] = g.wheelR; locC[b + 1] = g.wheelG; locC[b + 2] = g.wheelB
            }
            GLES30.glUniform4fv(uMaskMeta, 4, meta, 0)
            GLES30.glUniform4fv(uMaskGeo, 4, geo, 0)
            GLES30.glUniform4fv(uMaskAngle, 4, angle, 0)
            GLES30.glUniform4fv(uMaskQual, 4, qual, 0)
            GLES30.glUniform4fv(uMaskQual2, 4, qual2, 0)
            GLES30.glUniform4fv(uMaskLocalA, 4, locA, 0)
            GLES30.glUniform4fv(uMaskLocalB, 4, locB, 0)
            GLES30.glUniform4fv(uMaskLocalC, 4, locC, 0)
        }
    }
}

internal object GlShaderHelpers {

    val IDENTITY_MATRIX = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    val FLIP_Y_MATRIX = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 1f, 0f, 1f
    )

    const val STAGE_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aStageUv;
out vec2 vStageUv;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vStageUv = aStageUv;
}
"""

    fun buildProgram(context: Context, useOesVideo: Boolean): GlPipelineProgram {
        val rawFrag = context.resources.openRawResource(R.raw.color_pipeline).bufferedReader().use { it.readText() }
        val headersToTry = if (useOesVideo) {
            listOf(
                "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\n#define USE_OES_VIDEO 1\n",
                "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : enable\n#extension GL_OES_EGL_image_external : enable\n#define USE_OES_VIDEO 1\n"
            )
        } else {
            listOf("#version 300 es\n")
        }
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, STAGE_VERTEX_SHADER)
        var lastError: Throwable? = null
        for (header in headersToTry) {
            val attempt = runCatching {
                val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, header + rawFrag)
                val program = GLES30.glCreateProgram()
                GLES30.glAttachShader(program, vs)
                GLES30.glAttachShader(program, fs)
                GLES30.glLinkProgram(program)
                val linkStatus = IntArray(1)
                GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
                GLES30.glDeleteShader(fs)
                if (linkStatus[0] == 0) {
                    val log = GLES30.glGetProgramInfoLog(program)
                    GLES30.glDeleteProgram(program)
                    throw IllegalStateException("Program link error (oes=$useOesVideo): $log")
                }
                GlPipelineProgram(program)
            }
            if (attempt.isSuccess) {
                GLES30.glDeleteShader(vs)
                return attempt.getOrThrow()
            }
            lastError = attempt.exceptionOrNull()
        }
        GLES30.glDeleteShader(vs)
        throw lastError ?: IllegalStateException("Shader build failed")
    }

    fun buildRawProgram(context: Context, rawResId: Int): Int {
        val fragSrc = context.resources.openRawResource(rawResId).bufferedReader().use { it.readText() }
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, STAGE_VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw IllegalStateException("Raw shader link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("Shader compile failed: $log")
        }
        return shader
    }

    fun buildEffectsArray(p: ColorGradeParams): FloatArray {
        val e = p.effects
        val fl = p.filmLook
        val s8 = p.super8
        val soft = max(e.diffusionAmount, s8.amount * s8.softness * 0.45f)
        val grainAmt = max(e.grainAmount, fl.blend * fl.textureGrain * 0.75f)
        val halAmt = max(e.halationAmount, fl.blend * fl.textureHalation * 0.75f)
        val weaveAmt = max(e.gateWeaveAmount, max(fl.blend * fl.textureWeave * 0.75f, if (s8.amount > 0f) 0.18f else 0f))
        val frameMode = if (e.cinematicFrameMode != 0) e.cinematicFrameMode else if (s8.frameEnabled) 3 else 0
        return floatArrayOf(
            grainAmt, e.grainSize, e.grainRoughness,
            halAmt, e.halationThreshold, e.halationSpread, e.halationWarmth,
            soft, e.diffusionRadius,
            e.bloomIntensity, e.bloomThreshold, e.bloomRadius, e.bloomWarmth,
            weaveAmt, e.gateWeaveFreq,
            frameMode.toFloat(), e.cinematicBorderPx,
            e.crtAmount, e.crtScanlines, e.crtCurvature,
            e.chromaticAberration,
            e.lensDistortion,
            e.vignetteAmount, e.vignetteMidpoint, e.vignetteFeather,
            p.details.sharpen, p.details.clarity, p.details.noiseReduction
        )
    }

    fun buildCropArray(c: CropTransformParams): FloatArray = floatArrayOf(
        c.left.coerceIn(0f, 0.95f),
        c.top.coerceIn(0f, 0.95f),
        c.right.coerceIn(0.05f, 1f),
        c.bottom.coerceIn(0.05f, 1f),
        Math.toRadians(c.straightenDeg.toDouble()).toFloat(),
        ((c.rotate90Count % 4 + 4) % 4).toFloat(),
        if (c.flipH) 1f else 0f,
        if (c.flipV) 1f else 0f
    )

    fun uploadLut3DTexture(texId: Int, lut: Lut3D) {
        val n = lut.size
        val count = n * n * n
        val halfBuf = ByteBuffer.allocateDirect(count * 4 * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        val oneHalf = GlesColorRenderer.floatToHalfBits(1f)
        for (i in 0 until count) {
            val base = i * 3
            halfBuf.put(GlesColorRenderer.floatToHalfBits(lut.rgb[base + 0]))
            halfBuf.put(GlesColorRenderer.floatToHalfBits(lut.rgb[base + 1]))
            halfBuf.put(GlesColorRenderer.floatToHalfBits(lut.rgb[base + 2]))
            halfBuf.put(oneHalf)
        }
        halfBuf.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, texId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F,
            n, n, n, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, halfBuf
        )
    }

    fun uploadCurveTexture(texId: Int, bytes: ByteArray) {
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        buf.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        val rows = if (bytes.size >= 256 * 8) 2 else 1
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            256, rows, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )
    }

    fun uploadDrawMaskTexture(texId: Int, layer: MaskLayer?) {
        val size = 256
        val rgba = NativeColorBridge.rasterizeDrawMaskRgba(layer, size, size)
        val buf = ByteBuffer.allocateDirect(rgba.size).order(ByteOrder.nativeOrder()).put(rgba)
        buf.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            size, size, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )
    }

    fun configureStandard2DTex(texId: Int) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    fun configureStandard3DLutTex(texId: Int) {
        val dummyHalf = ShortArray(2 * 2 * 2 * 4).apply { fill(GlesColorRenderer.floatToHalfBits(1f)) }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F,
            2, 2, 2, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, ShortBuffer.wrap(dummyHalf)
        )
    }
}
