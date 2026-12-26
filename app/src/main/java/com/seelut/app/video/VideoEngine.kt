package com.seelut.app.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.GlShaderHelpers
import com.seelut.app.color.GlesColorRenderer
import com.seelut.app.color.Lut3D
import com.seelut.app.color.MaskShapeType
import com.seelut.app.color.NodeGraphGlExecutor
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

data class VideoMetadata(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDeg: Int,
    val fps: Int,
    val exactDurationUs: Long = durationMs * 1000L
)

object VideoEngine {

    fun readMetadata(context: Context, uri: Uri?): VideoMetadata {
        if (uri == null) return VideoMetadata(0L, 1280, 720, 0, 30, 0L)

        var trackDurationUs = -1L
        var trackFps = -1
        runCatching {
            val ex = MediaExtractor()
            try {
                setExtractorSource(context, ex, uri)
                val vIdx = findTrackIndex(ex, "video/")
                if (vIdx >= 0) {
                    val fmt = ex.getTrackFormat(vIdx)
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        trackDurationUs = fmt.getLong(MediaFormat.KEY_DURATION)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        trackFps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                    }
                }
            } finally {
                ex.release()
            }
        }

        val retriever = MediaMetadataRetriever()
        return try {
            setRetrieverSource(context, retriever, uri)
            val retDurationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1000L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val retFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull()?.roundToInt() ?: 0

            val exactUs = if (trackDurationUs > 50_000L) trackDurationUs else (retDurationMs.coerceAtLeast(100L) * 1000L)
            val finalDurMs = (exactUs / 1000L).coerceAtLeast(100L)
            val fps = (if (trackFps in 12..120) trackFps else if (retFps in 12..120) retFps else 30).coerceIn(15, 60)
            VideoMetadata(finalDurMs, w, h, rot, fps, exactUs)
        } catch (_: Throwable) {
            val us = if (trackDurationUs > 50_000L) trackDurationUs else 1_000_000L
            VideoMetadata((us / 1000L).coerceAtLeast(100L), 1280, 720, 0, 30, us)
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun extractFrame(
        context: Context,
        uri: Uri?,
        positionMs: Long,
        exact: Boolean,
        maxDim: Int = 960
    ): Bitmap? {
        if (uri == null) return null
        val retriever = MediaMetadataRetriever()
        return try {
            setRetrieverSource(context, retriever, uri)
            val option = if (exact) {
                MediaMetadataRetriever.OPTION_CLOSEST
            } else {
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            }
            val timeUs = positionMs.coerceAtLeast(0L) * 1000L
            val bmp = retriever.getScaledFrameAtTime(timeUs, option, maxDim, maxDim)
                ?: retriever.getFrameAtTime(timeUs, option)
            bmp?.let { ensureSoftwareArgb8888(it) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Hardware-accelerated MP4 export directly rendering graded GPU frames into the H.264 encoder
     * EGLSurface with strict monotonic PTS locked identically to the source video's exact duration.
     */
    fun exportGradedMp4(
        context: Context,
        uri: Uri?,
        renderer: GlesColorRenderer,
        params: ColorGradeParams,
        lut: Lut3D?,
        lut2: Lut3D? = null,
        lutsMap: Map<String, Lut3D> = emptyMap(),
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit
    ): Result<String> = runCatching {
        requireNotNull(uri) { "No video selected for export" }
        val meta = readMetadata(context, uri)
        val uprightW = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.height else meta.width
        val uprightH = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.width else meta.height

        val maxEdge = 1080
        val scale = if (max(uprightW, uprightH) > maxEdge) maxEdge.toFloat() / max(uprightW, uprightH) else 1f
        val encW = (((uprightW * scale).roundToInt()) / 16 * 16).coerceAtLeast(256)
        val encH = (((uprightH * scale).roundToInt()) / 16 * 16).coerceAtLeast(256)

        val exactDurationUs = meta.exactDurationUs.coerceAtLeast(200_000L)
        val targetFps = if (params.super8.amount > 0f && params.super8.cadenceFps == 18) 18 else meta.fps.coerceIn(24, 30)
        val totalFrames = ((exactDurationUs / 1_000_000.0) * targetFps).roundToInt().coerceIn(2, 3600)
        val frameStepUs = (exactDurationUs / totalFrames.coerceAtLeast(1)).coerceAtLeast(1_000L)

        val tempOutFile = File(context.cacheDir, "seelut_export_${System.currentTimeMillis()}.mp4")
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var inputSurface: android.view.Surface? = null
        var eglHelper: EncoderSurfaceGlHelper? = null
        val retriever = MediaMetadataRetriever()
        val audioExtractor = MediaExtractor()

        try {
            setRetrieverSource(context, retriever, uri)
            setExtractorSource(context, audioExtractor, uri)

            val audioTrackIndex = findTrackIndex(audioExtractor, "audio/")
            val audioFormat = if (audioTrackIndex >= 0) audioExtractor.getTrackFormat(audioTrackIndex) else null
            val audioMime = audioFormat?.getString(MediaFormat.KEY_MIME).orEmpty()
            val audioMuxCompatible = audioMime.equals("audio/mp4a-latm", ignoreCase = true) ||
                audioMime.equals("audio/mpeg", ignoreCase = true)

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (encW * encH * 5).coerceIn(2_500_000, 14_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            eglHelper = runCatching {
                EncoderSurfaceGlHelper(context, inputSurface, encW, encH, params, lut, lut2, lutsMap)
            }.getOrNull()

            muxer = MediaMuxer(tempOutFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerVideoTrack = -1
            var muxerAudioTrack = -1
            var muxerStarted = false
            var encodedVideoIdx = 0L
            var submittedVideoIdx = 0L
            var lastWrittenVideoPts = -1L

            val bufferInfo = MediaCodec.BufferInfo()

            fun drainVideoOutput(drainTimeoutUs: Long, expectEos: Boolean) {
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, drainTimeoutUs)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!expectEos) break else break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (audioMuxCompatible && audioFormat != null) {
                                muxerAudioTrack = runCatching { muxer.addTrack(audioFormat) }.getOrDefault(-1)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (outIdx >= 0) {
                        val encodedData = encoder.getOutputBuffer(outIdx)
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (encodedData != null && bufferInfo.size > 0 && muxerStarted && !isConfig) {
                            // Strictly stamp sequential monotonic PTS matching original duration so
                            // Surface uptime clocks (System.nanoTime) can NEVER bloat MP4 length to 1 hour.
                            val desiredPts = (encodedVideoIdx * frameStepUs).coerceAtMost(exactDurationUs)
                            val safePts = max(desiredPts, lastWrittenVideoPts + if (lastWrittenVideoPts < 0L) 0L else 1L)
                            bufferInfo.presentationTimeUs = safePts
                            lastWrittenVideoPts = safePts
                            encodedVideoIdx++
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(muxerVideoTrack, encodedData, bufferInfo)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }

            var lastGoodFrame: Bitmap? = null
            for (frameIdx in 0 until totalFrames) {
                if (isCancelled()) error("Export cancelled")
                val targetPtsUs = if (frameIdx == totalFrames - 1) exactDurationUs else frameIdx * frameStepUs
                val extracted = retriever.getScaledFrameAtTime(targetPtsUs, MediaMetadataRetriever.OPTION_CLOSEST, encW, encH)
                val frameBmp = if (extracted != null) {
                    val soft = ensureSoftwareArgb8888(extracted)
                    val sized = if (soft.width == encW && soft.height == encH) soft else Bitmap.createScaledBitmap(soft, encW, encH, true)
                    if (sized !== soft) soft.recycle()
                    if (soft !== extracted && !extracted.isRecycled) extracted.recycle()
                    lastGoodFrame?.recycle()
                    lastGoodFrame = sized
                    sized
                } else {
                    lastGoodFrame
                }

                if (frameBmp != null) {
                    val submitPtsUs = submittedVideoIdx * frameStepUs
                    if (eglHelper != null) {
                        eglHelper.drawFrame(frameBmp, submitPtsUs)
                    } else {
                        val graded = renderer.renderSync(
                            source = frameBmp,
                            params = params,
                            lut = lut,
                            splitBeforeX = -1f,
                            includeMaskOverlay = false,
                            lut2 = lut2,
                            timeSec = submitPtsUs / 1_000_000f,
                            lutsMap = lutsMap
                        )
                        val canvas: Canvas = inputSurface.lockHardwareCanvas()
                        try {
                            canvas.drawBitmap(graded, 0f, 0f, null)
                        } finally {
                            inputSurface.unlockCanvasAndPost(canvas)
                        }
                        if (graded !== frameBmp) graded.recycle()
                    }
                    submittedVideoIdx++
                }

                drainVideoOutput(drainTimeoutUs = 1_500L, expectEos = false)
                onProgress(((frameIdx + 1).toFloat() / totalFrames.toFloat()) * 0.90f)
            }
            lastGoodFrame?.recycle()

            encoder.signalEndOfInputStream()
            drainVideoOutput(drainTimeoutUs = 10_000L, expectEos = true)

            if (muxerStarted && muxerAudioTrack >= 0 && audioTrackIndex >= 0) {
                audioExtractor.selectTrack(audioTrackIndex)
                audioExtractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                var firstAudioPts = -1L
                var lastAudioPts = -1L
                val maxAudioUs = (if (lastWrittenVideoPts > 0L) lastWrittenVideoPts else exactDurationUs) + frameStepUs
                while (true) {
                    val sampleSize = audioExtractor.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    val rawPts = audioExtractor.sampleTime
                    if (rawPts >= 0L) {
                        if (firstAudioPts < 0L) firstAudioPts = rawPts
                        val normPts = rawPts - firstAudioPts
                        if (normPts > maxAudioUs) break
                        if (normPts > lastAudioPts) {
                            audioInfo.offset = 0
                            audioInfo.size = sampleSize
                            audioInfo.presentationTimeUs = normPts
                            val isSync = (audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                            audioInfo.flags = if (isSync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                            muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                            lastAudioPts = normPts
                        }
                    }
                    audioExtractor.advance()
                }
            }
            onProgress(1f)
        } finally {
            runCatching { eglHelper?.release() }
            runCatching { retriever.release() }
            runCatching { audioExtractor.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { inputSurface?.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }

        try {
            publishMp4ToMovies(context, tempOutFile)
        } finally {
            runCatching { tempOutFile.delete() }
        }
    }

    private fun ensureSoftwareArgb8888(bmp: Bitmap): Bitmap {
        val cfg = bmp.config
        if (cfg == Bitmap.Config.ARGB_8888 && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || cfg != Bitmap.Config.HARDWARE)) {
            return bmp
        }
        return bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun setRetrieverSource(context: Context, retriever: MediaMetadataRetriever, uri: Uri) {
        try {
            retriever.setDataSource(context, uri)
        } catch (_: Throwable) {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                retriever.setDataSource(pfd.fileDescriptor)
            } ?: error("Cannot open video URI")
        }
    }

    private fun setExtractorSource(context: Context, extractor: MediaExtractor, uri: Uri) {
        try {
            extractor.setDataSource(context, uri, null)
        } catch (_: Throwable) {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
            } ?: error("Cannot open video track")
        }
    }

    private fun publishMp4ToMovies(context: Context, srcFile: File): String {
        val fileName = "SeeLUT_video_${System.currentTimeMillis()}.mp4"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/SeeLUT")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val outUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Cannot create MediaStore video entry")
            resolver.openOutputStream(outUri)?.use { out ->
                srcFile.inputStream().use { it.copyTo(out) }
            } ?: error("Cannot open video output stream")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(outUri, values, null, null)
            "Movies/SeeLUT/$fileName"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "SeeLUT").apply { mkdirs() }
            val dst = File(dir, fileName)
            srcFile.copyTo(dst, overwrite = true)
            dst.absolutePath
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }
}

/**
 * Direct EGL14 Surface renderer pushing GLSL-graded video frames straight into MediaCodec's
 * Surface without glReadPixels readback, tagging exact presentation timestamps via EGLExt.
 */
private class EncoderSurfaceGlHelper(
    context: Context,
    surface: android.view.Surface,
    private val width: Int,
    private val height: Int,
    private val params: ColorGradeParams,
    private val lut1: Lut3D?,
    lut2: Lut3D?,
    private val lutsMap: Map<String, Lut3D> = emptyMap()
) {
    private val eglDisplay: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val eglContext: EGLContext
    private val eglSurface: EGLSurface
    private val prog = com.seelut.app.color.GlShaderHelpers.buildProgram(context, useOesVideo = false)
    private val nodeExecutor: NodeGraphGlExecutor? = if (!params.nodeWorkflow.isEffectivelyEmpty()) {
        runCatching { NodeGraphGlExecutor(context) }.getOrNull()
    } else null
    private val vao: Int
    private val vbo: Int
    private val sourceTex: Int
    private val curveTex: Int
    private val lutTex: Int
    private val lut2Tex: Int
    private val drawMaskTex: Int
    private val activeLut2: Lut3D? = if (params.lutStackEnabled) lut2 else null

    init {
        val ver = IntArray(2)
        check(EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) { "eglInitialize failed" }
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x0040,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val cnt = IntArray(1)
        check(EGL14.eglChooseConfig(eglDisplay, attrs, 0, cfgs, 0, 1, cnt, 0) && cnt[0] > 0) { "eglChooseConfig failed" }
        val cfg = cfgs[0]!!
        eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent failed" }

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

        val texIds = IntArray(5)
        GLES30.glGenTextures(5, texIds, 0)
        sourceTex = texIds[0]; curveTex = texIds[1]; lutTex = texIds[2]; lut2Tex = texIds[3]; drawMaskTex = texIds[4]
        listOf(sourceTex, curveTex, drawMaskTex).forEach { GlShaderHelpers.configureStandard2DTex(it) }
        listOf(lutTex, lut2Tex).forEach { GlShaderHelpers.configureStandard3DLutTex(it) }

        GlShaderHelpers.uploadCurveTexture(curveTex, params.buildCurveRgbaBytes())
        lut1?.let { GlShaderHelpers.uploadLut3DTexture(lutTex, it) }
        activeLut2?.let { GlShaderHelpers.uploadLut3DTexture(lut2Tex, it) }
        GlShaderHelpers.uploadDrawMaskTexture(
            drawMaskTex,
            params.effectiveMaskLayers().firstOrNull { it.type == MaskShapeType.DRAW }
        )
    }

    fun drawFrame(frameBmp: Bitmap, ptsUs: Long) {
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        val exec = nodeExecutor
        if (exec != null) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, frameBmp, 0)
            exec.renderGraph(
                pipeline2d = prog,
                targetVao = vao,
                isOesSource = false,
                sourceProgram = prog,
                sourceTexId = sourceTex,
                texMatrix = GlShaderHelpers.IDENTITY_MATRIX,
                targetFbo = 0,
                width = width,
                height = height,
                rootParams = params,
                lutsMap = lutsMap,
                fallbackLut1 = lut1,
                fallbackLut2 = activeLut2,
                splitPos = -1f,
                splitAxis = 0,
                includeMaskOverlay = false,
                highlightMatteBw = false,
                timeSec = ptsUs / 1_000_000f
            )
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsUs * 1000L)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            return
        }
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(prog.program)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTex)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, frameBmp, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curveTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut2Tex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, drawMaskTex)

        prog.bindUniforms(
            width = width,
            height = height,
            texMatrix = GlShaderHelpers.IDENTITY_MATRIX,
            params = params,
            lut = lut1,
            lut2 = activeLut2,
            splitPos = -1f,
            splitAxis = 0,
            includeMaskOverlay = false,
            timeSec = ptsUs / 1_000_000f
        )

        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsUs * 1000L)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    fun release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            GLES30.glDeleteTextures(5, intArrayOf(sourceTex, curveTex, lutTex, lut2Tex, drawMaskTex), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            GLES30.glDeleteProgram(prog.program)
            nodeExecutor?.release()
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
    }
}
