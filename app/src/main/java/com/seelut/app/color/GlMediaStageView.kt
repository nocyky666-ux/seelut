package com.seelut.app.color

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Hardware-accelerated zero-copy TextureView + EGL14 renderer for live 60fps
 * color-graded Video (SurfaceTexture -> OES external shader) and Photo (sampler2D shader).
 */
class GlMediaStageController(private val context: Context) {

    private val glThread = HandlerThread("SeeLut-StageGL").apply { start() }
    private val glHandler = Handler(glThread.looper)

    @Volatile var isVideoMode: Boolean = false; private set
    @Volatile var isPlaying: Boolean = false; private set
    @Volatile var durationMs: Long = 0L; private set
    @Volatile var videoAspect: Float = 16f / 9f; private set
    @Volatile var videoError: String? = null; private set

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var windowSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var pbufferFallback: EGLSurface = EGL14.EGL_NO_SURFACE
    private var viewWidth = 0
    private var viewHeight = 0

    private var program2d: GlPipelineProgram? = null
    private var programOes: GlPipelineProgram? = null
    private var stageNodeExecutor: NodeGraphGlExecutor? = null
    private var scopeNodeExecutor: NodeGraphGlExecutor? = null
    private var vao = 0
    private var vbo = 0
    private var photoTex = 0
    private var oesTex = 0
    private var curveTex = 0
    private var lutTex = 0
    private var lut2Tex = 0
    private var drawMaskTex = 0
    private var scopeFbo = 0
    private var scopeTex = 0
    private var scopeBuf: ByteBuffer? = null

    private var videoSurfaceTex: SurfaceTexture? = null
    private var videoPlayerSurface: Surface? = null
    private var mediaPlayer: MediaPlayer? = null
    private val playerLock = Any()

    private val oesFramePending = AtomicBoolean(false)
    private var hasReceivedOesFrame = false
    private val renderScheduled = AtomicBoolean(false)
    private val lastScopeTimeMs = AtomicLong(0L)
    private val stMatrix = FloatArray(16)
    private val combinedMatrix = FloatArray(16)

    private var currentPhoto: Bitmap? = null
    private var cachedPhotoKey = 0
    private var cachedCurveBytes: ByteArray? = null
    private var cachedLut1Key: String? = null
    private var cachedLut2Key: String? = null
    private var cachedDrawSig = -1

    private var grade = ColorGradeParams()
    private var lut1: Lut3D? = null
    private var lut2: Lut3D? = null
    private var lutsMap: Map<String, Lut3D> = emptyMap()
    private var highlightMatteBw = false
    private var splitPos = -1f
    private var splitAxis = 0
    private var showMaskOverlay = false
    private var scopeEnabled = false
    private var muted = false
    private var loadedVideoUri: Uri? = null

    var onScopesUpdated: ((ScopesData) -> Unit)? = null
    var onVideoMetadataReady: ((durationMs: Long, aspect: Float) -> Unit)? = null
    var onPlayStateChanged: ((Boolean) -> Unit)? = null
    var onVideoPlaybackError: ((String) -> Unit)? = null

