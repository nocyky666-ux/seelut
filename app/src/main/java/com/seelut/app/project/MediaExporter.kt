package com.seelut.app.project

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

enum class ExportImageFormat(val label: String, val mimeType: String, val ext: String) {
    JPG("JPEG (95%)", "image/jpeg", "jpg"),
    PNG("PNG (Lossless)", "image/png", "png"),
    WEBP("WebP (95%)", "image/webp", "webp")
}

data class HistogramData(
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray,
    val luma: FloatArray
)

object MediaExporter {

    fun loadOrientedBitmap(context: Context, uri: Uri?, drawableRes: Int, maxDim: Int): Bitmap {
        if (uri == null) {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val raw = BitmapFactory.decodeResource(context.resources, drawableRes, opts)
            return downscaleIfNeeded(raw, maxDim)
        }
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        var sample = 1
        if (maxDim > 0 && boundsOpts.outWidth > 0 && boundsOpts.outHeight > 0) {
            val longest = max(boundsOpts.outWidth, boundsOpts.outHeight)
            while (longest / (sample * 2) >= maxDim) {
                sample *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: BitmapFactory.decodeResource(context.resources, drawableRes)

        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val rotated = applyExifOrientation(decoded, orientation)
        return downscaleIfNeeded(rotated, maxDim)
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

    fun computeHistogram(bitmap: Bitmap): HistogramData {
        val w = bitmap.width
        val h = bitmap.height
        val step = max(1, (w * h) / 40_000)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val rBins = IntArray(256)
        val gBins = IntArray(256)
        val bBins = IntArray(256)
        val lBins = IntArray(256)
        var maxCount = 1
        var i = 0
        while (i < pixels.size) {
            val p = pixels[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val l = (0.2126f * r + 0.7152f * g + 0.0722f * b).roundToInt().coerceIn(0, 255)
            rBins[r]++
            gBins[g]++
            bBins[b]++
            lBins[l]++
            maxCount = maxOf(maxCount, rBins[r], gBins[g], bBins[b], lBins[l])
            i += step
        }
        val norm = maxCount.toFloat()
        return HistogramData(
            r = FloatArray(256) { rBins[it] / norm },
            g = FloatArray(256) { gBins[it] / norm },
            b = FloatArray(256) { bBins[it] / norm },
            luma = FloatArray(256) { lBins[it] / norm }
        )
    }
}
