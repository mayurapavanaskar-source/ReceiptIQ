package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.sqrt

data class PreparedReceiptMedia(
    val savedFile: File,
    val originalFilename: String,
    val mimeType: String,
    val fileHash: String,
    val pages: List<Bitmap>,
    val qualityNote: String
)

/**
 * High-speed adaptive image and PDF preprocessor for ReceiptIQ:
 * - Preserves the original uploaded image/PDF untouched inside app storage
 * - Computes SHA-256 hash for instant duplicate OCR deduplication
 * - Corrects EXIF orientation
 * - Downscales oversized camera photos safely to max 1600px on the longest edge
 * - Evaluates brightness & contrast to apply lightweight contrast boost ONLY when needed
 * - Renders up to 4 PDF pages via Android PdfRenderer at legible DPI
 */
class ImagePreprocessor(private val context: Context) {

    fun archiveAndPrepare(uri: Uri, fallbackName: String? = null): PreparedReceiptMedia {
        val resolvedName = resolveDisplayName(uri) ?: fallbackName ?: "receipt_${System.currentTimeMillis()}.jpg"
        val resolvedMime = resolveMimeType(uri, resolvedName)

        val receiptsDir = File(context.filesDir, "receipts").apply { mkdirs() }
        val ext = when {
            resolvedMime.contains("pdf", ignoreCase = true) -> "pdf"
            resolvedMime.contains("png", ignoreCase = true) -> "png"
            resolvedMime.contains("webp", ignoreCase = true) -> "webp"
            else -> "jpg"
        }
        val targetFile = File(receiptsDir, "rcpt_${System.currentTimeMillis()}_${resolvedName.hashCode().toUInt()}.$ext")

        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                    output.write(buf, 0, read)
                }
            }
        } ?: throw IllegalStateException("Unable to read selected file: $resolvedName")

        val hashHex = digest.digest().joinToString("") { "%02x".format(it) }
        return prepareFromArchivedFile(targetFile, resolvedName, resolvedMime, hashHex)
    }

    fun prepareFromArchivedFile(
        file: File,
        originalFilename: String,
        mimeType: String,
        precomputedHash: String? = null
    ): PreparedReceiptMedia {
        if (!file.exists()) {
            throw IllegalStateException("Archived receipt file missing: ${file.name}")
        }
        val hashHex = precomputedHash ?: computeFileSha256(file)
        return if (mimeType.contains("pdf", ignoreCase = true) || file.extension.equals("pdf", ignoreCase = true)) {
            val pages = renderPdfPages(file, maxPages = 4, targetWidth = 1440)
            if (pages.isEmpty()) {
                throw IllegalStateException("PDF has no renderable pages.")
            }
            PreparedReceiptMedia(
                savedFile = file,
                originalFilename = originalFilename,
                mimeType = "application/pdf",
                fileHash = hashHex,
                pages = pages,
                qualityNote = "PDF rendered (${pages.size} page${if (pages.size > 1) "s" else ""})"
            )
        } else {
            val (bitmap, note) = decodeAndOptimizeImage(file, maxDimension = 1600)
            PreparedReceiptMedia(
                savedFile = file,
                originalFilename = originalFilename,
                mimeType = mimeType.ifBlank { "image/jpeg" },
                fileHash = hashHex,
                pages = listOf(bitmap),
                qualityNote = note
            )
        }
    }

    fun renderPreviewBitmap(filePath: String?, mimeType: String?): Bitmap? {
        if (filePath.isNullOrBlank()) return null
        val file = File(filePath)
        if (!file.exists()) return null
        return try {
            if (mimeType?.contains("pdf", ignoreCase = true) == true || file.extension.equals("pdf", ignoreCase = true)) {
                renderPdfPages(file, maxPages = 1, targetWidth = 1080).firstOrNull()
            } else {
                decodeAndOptimizeImage(file, maxDimension = 1280, enhanceContrast = false).first
            }
        } catch (_: Exception) {
            null
        }
    }

    fun renderThumbnailBitmap(filePath: String?, mimeType: String?): Bitmap? {
        if (filePath.isNullOrBlank()) return null
        val file = File(filePath)
        if (!file.exists()) return null
        return try {
            if (mimeType?.contains("pdf", ignoreCase = true) == true || file.extension.equals("pdf", ignoreCase = true)) {
                renderPdfPages(file, maxPages = 1, targetWidth = 280).firstOrNull()
            } else {
                decodeAndOptimizeImage(file, maxDimension = 280, enhanceContrast = false).first
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun decodeAndOptimizeImage(
        file: File,
        maxDimension: Int,
        enhanceContrast: Boolean = true
    ): Pair<Bitmap, String> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) {
            throw IllegalStateException("Unsupported or corrupted image file.")
        }

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: throw IllegalStateException("Failed to decode receipt image.")

        // 1. Apply EXIF orientation fix
        val exifOrientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val rotationDegrees = when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            bitmap = rotated
        }

        // 2. Smart resize if larger than maxDimension
        val longest = max(bitmap.width, bitmap.height)
        if (longest > maxDimension) {
            val scale = maxDimension.toFloat() / longest.toFloat()
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled != bitmap) bitmap.recycle()
            bitmap = scaled
        }

        if (!enhanceContrast) {
            return bitmap to "Preview ready"
        }

        // 3. Fast luminance/contrast assessment on sampled grid
        val (meanLuma, stdDev) = estimateLuminanceStats(bitmap)
        val needsBoost = stdDev < 46.0 || meanLuma < 105.0
        if (needsBoost) {
            val contrast = if (stdDev < 35.0) 1.32f else 1.18f
            val brightness = if (meanLuma < 105.0) 18f else 4f
            val enhanced = applyContrastBrightness(bitmap, contrast, brightness)
            bitmap.recycle()
            bitmap = enhanced
            return bitmap to "Enhanced contrast (luma=${meanLuma.toInt()}, sd=${stdDev.toInt()})"
        }

        return bitmap to "Clean scan (luma=${meanLuma.toInt()}, sd=${stdDev.toInt()})"
    }

    private fun estimateLuminanceStats(bitmap: Bitmap): Pair<Double, Double> {
        val stepX = (bitmap.width / 32).coerceAtLeast(1)
        val stepY = (bitmap.height / 32).coerceAtLeast(1)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val luma = 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)
                sum += luma
                sumSq += luma * luma
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0) return 128.0 to 50.0
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        return mean to sqrt(variance.coerceAtLeast(0.0))
    }

    private fun applyContrastBrightness(src: Bitmap, contrast: Float, brightness: Float): Bitmap {
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun renderPdfPages(file: File, maxPages: Int, targetWidth: Int): List<Bitmap> {
        val pages = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount.coerceAtMost(maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val width = targetWidth.coerceAtMost(1600)
                        val height = (page.height * scale).toInt().coerceIn(200, 2400)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bmp)
                        canvas.drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        pages.add(bmp)
                    }
                }
            }
        }
        return pages
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun resolveMimeType(uri: Uri, filename: String): String {
        val fromResolver = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
        if (!fromResolver.isNullOrBlank()) return fromResolver
        return when {
            filename.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
            filename.endsWith(".png", ignoreCase = true) -> "image/png"
            filename.endsWith(".webp", ignoreCase = true) -> "image/webp"
            else -> "image/jpeg"
        }
    }
}
