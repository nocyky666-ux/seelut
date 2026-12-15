package com.seelut.app.project

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class ExportImageFormat(val label: String, val mimeType: String, val ext: String) {
    JPG("JPEG (95%)", "image/jpeg", "jpg"),
    PNG("PNG (Lossless)", "image/png", "png"),
    WEBP("WebP (95%)", "image/webp", "webp")
}

object ThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8L).toInt().coerceIn(8 * 1024 * 1024, 40 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(key: String): Bitmap? = cache.get(key)?.takeIf { !it.isRecycled }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) cache.put(key, bitmap)
    }

    fun invalidatePrefix(prefix: String) {
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }
}

object MediaExporter {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "mkv", "webm", "3gp", "avi", "m4v", "mts", "m2ts", "flv")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "dng", "tiff", "tif")

    fun detectIsVideoMedia(context: Context, uri: Uri, displayName: String?): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US) }.getOrDefault("")
        if (mime.startsWith("video/")) return true
        if (mime.startsWith("image/")) return false

        val ext = (displayName ?: uri.lastPathSegment.orEmpty()).substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in VIDEO_EXTENSIONS) return true
        if (ext in IMAGE_EXTENSIONS) return false

        // Deep inspect container metadata when extension/MIME are ambiguous (e.g. generic document providers)
        return runCatching {
            val ret = MediaMetadataRetriever()
            try {
                ret.setDataSource(context, uri)
                val hasVid = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                val dur = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                hasVid.equals("yes", ignoreCase = true) || dur > 0L
            } finally {
                ret.release()
            }
        }.getOrDefault(false)
    }

    fun loadUserBitmap(context: Context, uri: Uri?, maxDim: Int): Bitmap? {
        if (uri == null) return null
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sample = 1
            if (maxDim > 0) {
                val longest = max(boundsOpts.outWidth, boundsOpts.outHeight)
                while (longest / (sample * 2) >= maxDim) sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val rotated = applyExifOrientation(decoded, orientation)
            downscaleIfNeeded(rotated, maxDim)
        }.getOrNull()
    }

    /**
     * Generates a clean technical Rec.709 color calibration chart for previewing LUT transforms
     * before a user selects a personal reference photo.
     */
    fun createCalibrationChartBitmap(width: Int = 360, height: Int = 240): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val w = width.toFloat()
        val h = height.toFloat()

        // Smooth tonal sky-to-warm horizon gradient background
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xFF2B4C7E.toInt(), 0xFF567D9A.toInt(), 0xFFD9986A.toInt(), 0xFF28201E.toInt()),
            floatArrayOf(0f, 0.38f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Color Checker patches (Skin light/dark, Foliage, Sky blue, Cyan, Magenta, Red, Green, Blue, Yellow)
        val swatches = intArrayOf(
            0xFFD69F83.toInt(), 0xFF8C5A45.toInt(), 0xFF4F7942.toInt(), 0xFF4277A8.toInt(),
            0xFF39B5AA.toInt(), 0xFFC44D80.toInt(), 0xFFD63B3B.toInt(), 0xFF4CA64C.toInt(),
            0xFF3B6FD6.toInt(), 0xFFE3C038.toInt()
        )
        val cols = 5
        val margin = w * 0.08f
        val gap = w * 0.025f
        val cellW = (w - margin * 2f - gap * (cols - 1)) / cols
        val cellH = h * 0.21f
        for (i in swatches.indices) {
            val r = i / cols
            val c = i % cols
            val x0 = margin + c * (cellW + gap)
            val y0 = h * 0.16f + r * (cellH + gap)
            paint.color = swatches[i]
            canvas.drawRoundRect(x0, y0, x0 + cellW, y0 + cellH, 10f, 10f, paint)
        }

        // Bottom 11-step Grayscale Exposure Wedge (IRE 0 -> 100)
        val steps = 11
        val stepW = (w - margin * 2f) / steps
        val wedgeTop = h * 0.72f
        val wedgeBot = h * 0.88f
        for (i in 0 until steps) {
            val v = ((i / (steps - 1f)) * 255f).roundToInt().coerceIn(0, 255)
            paint.color = Color.rgb(v, v, v)
            canvas.drawRect(margin + i * stepW, wedgeTop, margin + (i + 1) * stepW, wedgeBot, paint)
        }
        return bmp
    }

    private fun downscaleIfNeeded(bmp: Bitmap, maxDim: Int): Bitmap {
        if (maxDim <= 0) return bmp
        val longest = max(bmp.width, bmp.height)
        if (longest <= maxDim) return bmp
        val scale = maxDim.toFloat() / longest
        val nw = (bmp.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (bmp.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, nw, nh, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    @Suppress("DEPRECATION")
    fun saveImageToGallery(
        context: Context,
        bitmap: Bitmap,
        format: ExportImageFormat,
        baseName: String
    ): Result<String> = runCatching {
        val fileName = "${baseName}_${System.currentTimeMillis()}.${format.ext}"
        val compressFormat = when (format) {
            ExportImageFormat.JPG -> Bitmap.CompressFormat.JPEG
            ExportImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ExportImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
        }
        val quality = if (format == ExportImageFormat.PNG) 100 else 95

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SeeLUT")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Cannot create MediaStore entry")
            resolver.openOutputStream(uri)?.use { out ->
                check(bitmap.compress(compressFormat, quality, out)) { "Bitmap compression failed" }
            } ?: error("Cannot open output stream")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Pictures/SeeLUT/$fileName"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "SeeLUT")
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { out ->
                check(bitmap.compress(compressFormat, quality, out)) { "Bitmap compression failed" }
            }
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(format.mimeType), null)
            outFile.absolutePath
        }
    }
}
