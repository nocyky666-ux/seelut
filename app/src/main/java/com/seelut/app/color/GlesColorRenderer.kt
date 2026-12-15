package com.seelut.app.color

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import com.seelut.app.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Single OpenGL ES 3.0 shader renderer used identically for interactive preview and full-res export.
 */
class GlesColorRenderer(private val context: Context) {

    private val glExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SeeLut-GLES").apply { isDaemon = true }
    }

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var glReady = false
    private var glFailed = false

    private var program = 0
    private var vao = 0
    private var vbo = 0
    private var sourceTex = 0
    private var curveTex = 0
    private var lutTex = 0
    private var lut2Tex = 0
    private var drawMaskTex = 0
    private var fbo = 0
    private var fboTex = 0

    private var fboWidth = 0
    private var fboHeight = 0
    private var cachedSourceKey: Int = 0
    private var cachedSourceWidth = 0
    private var cachedSourceHeight = 0
    private var cachedLutKey: String? = null
    private var cachedLutSize = 0
    private var cachedLut2Key: String? = null
    private var cachedLut2Size = 0
    private var cachedCurveBytes: ByteArray? = null
    private var cachedDrawSig: Int = -1

    private var readbackBuffer: ByteBuffer? = null

    private var uSourceTex = -1
    private var uCurveTex = -1
    private var uLutTex = -1
    private var uLut2Tex = -1
    private var uDrawMaskTex = -1
    private var uTexelSize = -1
    private var uTimeSec = -1
    private var uExposure = -1
    private var uBrightness = -1
    private var uContrast = -1
    private var uHighlights = -1
    private var uShadows = -1
    private var uWhites = -1
    private var uBlacks = -1
    private var uTemperature = -1
    private var uTint = -1
    private var uSaturation = -1
    private var uVibrance = -1
    private var uFade = -1
    private var uWheelLift = -1
    private var uWheelGamma = -1
    private var uWheelGain = -1
    private var uWheelOffset = -1
    private var uLumMix = -1
    private var uHasWheels = -1
    private var uHasLut = -1
    private var uLutSize = -1
    private var uLutIntensity = -1
    private var uHasLut2 = -1
    private var uLut2Size = -1
    private var uLut2Intensity = -1
    private var uSplitPos = -1
    private var uSplitAxis = -1
    private var uHslShifts = -1
    private var uExtra = -1
    private var uEffects = -1
    private var uCrop = -1
    private var uMaskCount = -1
    private var uMaskOverlay = -1
    private var uMaskMeta = -1
    private var uMaskGeo = -1
    private var uMaskAngle = -1
    private var uMaskQual = -1
    private var uMaskQual2 = -1
    private var uMaskLocalA = -1
    private var uMaskLocalB = -1
    private var uMaskLocalC = -1

    fun renderSync(
        source: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        splitBeforeX: Float = -1f,
        includeMaskOverlay: Boolean = false,
        lut2: Lut3D? = null,
        splitAxis: Int = 0,
        timeSec: Float = 0f
    ): Bitmap {
        val rgbaSource = if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }
        if (glExecutor.isShutdown) return rgbaSource
        return try {
            glExecutor.submit(Callable {
                renderOnGlThread(
                    rgbaSource, params, lut, splitBeforeX, includeMaskOverlay, lut2, splitAxis, timeSec
                )
            }).get()
        } catch (_: RejectedExecutionException) {
            rgbaSource
        } catch (_: Throwable) {
            fallbackCpuRender(rgbaSource, params, lut, splitBeforeX, includeMaskOverlay, lut2, splitAxis)
        }
    }

    private fun renderOnGlThread(
        source: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        splitPos: Float,
        includeMaskOverlay: Boolean,
        lut2: Lut3D?,
        splitAxis: Int,
        timeSec: Float
    ): Bitmap {
        ensureGlInitialized()
        if (glFailed) {
            return fallbackCpuRender(source, params, lut, splitPos, includeMaskOverlay, lut2, splitAxis)
        }

        return try {
            val w = source.width
            val h = source.height
            ensureSourceTexture(source)
            ensureFboSize(w, h)
            ensureCurveTexture(params.buildCurveRgbaBytes())
            ensureLutTexture(lut, isSecondary = false)
            val activeLut2 = if (params.lutStackEnabled) lut2 else null
            ensureLutTexture(activeLut2, isSecondary = true)
            val layers = params.effectiveMaskLayers().take(4)
            ensureDrawMaskTexture(layers.firstOrNull { it.type == MaskShapeType.DRAW })

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glViewport(0, 0, w, h)
            GLES30.glUseProgram(program)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
            GLES30.glUniform1i(uSourceTex, 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
            GLES30.glUniform1i(uCurveTex, 1)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
            GLES30.glUniform1i(uLutTex, 2)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut2Tex)
            GLES30.glUniform1i(uLut2Tex, 3)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawMaskTex)
            GLES30.glUniform1i(uDrawMaskTex, 4)

            GLES30.glUniform2f(uTexelSize, 1f / w.coerceAtLeast(1), 1f / h.coerceAtLeast(1))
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

            val hasLut2 = activeLut2 != null && activeLut2.size >= 2 && params.lut2Intensity > 0f
            GLES30.glUniform1i(uHasLut2, if (hasLut2) 1 else 0)
            GLES30.glUniform1i(uLut2Size, activeLut2?.size ?: 0)
            GLES30.glUniform1f(uLut2Intensity, params.lut2Intensity)

            GLES30.glUniform1f(uSplitPos, splitPos)
            GLES30.glUniform1i(uSplitAxis, splitAxis)

            GLES30.glUniform3fv(uHslShifts, 8, params.toHslFloatArray(), 0)
            GLES30.glUniform1fv(uExtra, 130, params.toExtraFloatArray(), 0)
            GLES30.glUniform1fv(uEffects, 28, buildEffectsArray(params), 0)
            GLES30.glUniform1fv(uCrop, 8, buildCropArray(params.crop), 0)

            uploadMaskUniforms(layers, w.toFloat() / h.coerceAtLeast(1).toFloat(), includeMaskOverlay && params.mask.showOverlay)

            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindVertexArray(0)

            val neededBytes = w * h * 4
            var buf = readbackBuffer
            if (buf == null || buf.capacity() < neededBytes) {
                buf = ByteBuffer.allocateDirect(neededBytes).order(ByteOrder.nativeOrder())
                readbackBuffer = buf
            }
            buf.rewind()
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

            buf.rewind()
            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            result.copyPixelsFromBuffer(buf)
            result
        } catch (_: Throwable) {
            glFailed = true
            fallbackCpuRender(source, params, lut, splitPos, includeMaskOverlay, lut2, splitAxis)
        }
    }

    private fun buildEffectsArray(p: ColorGradeParams): FloatArray {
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

    private fun buildCropArray(c: CropTransformParams): FloatArray = floatArrayOf(
        c.left.coerceIn(0f, 0.95f),
        c.top.coerceIn(0f, 0.95f),
        c.right.coerceIn(0.05f, 1f),
        c.bottom.coerceIn(0.05f, 1f),
        Math.toRadians(c.straightenDeg.toDouble()).toFloat(),
        ((c.rotate90Count % 4 + 4) % 4).toFloat(),
        if (c.flipH) 1f else 0f,
        if (c.flipV) 1f else 0f
    )

    private fun uploadMaskUniforms(layers: List<MaskLayer>, aspect: Float, showOverlay: Boolean) {
        GLES30.glUniform1i(uMaskCount, layers.size)
        GLES30.glUniform1i(uMaskOverlay, if (showOverlay && layers.isNotEmpty()) 1 else 0)
        if (layers.isEmpty()) return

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
            locA[b + 0] = g.exposure
            locA[b + 1] = g.contrast
            locA[b + 2] = g.highlights
            locA[b + 3] = g.shadows

            locB[b + 0] = g.temperature
            locB[b + 1] = g.tint
            locB[b + 2] = g.saturation
            locB[b + 3] = if (!g.isIdentity()) 1f else 0f

            locC[b + 0] = g.wheelR
            locC[b + 1] = g.wheelG
            locC[b + 2] = g.wheelB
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

    private fun fallbackCpuRender(
        source: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        splitPos: Float,
        includeMaskOverlay: Boolean,
        lut2: Lut3D?,
        splitAxis: Int
    ): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        NativeColorBridge.gradeBitmap(source, out, params, lut, lut2, includeMaskOverlay)
        if (splitPos in 0f..1f) {
            applySplitBeforeCpu(source, out, splitPos, splitAxis)
        }
        return out
    }

    private fun applySplitBeforeCpu(orig: Bitmap, graded: Bitmap, splitPos: Float, splitAxis: Int) {
        if (splitAxis == 0) {
            val splitCol = (orig.width * splitPos).toInt().coerceIn(0, orig.width)
            if (splitCol <= 0) return
            val row = IntArray(splitCol)
            for (y in 0 until orig.height) {
                orig.getPixels(row, 0, splitCol, 0, y, splitCol, 1)
                graded.setPixels(row, 0, splitCol, 0, y, splitCol, 1)
            }
        } else {
            val splitRow = (orig.height * splitPos).toInt().coerceIn(0, orig.height)
            if (splitRow <= 0) return
            val row = IntArray(orig.width)
            for (y in 0 until splitRow) {
                orig.getPixels(row, 0, orig.width, 0, y, orig.width, 1)
                graded.setPixels(row, 0, orig.width, 0, y, orig.width, 1)
            }
        }
    }

    private fun ensureGlInitialized() {
        if (glReady || glFailed) return
        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("No EGL display")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw IllegalStateException("eglInitialize failed")
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                throw IllegalStateException("eglChooseConfig failed")
            }
            val config = configs[0]!!

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("eglCreateContext failed")

            val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, config, pbufferAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("eglCreatePbufferSurface failed")

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw IllegalStateException("eglMakeCurrent failed")
            }

            val fragSrc = context.resources.openRawResource(R.raw.color_pipeline).bufferedReader().use { it.readText() }
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
            program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vs)
            GLES30.glAttachShader(program, fs)
            GLES30.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                throw IllegalStateException("Program link error: $log")
            }
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)

            lookupUniforms()
            createQuadBuffers()
            createTexturesAndFbo()
            glReady = true
        } catch (_: Throwable) {
            glFailed = true
        }
    }

    private fun lookupUniforms() {
        uSourceTex = GLES30.glGetUniformLocation(program, "uSourceTex")
        uCurveTex = GLES30.glGetUniformLocation(program, "uCurveTex")
        uLutTex = GLES30.glGetUniformLocation(program, "uLutTex")
        uLut2Tex = GLES30.glGetUniformLocation(program, "uLut2Tex")
        uDrawMaskTex = GLES30.glGetUniformLocation(program, "uDrawMaskTex")
        uTexelSize = GLES30.glGetUniformLocation(program, "uTexelSize")
        uTimeSec = GLES30.glGetUniformLocation(program, "uTimeSec")

        uExposure = GLES30.glGetUniformLocation(program, "uExposure")
        uBrightness = GLES30.glGetUniformLocation(program, "uBrightness")
        uContrast = GLES30.glGetUniformLocation(program, "uContrast")
        uHighlights = GLES30.glGetUniformLocation(program, "uHighlights")
        uShadows = GLES30.glGetUniformLocation(program, "uShadows")
        uWhites = GLES30.glGetUniformLocation(program, "uWhites")
        uBlacks = GLES30.glGetUniformLocation(program, "uBlacks")
        uTemperature = GLES30.glGetUniformLocation(program, "uTemperature")
        uTint = GLES30.glGetUniformLocation(program, "uTint")
        uSaturation = GLES30.glGetUniformLocation(program, "uSaturation")
        uVibrance = GLES30.glGetUniformLocation(program, "uVibrance")
        uFade = GLES30.glGetUniformLocation(program, "uFade")

        uWheelLift = GLES30.glGetUniformLocation(program, "uWheelLift")
        uWheelGamma = GLES30.glGetUniformLocation(program, "uWheelGamma")
        uWheelGain = GLES30.glGetUniformLocation(program, "uWheelGain")
        uWheelOffset = GLES30.glGetUniformLocation(program, "uWheelOffset")
        uLumMix = GLES30.glGetUniformLocation(program, "uLumMix")
        uHasWheels = GLES30.glGetUniformLocation(program, "uHasWheels")

        uHasLut = GLES30.glGetUniformLocation(program, "uHasLut")
        uLutSize = GLES30.glGetUniformLocation(program, "uLutSize")
        uLutIntensity = GLES30.glGetUniformLocation(program, "uLutIntensity")
        uHasLut2 = GLES30.glGetUniformLocation(program, "uHasLut2")
        uLut2Size = GLES30.glGetUniformLocation(program, "uLut2Size")
        uLut2Intensity = GLES30.glGetUniformLocation(program, "uLut2Intensity")

        uSplitPos = GLES30.glGetUniformLocation(program, "uSplitPos")
        uSplitAxis = GLES30.glGetUniformLocation(program, "uSplitAxis")
        uHslShifts = GLES30.glGetUniformLocation(program, "uHslShifts")
        uExtra = GLES30.glGetUniformLocation(program, "uExtra")
        uEffects = GLES30.glGetUniformLocation(program, "uEffects")
        uCrop = GLES30.glGetUniformLocation(program, "uCrop")

        uMaskCount = GLES30.glGetUniformLocation(program, "uMaskCount")
        uMaskOverlay = GLES30.glGetUniformLocation(program, "uMaskOverlay")
        uMaskMeta = GLES30.glGetUniformLocation(program, "uMaskMeta")
        uMaskGeo = GLES30.glGetUniformLocation(program, "uMaskGeo")
        uMaskAngle = GLES30.glGetUniformLocation(program, "uMaskAngle")
        uMaskQual = GLES30.glGetUniformLocation(program, "uMaskQual")
        uMaskQual2 = GLES30.glGetUniformLocation(program, "uMaskQual2")
        uMaskLocalA = GLES30.glGetUniformLocation(program, "uMaskLocalA")
        uMaskLocalB = GLES30.glGetUniformLocation(program, "uMaskLocalB")
        uMaskLocalC = GLES30.glGetUniformLocation(program, "uMaskLocalC")
    }

    private fun createQuadBuffers() {
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val fb: FloatBuffer = ByteBuffer.allocateDirect(quad.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(quad)
        fb.position(0)

        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        vao = ids[0]
        GLES30.glGenBuffers(1, ids, 0)
        vbo = ids[0]

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun createTexturesAndFbo() {
        val texIds = IntArray(6)
        GLES30.glGenTextures(6, texIds, 0)
        sourceTex = texIds[0]
        curveTex = texIds[1]
        lutTex = texIds[2]
        lut2Tex = texIds[3]
        drawMaskTex = texIds[4]
        fboTex = texIds[5]

        listOf(sourceTex, curveTex, drawMaskTex).forEach { id ->
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }

        val dummyHalf = ShortArray(2 * 2 * 2 * 4).apply { fill(floatToHalfBits(1f)) }
        listOf(lutTex, lut2Tex).forEach { id ->
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, id)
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

        val fboIds = IntArray(1)
        GLES30.glGenFramebuffers(1, fboIds, 0)
        fbo = fboIds[0]
    }

    private fun ensureSourceTexture(source: Bitmap) {
        val key = System.identityHashCode(source) xor (source.generationId shl 16)
        if (key == cachedSourceKey && source.width == cachedSourceWidth && source.height == cachedSourceHeight) return
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, source, 0)
        cachedSourceKey = key
        cachedSourceWidth = source.width
        cachedSourceHeight = source.height
    }

    private fun ensureFboSize(w: Int, h: Int) {
        if (w == fboWidth && h == fboHeight) return
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, fboTex, 0
        )
        fboWidth = w
        fboHeight = h
    }

    private fun ensureCurveTexture(bytes: ByteArray) {
        if (cachedCurveBytes != null && cachedCurveBytes!!.contentEquals(bytes)) return
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        buf.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        val rows = if (bytes.size >= 256 * 8) 2 else 1
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            256, rows, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )
        cachedCurveBytes = bytes
    }

    private fun ensureDrawMaskTexture(layer: MaskLayer?) {
        val sig = layer?.let { it.drawStrokes.hashCode() xor it.feather.hashCode() } ?: 0
        if (sig == cachedDrawSig) return
        val alpha = if (layer != null) NativeColorBridge.rasterizeDrawMaskAlpha(layer, 128, 128) else FloatArray(128 * 128)
        val rgba = ByteArray(128 * 128 * 4)
        for (i in 0 until 128 * 128) {
            val v = (alpha[i] * 255f).roundToInt().coerceIn(0, 255).toByte()
            rgba[i * 4 + 0] = v
            rgba[i * 4 + 1] = v
            rgba[i * 4 + 2] = v
            rgba[i * 4 + 3] = 255.toByte()
        }
        val buf = ByteBuffer.allocateDirect(rgba.size).order(ByteOrder.nativeOrder()).put(rgba)
        buf.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawMaskTex)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            128, 128, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )
        cachedDrawSig = sig
    }

    private fun ensureLutTexture(lut: Lut3D?, isSecondary: Boolean) {
        if (lut == null) return
        val key = "${lut.id}_${lut.size}_${lut.rgb.size}"
        if (!isSecondary && key == cachedLutKey && lut.size == cachedLutSize) return
        if (isSecondary && key == cachedLut2Key && lut.size == cachedLut2Size) return

        val n = lut.size
        val count = n * n * n
        val halfBuf = ByteBuffer.allocateDirect(count * 4 * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
        val oneHalf = floatToHalfBits(1f)
        for (i in 0 until count) {
            val base = i * 3
            halfBuf.put(floatToHalfBits(lut.rgb[base + 0]))
            halfBuf.put(floatToHalfBits(lut.rgb[base + 1]))
            halfBuf.put(floatToHalfBits(lut.rgb[base + 2]))
            halfBuf.put(oneHalf)
        }
        halfBuf.position(0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, if (isSecondary) lut2Tex else lutTex)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F,
            n, n, n, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, halfBuf
        )
        if (isSecondary) {
            cachedLut2Key = key
            cachedLut2Size = n
        } else {
            cachedLutKey = key
            cachedLutSize = n
        }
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

    fun release() {
        glExecutor.execute {
            if (glReady) {
                GLES30.glDeleteTextures(6, intArrayOf(sourceTex, curveTex, lutTex, lut2Tex, drawMaskTex, fboTex), 0)
                GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
                GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
                GLES30.glDeleteProgram(program)
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
                glReady = false
            }
        }
        glExecutor.shutdown()
    }

    companion object {
        fun floatToHalfBits(value: Float): Short {
            val fbits = java.lang.Float.floatToIntBits(value)
            val sign = (fbits ushr 16) and 0x8000
            var valBits = (fbits and 0x7FFFFFFF) + 0x1000
            if (valBits >= 0x47800000) {
                return if ((fbits and 0x7FFFFFFF) >= 0x47800000) {
                    if (valBits < 0x7F800000) (sign or 0x7C00).toShort()
                    else (sign or 0x7C00 or ((fbits and 0x007FFFFF) ushr 13)).toShort()
                } else {
                    (sign or 0x7BFF).toShort()
                }
            }
            if (valBits >= 0x38800000) {
                return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
            }
            if (valBits < 0x33000000) {
                return sign.toShort()
            }
            valBits = (fbits and 0x7FFFFFFF) ushr 23
            return (sign or (((fbits and 0x007FFFFF) or 0x00800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
        }

        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
out vec2 vTexCoord;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vTexCoord = aTexCoord;
}
"""
    }
}
