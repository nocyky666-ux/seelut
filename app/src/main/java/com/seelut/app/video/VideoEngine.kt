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
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.seelut.app.R
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.GlesColorRenderer
import com.seelut.app.color.Lut3D
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

data class VideoMetadata(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDeg: Int,
    val fps: Int
)

object VideoEngine {

    fun readMetadata(context: Context, uri: Uri?): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            setDataSource(context, retriever, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 2000L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 480
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()?.roundToInt()?.coerceIn(15, 60) ?: 30
            VideoMetadata(durationMs.coerceAtLeast(100L), w, h, rot, fps)
        } catch (_: Throwable) {
            VideoMetadata(2000L, 640, 480, 0, 30)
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
        val retriever = MediaMetadataRetriever()
        return try {
            setDataSource(context, retriever, uri)
            val option = if (exact) {
                MediaMetadataRetriever.OPTION_CLOSEST
            } else {
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            }
            val timeUs = (positionMs.coerceAtLeast(0L)) * 1000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(timeUs, option, maxDim, maxDim)
            } else {
                val bmp = retriever.getFrameAtTime(timeUs, option) ?: return null
                downscale(bmp, maxDim)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Exports graded + masked video frames through the exact same GLES shader pipeline
     * into an H.264 MP4 with original audio track preserved.
     */
    fun exportGradedMp4(
        context: Context,
        uri: Uri?,
        renderer: GlesColorRenderer,
        params: ColorGradeParams,
        lut: Lut3D?,
        onProgress: (Float) -> Unit
    ): Result<String> = runCatching {
        val meta = readMetadata(context, uri)
        val uprightW = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.height else meta.width
        val uprightH = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.width else meta.height

        // Align output dimensions to even multiples of 16 and cap at 1080p for encoder compatibility
        val maxEdge = 1080
        val scale = if (max(uprightW, uprightH) > maxEdge) maxEdge.toFloat() / max(uprightW, uprightH) else 1f
        val encW = (((uprightW * scale).roundToInt()) / 16 * 16).coerceAtLeast(256)
        val encH = (((uprightH * scale).roundToInt()) / 16 * 16).coerceAtLeast(256)
        val fps = meta.fps.coerceIn(24, 30)
        val totalFrames = ((meta.durationMs / 1000.0) * fps).roundToInt().coerceIn(2, 900)

        val tempOutFile = File(context.cacheDir, "seelut_export_${System.currentTimeMillis()}.mp4")
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var inputSurface: android.view.Surface? = null
        val retriever = MediaMetadataRetriever()
        val audioExtractor = MediaExtractor()

        try {
            setDataSource(context, retriever, uri)
            setExtractorSource(context, audioExtractor, uri)

            val audioTrackIndex = findTrackIndex(audioExtractor, "audio/")
            val audioFormat = if (audioTrackIndex >= 0) audioExtractor.getTrackFormat(audioTrackIndex) else null

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (encW * encH * 5).coerceIn(2_000_000, 14_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(tempOutFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerVideoTrack = -1
            var muxerAudioTrack = -1
            var muxerStarted = false

            val bufferInfo = MediaCodec.BufferInfo()
            val frameStepUs = 1_000_000L / fps

            for (frameIdx in 0 until totalFrames) {
                val timeUs = frameIdx * frameStepUs
                val rawFrame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, encW, encH)
                } else {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                }
                if (rawFrame != null) {
                    val sized = Bitmap.createScaledBitmap(rawFrame, encW, encH, true)
                    val graded = renderer.renderSync(
                        source = sized,
                        params = params,
                        lut = lut,
                        splitBeforeX = -1f,
                        includeMaskOverlay = false
                    )
                    val canvas: Canvas = inputSurface.lockCanvas(null)
                    try {
                        canvas.drawBitmap(graded, 0f, 0f, null)
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    if (sized !== rawFrame) sized.recycle()
                    if (graded !== sized) graded.recycle()
                    rawFrame.recycle()
                }

                // Drain encoder packets
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 2_000)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (audioFormat != null) {
                                muxerAudioTrack = runCatching { muxer.addTrack(audioFormat) }.getOrDefault(-1)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (outIdx >= 0) {
                        val encodedData = encoder.getOutputBuffer(outIdx)
                        if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                bufferInfo.presentationTimeUs = timeUs
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(muxerVideoTrack, encodedData, bufferInfo)
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
                onProgress((frameIdx + 1).toFloat() / totalFrames.toFloat() * 0.9f)
            }

            encoder.signalEndOfInputStream()
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !muxerStarted) {
                    muxerVideoTrack = muxer.addTrack(encoder.outputFormat)
                    if (audioFormat != null) {
                        muxerAudioTrack = runCatching { muxer.addTrack(audioFormat) }.getOrDefault(-1)
                    }
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val encodedData = encoder.getOutputBuffer(outIdx)
                    if (encodedData != null && bufferInfo.size > 0 && muxerStarted &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(muxerVideoTrack, encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }

            // Copy original audio track cleanly if present
            if (muxerStarted && muxerAudioTrack >= 0 && audioTrackIndex >= 0) {
                audioExtractor.selectTrack(audioTrackIndex)
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    val sampleSize = audioExtractor.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = audioExtractor.sampleTime
                    @Suppress("DEPRECATION")
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                    audioExtractor.advance()
                }
            }
            onProgress(1f)
        } finally {
            runCatching { retriever.release() }
            runCatching { audioExtractor.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { inputSurface?.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }

        val savedLabel = publishMp4ToMovies(context, tempOutFile)
        tempOutFile.delete()
        savedLabel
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

    private fun setDataSource(context: Context, retriever: MediaMetadataRetriever, uri: Uri?) {
        if (uri == null) {
            context.resources.openRawResourceFd(R.raw.sample_clip).use { afd ->
                retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
        } else {
            retriever.setDataSource(context, uri)
        }
    }

    private fun setExtractorSource(context: Context, extractor: MediaExtractor, uri: Uri?) {
        if (uri == null) {
            context.resources.openRawResourceFd(R.raw.sample_clip).use { afd ->
                extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
        } else {
            extractor.setDataSource(context, uri, null)
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun downscale(bmp: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bmp.width, bmp.height)
        if (longest <= maxDim) return bmp
        val s = maxDim.toFloat() / longest
        val nw = (bmp.width * s).roundToInt().coerceAtLeast(1)
        val nh = (bmp.height * s).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, nw, nh, true)
    }
}
