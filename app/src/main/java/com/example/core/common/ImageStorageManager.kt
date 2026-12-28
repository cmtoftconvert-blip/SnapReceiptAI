package com.example.core.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class ImageQualityAssessment(
    val isReadable: Boolean,
    val warningMessage: String? = null
)

class ImageStorageManager(private val context: Context) {
    private val receiptsDir: File
        get() = File(context.filesDir, "receipts").apply { if (!exists()) mkdirs() }

    private val capturesDir: File
        get() = File(context.cacheDir, "captures").apply { if (!exists()) mkdirs() }

    fun createTempCaptureFile(): File {
        return File(capturesDir, "capture_${UUID.randomUUID()}.jpg")
    }

    suspend fun importAndSavePrivateImage(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeNormalizedBitmap(uri)
                ?: throw IllegalStateException("Unable to decode selected receipt image.")
            val scaled = scaleDownIfNeeded(bitmap, maxDimension = 2048)
            val dest = File(receiptsDir, "receipt_${UUID.randomUUID()}.jpg")
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (scaled !== bitmap) bitmap.recycle()
            scaled.recycle()
            dest.absolutePath
        }
    }

    suspend fun saveBitmapPrivately(bitmap: Bitmap): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val scaled = scaleDownIfNeeded(bitmap, maxDimension = 2048)
            val dest = File(receiptsDir, "receipt_${UUID.randomUUID()}.jpg")
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (scaled !== bitmap) scaled.recycle()
            dest.absolutePath
        }
    }

    suspend fun rotateImage90(imagePath: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(imagePath)
            val src = BitmapFactory.decodeFile(file.absolutePath)
                ?: throw IllegalStateException("Receipt image could not be opened.")
            val matrix = Matrix().apply { postRotate(90f) }
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            FileOutputStream(file).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            src.recycle()
            rotated.recycle()
            file.absolutePath
        }
    }

    suspend fun enhanceReadability(imagePath: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(imagePath)
            val src = BitmapFactory.decodeFile(file.absolutePath)
                ?: throw IllegalStateException("Receipt image could not be opened.")
            val enhanced = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(enhanced)
            val paint = Paint().apply {
                val contrast = 1.32f
                val brightness = -25f
                val cm = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, brightness,
                        0f, contrast, 0f, 0f, brightness,
                        0f, 0f, contrast, 0f, brightness,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                colorFilter = ColorMatrixColorFilter(cm)
            }
            canvas.drawBitmap(src, 0f, 0f, paint)
            FileOutputStream(file).use { out ->
                enhanced.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            src.recycle()
            enhanced.recycle()
            file.absolutePath
        }
    }

    suspend fun cropNormalized(
        imagePath: String,
        leftFraction: Float,
        topFraction: Float,
        rightFraction: Float,
        bottomFraction: Float
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(imagePath)
            val src = BitmapFactory.decodeFile(file.absolutePath)
                ?: throw IllegalStateException("Receipt image could not be opened.")
            val x = (leftFraction.coerceIn(0f, 0.9f) * src.width).toInt()
            val y = (topFraction.coerceIn(0f, 0.9f) * src.height).toInt()
            val right = (rightFraction.coerceIn(0.1f, 1f) * src.width).toInt()
            val bottom = (bottomFraction.coerceIn(0.1f, 1f) * src.height).toInt()
            val cropW = (right - x).coerceAtLeast(64).coerceAtMost(src.width - x)
            val cropH = (bottom - y).coerceAtLeast(64).coerceAtMost(src.height - y)
            val cropped = Bitmap.createBitmap(src, x, y, cropW, cropH)
            FileOutputStream(file).use { out ->
                cropped.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            src.recycle()
            cropped.recycle()
            file.absolutePath
        }
    }

    suspend fun assessQuality(imagePath: String): ImageQualityAssessment = withContext(Dispatchers.IO) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, options)
        if (options.outWidth < 400 || options.outHeight < 400) {
            return@withContext ImageQualityAssessment(
                isReadable = false,
                warningMessage = "This image is low resolution. Retaking a closer photo may improve accuracy, or you can continue."
            )
        }
        val sampleOpts = BitmapFactory.Options().apply { inSampleSize = 8 }
        val bmp = BitmapFactory.decodeFile(imagePath, sampleOpts) ?: return@withContext ImageQualityAssessment(true)
        var lumaSum = 0L
        var count = 0
        for (px in 0 until bmp.width step 2) {
            for (py in 0 until bmp.height step 2) {
                val pixel = bmp.getPixel(px, py)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                lumaSum += (299 * r + 587 * g + 114 * b) / 1000
                count++
            }
        }
        bmp.recycle()
        val avgLuma = if (count > 0) lumaSum / count else 128L
        return@withContext if (avgLuma < 45L) {
            ImageQualityAssessment(
                isReadable = false,
                warningMessage = "Lighting appears dim. Consider retaking with flash or tapping Enhance before continuing."
            )
        } else {
            ImageQualityAssessment(isReadable = true)
        }
    }

    suspend fun computeSha256(imagePaths: List<String>): String? = withContext(Dispatchers.IO) {
        if (imagePaths.isEmpty()) return@withContext null
        runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            imagePaths.forEach { path ->
                val file = File(path)
                if (file.exists()) {
                    file.inputStream().use { input ->
                        val buffer = ByteArray(8192)
                        var read = input.read(buffer)
                        while (read > 0) {
                            digest.update(buffer, 0, read)
                            read = input.read(buffer)
                        }
                    }
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    suspend fun deleteImages(paths: List<String>) = withContext(Dispatchers.IO) {
        paths.forEach { path ->
            runCatching { File(path).delete() }
        }
    }

    suspend fun clearAllPrivateReceiptImages() = withContext(Dispatchers.IO) {
        runCatching {
            receiptsDir.listFiles()?.forEach { it.delete() }
            capturesDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun decodeNormalizedBitmap(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 2048, 2048)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use { input ->
            ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return rawBitmap
        }
        val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (rotated !== rawBitmap) rawBitmap.recycle()
        return rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        if (height > reqH || width > reqW) {
            val halfH = height / 2
            val halfW = width / 2
            while ((halfH / inSampleSize) >= reqH && (halfW / inSampleSize) >= reqW) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
