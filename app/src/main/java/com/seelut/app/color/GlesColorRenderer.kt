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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Offscreen OpenGL ES 3.0 shader renderer used for high-res still export, video export,
 * and CPU readback parity. Uses the exact same GLSL shader program as GlMediaStageView.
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

    private var pipeline: GlPipelineProgram? = null
    private var nodeExecutor: NodeGraphGlExecutor? = null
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

    fun renderSync(
        source: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        splitBeforeX: Float = -1f,
        includeMaskOverlay: Boolean = false,
        lut2: Lut3D? = null,
        splitAxis: Int = 0,
        timeSec: Float = 0f,
        lutsMap: Map<String, Lut3D> = emptyMap()
    ): Bitmap {
        val rgbaSource = if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }
        if (glExecutor.isShutdown) return rgbaSource
        return try {
            glExecutor.submit(Callable {
                renderOnGlThread(rgbaSource, params, lut, splitBeforeX, includeMaskOverlay, lut2, splitAxis, timeSec, lutsMap)
            }).get()
        } catch (_: RejectedExecutionException) {
            rgbaSource
        } catch (_: Throwable) {
            fallbackCpuRender(rgbaSource, params, lut, splitBeforeX, includeMaskOverlay, lut2, splitAxis, lutsMap)
        }
    }

    fun renderNodeThumbnailsSync(
        sourceThumb: Bitmap,
        params: ColorGradeParams,
        lutsMap: Map<String, Lut3D>
    ): Map<String, Bitmap> {
        if (params.nodeWorkflow.isEffectivelyEmpty() || glExecutor.isShutdown) return emptyMap()
        val rgbaSource = if (sourceThumb.config == Bitmap.Config.ARGB_8888) {
            sourceThumb
        } else {
            sourceThumb.copy(Bitmap.Config.ARGB_8888, false)
        }
        return runCatching {
            glExecutor.submit(Callable<Map<String, Bitmap>> {
                ensureGlInitialized()
                val prog = pipeline
                val exec = nodeExecutor
                if (glFailed || prog == null || exec == null) return@Callable emptyMap()
                val w = rgbaSource.width.coerceAtLeast(16)
                val h = rgbaSource.height.coerceAtLeast(16)
                ensureSourceTexture(rgbaSource)
                ensureFboSize(w, h)
                val outMap = HashMap<String, Bitmap>()
                val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
                exec.renderGraph(
                    pipeline2d = prog,
                    targetVao = vao,
                    isOesSource = false,
                    sourceProgram = prog,
                    sourceTexId = sourceTex,
                    texMatrix = GlShaderHelpers.IDENTITY_MATRIX,
                    targetFbo = fbo,
                    width = w,
                    height = h,
                    rootParams = params,
                    lutsMap = lutsMap,
                    fallbackLut1 = params.lutId?.let { lutsMap[it] },
                    fallbackLut2 = params.lut2Id?.let { lutsMap[it] },
                    splitPos = -1f,
                    splitAxis = 0,
                    includeMaskOverlay = false,
                    highlightMatteBw = false,
                    timeSec = 0f,
                    captureThumbnailFboCallback = { nodeId, nodeFbo ->
                        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, nodeFbo)
                        buf.rewind()
                        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
                        buf.rewind()
                        outMap[nodeId] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                            copyPixelsFromBuffer(buf)
                        }
                    }
                )
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                outMap
            }).get()
        }.getOrDefault(emptyMap())
    }

    private fun renderOnGlThread(
        source: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        splitPos: Float,
        includeMaskOverlay: Boolean,
        lut2: Lut3D?,
        splitAxis: Int,
        timeSec: Float,
        lutsMap: Map<String, Lut3D>
    ): Bitmap {
        ensureGlInitialized()
        val prog = pipeline
        if (glFailed || prog == null) {
            return fallbackCpuRender(source, params, lut, splitPos, includeMaskOverlay, lut2, splitAxis, lutsMap)
        }

        return try {
            val w = source.width
            val h = source.height
            ensureSourceTexture(source)
            ensureFboSize(w, h)
            val activeLut2 = if (params.lutStackEnabled) lut2 else null

            if (!params.nodeWorkflow.isEffectivelyEmpty() && nodeExecutor != null) {
                nodeExecutor!!.renderGraph(
                    pipeline2d = prog,
                    targetVao = vao,
                    isOesSource = false,
                    sourceProgram = prog,
                    sourceTexId = sourceTex,
                    texMatrix = GlShaderHelpers.IDENTITY_MATRIX,
                    targetFbo = fbo,
                    width = w,
                    height = h,
                    rootParams = params,
                    lutsMap = lutsMap,
                    fallbackLut1 = lut,
                    fallbackLut2 = activeLut2,
                    splitPos = splitPos,
                    splitAxis = splitAxis,
                    includeMaskOverlay = includeMaskOverlay,
                    highlightMatteBw = false,
                    timeSec = timeSec
                )
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            } else {
                ensureCurveTexture(params.buildCurveRgbaBytes())
                ensureLutTexture(lut, isSecondary = false)
                ensureLutTexture(activeLut2, isSecondary = true)
                ensureDrawMaskTexture(params.effectiveMaskLayers().firstOrNull { it.type == MaskShapeType.DRAW })

                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
                GLES30.glViewport(0, 0, w, h)
                GLES30.glUseProgram(prog.program)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut2Tex)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawMaskTex)

                prog.bindUniforms(
                    width = w,
                    height = h,
                    texMatrix = GlShaderHelpers.IDENTITY_MATRIX,
                    params = params,
                    lut = lut,
                    lut2 = activeLut2,
                    splitPos = splitPos,
                    splitAxis = splitAxis,
                    includeMaskOverlay = includeMaskOverlay,
                    timeSec = timeSec
                )

                GLES30.glBindVertexArray(vao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
                GLES30.glBindVertexArray(0)
            }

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
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buf) }
        } catch (_: Throwable) {
            glFailed = true
            fallbackCpuRender(source, params, lut, splitPos, includeMaskOverlay, lut2, splitAxis, lutsMap)
        }
    }

    private fun fallbackCpuRender(
        source: Bitmap,
        params: ColorGradeParams,
        lut: Lut3D?,
        splitPos: Float,
        includeMaskOverlay: Boolean,
        lut2: Lut3D?,
        splitAxis: Int,
        lutsMap: Map<String, Lut3D> = emptyMap()
    ): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        NativeColorBridge.gradeBitmap(source, out, params, lut, lut2, includeMaskOverlay, lutsMap)
        if (splitPos in 0f..1f) {
            if (splitAxis == 0) {
                val col = (source.width * splitPos).toInt().coerceIn(0, source.width)
                if (col > 0) {
                    val row = IntArray(col)
                    for (y in 0 until source.height) {
                        source.getPixels(row, 0, col, 0, y, col, 1)
                        out.setPixels(row, 0, col, 0, y, col, 1)
                    }
                }
            } else {
                val rCount = (source.height * splitPos).toInt().coerceIn(0, source.height)
                if (rCount > 0) {
                    val row = IntArray(source.width)
                    for (y in 0 until rCount) {
                        source.getPixels(row, 0, source.width, 0, y, source.width, 1)
                        out.setPixels(row, 0, source.width, 0, y, source.width, 1)
                    }
                }
            }
        }
        return out
    }

    private fun ensureGlInitialized() {
        if (glReady || glFailed) return
        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("No EGL display")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) throw IllegalStateException("eglInitialize failed")

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                throw IllegalStateException("eglChooseConfig failed")
            }
            val config = configs[0]!!
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("eglCreateContext failed")
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("eglCreatePbufferSurface failed")
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) throw IllegalStateException("eglMakeCurrent failed")

            pipeline = GlShaderHelpers.buildProgram(context, useOesVideo = false)
            nodeExecutor = runCatching { NodeGraphGlExecutor(context) }.getOrNull()
            createQuadBuffers()
            createTexturesAndFbo()
            glReady = true
        } catch (_: Throwable) {
            glFailed = true
        }
    }

    private fun createQuadBuffers() {
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val fb: FloatBuffer = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(quad)
        fb.position(0)
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0); vao = ids[0]
        GLES30.glGenBuffers(1, ids, 0); vbo = ids[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun createTexturesAndFbo() {
        val texIds = IntArray(6)
        GLES30.glGenTextures(6, texIds, 0)
        sourceTex = texIds[0]; curveTex = texIds[1]; lutTex = texIds[2]; lut2Tex = texIds[3]; drawMaskTex = texIds[4]; fboTex = texIds[5]
        listOf(sourceTex, curveTex, drawMaskTex).forEach { GlShaderHelpers.configureStandard2DTex(it) }
        listOf(lutTex, lut2Tex).forEach { GlShaderHelpers.configureStandard3DLutTex(it) }
        val fboIds = IntArray(1); GLES30.glGenFramebuffers(1, fboIds, 0); fbo = fboIds[0]
    }

    private fun ensureSourceTexture(source: Bitmap) {
        val key = System.identityHashCode(source) xor (source.generationId shl 16)
        if (key == cachedSourceKey && source.width == cachedSourceWidth && source.height == cachedSourceHeight) return
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, source, 0)
        cachedSourceKey = key; cachedSourceWidth = source.width; cachedSourceHeight = source.height
    }

    private fun ensureFboSize(w: Int, h: Int) {
        if (w == fboWidth && h == fboHeight) return
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTex)
        GlShaderHelpers.configureStandard2DTex(fboTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboTex, 0)
        fboWidth = w; fboHeight = h
    }

    private fun ensureCurveTexture(bytes: ByteArray) {
        if (cachedCurveBytes != null && cachedCurveBytes!!.contentEquals(bytes)) return
        GlShaderHelpers.uploadCurveTexture(curveTex, bytes)
        cachedCurveBytes = bytes
    }

    private fun ensureDrawMaskTexture(layer: MaskLayer?) {
        val sig = layer?.let { it.drawStrokes.hashCode() xor it.feather.hashCode() } ?: 0
        if (sig == cachedDrawSig) return
        GlShaderHelpers.uploadDrawMaskTexture(drawMaskTex, layer)
        cachedDrawSig = sig
    }

    private fun ensureLutTexture(lut: Lut3D?, isSecondary: Boolean) {
        if (lut == null) return
        val key = "${lut.id}_${lut.size}_${lut.rgb.size}"
        if (!isSecondary && key == cachedLutKey && lut.size == cachedLutSize) return
        if (isSecondary && key == cachedLut2Key && lut.size == cachedLut2Size) return
        GlShaderHelpers.uploadLut3DTexture(if (isSecondary) lut2Tex else lutTex, lut)
        if (isSecondary) { cachedLut2Key = key; cachedLut2Size = lut.size }
        else { cachedLutKey = key; cachedLutSize = lut.size }
    }

    fun release() {
        glExecutor.execute {
            if (glReady) {
                GLES30.glDeleteTextures(6, intArrayOf(sourceTex, curveTex, lutTex, lut2Tex, drawMaskTex, fboTex), 0)
                GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
                GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
                pipeline?.let { GLES30.glDeleteProgram(it.program) }
                nodeExecutor?.release()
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
                } else (sign or 0x7BFF).toShort()
            }
            if (valBits >= 0x38800000) return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
            if (valBits < 0x33000000) return sign.toShort()
            valBits = (fbits and 0x7FFFFFFF) ushr 23
            return (sign or (((fbits and 0x007FFFFF) or 0x00800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
        }
    }
}