    private val textureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            glHandler.post {
                initEglAndResources()
                attachWindowSurface(surface, width, height)
                requestRenderInternal()
            }
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            glHandler.post {
                viewWidth = width
                viewHeight = height
                requestRenderInternal()
            }
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            glHandler.post { detachWindowSurface() }
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    }

    fun attachTextureView(tv: TextureView) {
        if (tv.surfaceTextureListener !== textureListener) {
            tv.isOpaque = false
            tv.surfaceTextureListener = textureListener
            val existing = tv.surfaceTexture
            if (existing != null && tv.isAvailable) {
                glHandler.post {
                    initEglAndResources()
                    attachWindowSurface(existing, tv.width, tv.height)
                    requestRenderInternal()
                }
            }
        }
    }

    fun updateRenderParams(
        nextGrade: ColorGradeParams,
        nextLut1: Lut3D?,
        nextLut2: Lut3D?,
        nextSplitPos: Float,
        nextSplitAxis: Int,
        nextShowOverlay: Boolean,
        nextScopeEnabled: Boolean,
        nextLutsMap: Map<String, Lut3D> = emptyMap(),
        nextHighlightMatteBw: Boolean = false
    ) {
        glHandler.post {
            grade = nextGrade
            lut1 = nextLut1
            lut2 = nextLut2
            lutsMap = nextLutsMap
            highlightMatteBw = nextHighlightMatteBw
            splitPos = nextSplitPos
            splitAxis = nextSplitAxis
            showMaskOverlay = nextShowOverlay
            scopeEnabled = nextScopeEnabled
            requestRenderInternal()
        }
    }

    fun setPhoto(bitmap: Bitmap?) {
        glHandler.post {
            isVideoMode = false
            stopAndReleasePlayerLocked()
            loadedVideoUri = null
            currentPhoto = bitmap
            requestRenderInternal()
        }
    }

    fun setVideo(uri: Uri, posterFrame: Bitmap? = null, autoPlay: Boolean = false) {
        glHandler.post {
            initEglAndResources()
            isVideoMode = true
            hasReceivedOesFrame = false
            currentPhoto = posterFrame
            if (loadedVideoUri == uri && mediaPlayer != null) {
                hasReceivedOesFrame = true
                onVideoMetadataReady?.invoke(durationMs, videoAspect)
                onPlayStateChanged?.invoke(isPlaying)
                requestRenderInternal()
                return@post
            }
            loadedVideoUri = uri
            videoError = null
            prepareMediaPlayerOnGlThread(uri, autoPlay)
        }
    }

    fun play() {
        glHandler.post {
            synchronized(playerLock) {
                val mp = mediaPlayer ?: return@post
                runCatching {
                    if (!mp.isPlaying) {
                        mp.start()
                        isPlaying = true
                        onPlayStateChanged?.invoke(true)
                    }
                }
            }
        }
    }

    fun pause() {
        glHandler.post {
            synchronized(playerLock) {
                val mp = mediaPlayer ?: return@post
                runCatching {
                    if (mp.isPlaying) mp.pause()
                }
                isPlaying = false
                onPlayStateChanged?.invoke(false)
            }
        }
    }

    fun togglePlay() {
        if (isPlaying) pause() else play()
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        glHandler.post {
            synchronized(playerLock) {
                val mp = mediaPlayer ?: return@post
                runCatching {
                    mp.seekTo(target, MediaPlayer.SEEK_CLOSEST)
                }.onFailure {
                    runCatching { mp.seekTo(target.toInt()) }
                }
            }
        }
    }

    fun setMuted(mute: Boolean) {
        muted = mute
        synchronized(playerLock) {
            val v = if (mute) 0f else 1f
            runCatching { mediaPlayer?.setVolume(v, v) }
        }
    }

    fun currentPositionMs(): Long {
        synchronized(playerLock) {
            return runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
        }
    }

    fun release() {
        glHandler.post {
            stopAndReleasePlayerLocked()
            releaseEglResources()
            glThread.quitSafely()
        }
    }

    private fun prepareMediaPlayerOnGlThread(uri: Uri, autoPlay: Boolean) {
        stopAndReleasePlayerLocked()
        val vst = videoSurfaceTex ?: return
        val surf = videoPlayerSurface ?: return

        // Extract reliable natural dimensions + orientation
        var aspect = 16f / 9f
        runCatching {
            val ret = MediaMetadataRetriever()
            try {
                try {
                    ret.setDataSource(context, uri)
                } catch (_: Throwable) {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        ret.setDataSource(pfd.fileDescriptor)
                    }
                }
                val w = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
                val h = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 480
                val rot = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val uw = if (rot == 90 || rot == 270) h else w
                val uh = if (rot == 90 || rot == 270) w else h
                if (uw > 0 && uh > 0) aspect = uw.toFloat() / uh.toFloat()
            } finally {
                runCatching { ret.release() }
            }
        }
        videoAspect = aspect

        val mp = MediaPlayer()
        synchronized(playerLock) { mediaPlayer = mp }
        try {
            try {
                mp.setDataSource(context, uri)
            } catch (_: Throwable) {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    mp.setDataSource(pfd.fileDescriptor)
                } ?: error("Cannot open video stream")
            }
            mp.setSurface(surf)
            mp.isLooping = true
            val vol = if (muted) 0f else 1f
            mp.setVolume(vol, vol)
            mp.setOnPreparedListener { readyMp ->
                val dur = readyMp.duration.toLong().coerceAtLeast(100L)
                durationMs = dur
                onVideoMetadataReady?.invoke(dur, videoAspect)
                runCatching {
                    readyMp.seekTo(16L, MediaPlayer.SEEK_CLOSEST)
                }
                if (autoPlay) {
                    runCatching {
                        readyMp.start()
                        isPlaying = true
                        onPlayStateChanged?.invoke(true)
                    }
                } else {
                    isPlaying = false
                    onPlayStateChanged?.invoke(false)
                }
                requestRenderInternal()
            }
            mp.setOnSeekCompleteListener {
                oesFramePending.set(true)
                requestRenderInternal()
            }
            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                if (vw > 0 && vh > 0 && videoAspect <= 0.1f) {
                    videoAspect = vw.toFloat() / vh.toFloat()
                    onVideoMetadataReady?.invoke(durationMs, videoAspect)
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                val msg = "Video error ($what / $extra)"
                videoError = msg
                isPlaying = false
                onPlayStateChanged?.invoke(false)
                onVideoPlaybackError?.invoke(msg)
                true
            }
            vst.setOnFrameAvailableListener({
                oesFramePending.set(true)
                hasReceivedOesFrame = true
                requestRenderInternal()
            }, glHandler)
            mp.prepareAsync()
        } catch (t: Throwable) {
            val msg = t.message ?: "Unable to open video"
            videoError = msg
            onVideoPlaybackError?.invoke(msg)
        }
    }

    private fun stopAndReleasePlayerLocked() {
        synchronized(playerLock) {
            runCatching {
                mediaPlayer?.let {
                    if (it.isPlaying) it.stop()
                    it.release()
                }
            }
            mediaPlayer = null
            isPlaying = false
            onPlayStateChanged?.invoke(false)
        }
    }

    private fun requestRenderInternal() {
        if (renderScheduled.compareAndSet(false, true)) {
            glHandler.post {
                renderScheduled.set(false)
                drawFrame()
            }
        }
    }

    private fun initEglAndResources() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) return
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)

        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x0040,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val cnt = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attrs, 0, cfgs, 0, 1, cnt, 0)
        eglConfig = cfgs[0]
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        pbufferFallback = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(eglDisplay, pbufferFallback, pbufferFallback, eglContext)

        program2d = GlShaderHelpers.buildProgram(context, useOesVideo = false)
        programOes = runCatching { GlShaderHelpers.buildProgram(context, useOesVideo = true) }.getOrNull()
        stageNodeExecutor = runCatching { NodeGraphGlExecutor(context) }.getOrNull()
        scopeNodeExecutor = runCatching { NodeGraphGlExecutor(context) }.getOrNull()

        // Screen quad: (0,0)=top-left -> vStageUv=(0,0); (1,1)=bottom-right -> vStageUv=(1,1)
        val quad = floatArrayOf(
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f,
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f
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

        val texIds = IntArray(7)
        GLES30.glGenTextures(7, texIds, 0)
        photoTex = texIds[0]; oesTex = texIds[1]; curveTex = texIds[2]
        lutTex = texIds[3]; lut2Tex = texIds[4]; drawMaskTex = texIds[5]; scopeTex = texIds[6]

        listOf(photoTex, curveTex, drawMaskTex, scopeTex).forEach { GlShaderHelpers.configureStandard2DTex(it) }
        listOf(lutTex, lut2Tex).forEach { GlShaderHelpers.configureStandard3DLutTex(it) }

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        // Small 96x96 FBO for fast GPU scopes readback
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, scopeTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 96, 96, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        val fboIds = IntArray(1); GLES30.glGenFramebuffers(1, fboIds, 0); scopeFbo = fboIds[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, scopeFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, scopeTex, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        scopeBuf = ByteBuffer.allocateDirect(96 * 96 * 4).order(ByteOrder.nativeOrder())

        videoSurfaceTex = SurfaceTexture(oesTex)
        videoPlayerSurface = Surface(videoSurfaceTex)
    }

    private fun attachWindowSurface(st: SurfaceTexture, width: Int, height: Int) {
        detachWindowSurface()
        val cfg = eglConfig ?: return
        windowSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, st, intArrayOf(EGL14.EGL_NONE), 0)
        viewWidth = width
        viewHeight = height
    }

    private fun detachWindowSurface() {
        if (windowSurface != EGL14.EGL_NO_SURFACE) {
            if (pbufferFallback != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, pbufferFallback, pbufferFallback, eglContext)
            }
            EGL14.eglDestroySurface(eglDisplay, windowSurface)
            windowSurface = EGL14.EGL_NO_SURFACE
        }
    }

    private fun drawFrame() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || windowSurface == EGL14.EGL_NO_SURFACE || viewWidth <= 0 || viewHeight <= 0) return
        if (!EGL14.eglMakeCurrent(eglDisplay, windowSurface, windowSurface, eglContext)) return

        val isVid = isVideoMode && programOes != null && hasReceivedOesFrame
        val prog = (if (isVid) programOes else program2d) ?: return

        if (isVid) {
            if (oesFramePending.getAndSet(false)) {
                runCatching {
                    videoSurfaceTex?.updateTexImage()
                    videoSurfaceTex?.getTransformMatrix(stMatrix)
                }
            } else {
                System.arraycopy(GlShaderHelpers.IDENTITY_MATRIX, 0, stMatrix, 0, 16)
                runCatching { videoSurfaceTex?.getTransformMatrix(stMatrix) }
            }
            // Convert screen top-down vStageUv -> bottom-up for SurfaceTexture matrix
            Matrix.multiplyMM(combinedMatrix, 0, stMatrix, 0, GlShaderHelpers.FLIP_Y_MATRIX, 0)
        } else {
            val bmp = currentPhoto ?: run {
                GLES30.glViewport(0, 0, viewWidth, viewHeight)
                GLES30.glClearColor(0f, 0f, 0f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                EGL14.eglSwapBuffers(eglDisplay, windowSurface)
                return
            }
            val key = System.identityHashCode(bmp) xor (bmp.generationId shl 16)
            if (key != cachedPhotoKey && !bmp.isRecycled) {
                val safeBmp = if (bmp.config == Bitmap.Config.ARGB_8888 &&
                    (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O || bmp.config != Bitmap.Config.HARDWARE)
                ) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photoTex)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, safeBmp, 0)
                if (safeBmp !== bmp) safeBmp.recycle()
                cachedPhotoKey = key
            }
            System.arraycopy(GlShaderHelpers.IDENTITY_MATRIX, 0, combinedMatrix, 0, 16)
        }

        // Update curves/LUTs/drawMask only when dirty
        val curveBytes = grade.buildCurveRgbaBytes()
        if (cachedCurveBytes == null || !cachedCurveBytes!!.contentEquals(curveBytes)) {
            GlShaderHelpers.uploadCurveTexture(curveTex, curveBytes)
            cachedCurveBytes = curveBytes
        }
        lut1?.let { l ->
            val k = "${l.id}_${l.size}_${l.rgb.size}"
            if (k != cachedLut1Key) {
                GlShaderHelpers.uploadLut3DTexture(lutTex, l)
                cachedLut1Key = k
            }
        }
        val activeLut2 = if (grade.lutStackEnabled) lut2 else null
        activeLut2?.let { l ->
            val k = "${l.id}_${l.size}_${l.rgb.size}"
            if (k != cachedLut2Key) {
                GlShaderHelpers.uploadLut3DTexture(lut2Tex, l)
                cachedLut2Key = k
            }
        }
        val drawLayer = grade.effectiveMaskLayers().firstOrNull { it.type == MaskShapeType.DRAW }
        val drawSig = drawLayer?.let { it.drawStrokes.hashCode() xor it.feather.hashCode() } ?: 0
        if (drawSig != cachedDrawSig) {
            GlShaderHelpers.uploadDrawMaskTexture(drawMaskTex, drawLayer)
            cachedDrawSig = drawSig
        }

        val timeSec = if (isVid) (currentPositionMs() / 1000f) else 0f
        val useNodeGraph = !grade.nodeWorkflow.isEffectivelyEmpty() && stageNodeExecutor != null && program2d != null
        val srcTexId = if (isVid) oesTex else photoTex

        if (useNodeGraph) {
            stageNodeExecutor!!.renderGraph(
                pipeline2d = program2d!!,
                targetVao = vao,
                isOesSource = isVid,
                sourceProgram = prog,
                sourceTexId = srcTexId,
                texMatrix = combinedMatrix,
                targetFbo = 0,
                width = viewWidth,
                height = viewHeight,
                rootParams = grade,
                lutsMap = lutsMap,
                fallbackLut1 = lut1,
                fallbackLut2 = activeLut2,
                splitPos = splitPos,
                splitAxis = splitAxis,
                includeMaskOverlay = showMaskOverlay,
                highlightMatteBw = highlightMatteBw,
                timeSec = timeSec
            )
            EGL14.eglSwapBuffers(eglDisplay, windowSurface)

            val now = android.os.SystemClock.uptimeMillis()
            if (scopeEnabled && now - lastScopeTimeMs.get() >= 140L) {
                lastScopeTimeMs.set(now)
                val sb = scopeBuf ?: return
                val scopeExec = scopeNodeExecutor ?: stageNodeExecutor!!
                scopeExec.renderGraph(
                    pipeline2d = program2d!!,
                    targetVao = vao,
                    isOesSource = isVid,
                    sourceProgram = prog,
                    sourceTexId = srcTexId,
                    texMatrix = combinedMatrix,
                    targetFbo = scopeFbo,
                    width = 96,
                    height = 96,
                    rootParams = grade,
                    lutsMap = lutsMap,
                    fallbackLut1 = lut1,
                    fallbackLut2 = activeLut2,
                    splitPos = -1f,
                    splitAxis = 0,
                    includeMaskOverlay = false,
                    highlightMatteBw = false,
                    timeSec = timeSec
                )
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, scopeFbo)
                sb.rewind()
                GLES30.glReadPixels(0, 0, 96, 96, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, sb)
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                val bytes = ByteArray(96 * 96 * 4)
                sb.rewind()
                sb.get(bytes)
                onScopesUpdated?.invoke(ScopesComputer.computeFromRgba(bytes, 96, 96))
            }
            return
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glUseProgram(prog.program)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(if (isVid) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES30.GL_TEXTURE_2D, srcTexId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut2Tex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawMaskTex)

        prog.bindUniforms(
            width = viewWidth,
            height = viewHeight,
            texMatrix = combinedMatrix,
            params = grade,
            lut = lut1,
            lut2 = activeLut2,
            splitPos = splitPos,
            splitAxis = splitAxis,
            includeMaskOverlay = showMaskOverlay,
            timeSec = timeSec
        )

        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        EGL14.eglSwapBuffers(eglDisplay, windowSurface)

        // Throttled 96x96 GPU Scope snapshot every 140ms
        val now = android.os.SystemClock.uptimeMillis()
        if (scopeEnabled && now - lastScopeTimeMs.get() >= 140L) {
            lastScopeTimeMs.set(now)
            val sb = scopeBuf ?: return
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, scopeFbo)
            GLES30.glViewport(0, 0, 96, 96)
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindVertexArray(0)
            sb.rewind()
            GLES30.glReadPixels(0, 0, 96, 96, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, sb)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            val bytes = ByteArray(96 * 96 * 4)
            sb.rewind()
            sb.get(bytes)
            onScopesUpdated?.invoke(ScopesComputer.computeFromRgba(bytes, 96, 96))
        }
    }

    private fun releaseEglResources() {
        runCatching { videoPlayerSurface?.release() }
        runCatching { videoSurfaceTex?.release() }
        videoPlayerSurface = null
        videoSurfaceTex = null
        detachWindowSurface()
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            GLES30.glDeleteTextures(7, intArrayOf(photoTex, oesTex, curveTex, lutTex, lut2Tex, drawMaskTex, scopeTex), 0)
            GLES30.glDeleteFramebuffers(1, intArrayOf(scopeFbo), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            program2d?.let { GLES30.glDeleteProgram(it.program) }
            programOes?.let { GLES30.glDeleteProgram(it.program) }
            stageNodeExecutor?.release()
            scopeNodeExecutor?.release()
            if (pbufferFallback != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, pbufferFallback)
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }
}

@Composable
fun GlMediaStageSurface(
    controller: GlMediaStageController,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).also { tv ->
                controller.attachTextureView(tv)
            }
        },
        update = { tv ->
            controller.attachTextureView(tv)
        },
        modifier = modifier
    )
}
