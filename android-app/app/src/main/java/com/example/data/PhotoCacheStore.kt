package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

class PhotoCacheStore(private val context: Context) {

    private val cacheDir: File
        get() = File(context.filesDir, "photo_cache").apply { if (!exists()) mkdirs() }

    fun getCachedPhotoFile(photoId: String): File? {
        val file = File(cacheDir, "${sanitize(photoId)}.jpg")
        return if (file.exists() && file.length() > 0L) file else null
    }

    suspend fun savePhotoFromDataUrl(photoId: String, dataUrl: String): File? = withContext(Dispatchers.IO) {
        val bytes = decodeDataUrlToBytes(dataUrl) ?: return@withContext null
        val file = File(cacheDir, "${sanitize(photoId)}.jpg")
        file.writeBytes(bytes)
        file
    }

    suspend fun deleteCachedPhoto(photoId: String) = withContext(Dispatchers.IO) {
        val file = File(cacheDir, "${sanitize(photoId)}.jpg")
        if (file.exists()) file.delete()
    }

    /**
     * Compresses an image selected via Android Photo Picker or Camera to match the web app's
     * max 1080px JPEG (80% quality, falling back to 68% if base64 exceeds 420KB).
     */
    suspend fun compressUriToDataUrl(uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("No se pudo leer la imagen seleccionada.")

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)

        val maxDim = 1080
        var inSampleSize = 1
        while (boundsOpts.outWidth / inSampleSize > maxDim * 2 ||
            boundsOpts.outHeight / inSampleSize > maxDim * 2
        ) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        var bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: throw IllegalStateException("No se pudo procesar la imagen.")

        val rotation = readExifRotation(rawBytes)
        if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            bitmap = rotated
        }

        val w = bitmap.width
        val h = bitmap.height
        if (w > maxDim || h > maxDim) {
            val targetW: Int
            val targetH: Int
            if (w >= h) {
                targetW = maxDim
                targetH = ((h.toFloat() * maxDim) / w.toFloat()).roundToInt().coerceAtLeast(1)
            } else {
                targetH = maxDim
                targetW = ((w.toFloat() * maxDim) / h.toFloat()).roundToInt().coerceAtLeast(1)
            }
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled != bitmap) bitmap.recycle()
            bitmap = scaled
        }

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
        var dataUrl = "data:image/jpeg;base64,${Base64Codec.encode(out.toByteArray())}"
        if (dataUrl.length > 420_000) {
            out.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 68, out)
            dataUrl = "data:image/jpeg;base64,${Base64Codec.encode(out.toByteArray())}"
        }
        bitmap.recycle()
        dataUrl
    }

    fun decodeDataUrlToBytes(dataUrl: String): ByteArray? {
        val commaIdx = dataUrl.indexOf(',')
        val b64 = if (commaIdx >= 0) dataUrl.substring(commaIdx + 1) else dataUrl
        if (b64.isBlank()) return null
        return try {
            Base64Codec.decode(b64)
        } catch (_: Exception) {
            null
        }
    }

    private fun readExifRotation(rawBytes: ByteArray): Float {
        return try {
            val exif = ExifInterface(rawBytes.inputStream())
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }
    }

    private fun sanitize(id: String): String = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
}
