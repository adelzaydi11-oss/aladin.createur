package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private const val TAG = "DeviceMediaHelper"
private const val PHOTOS_DIR_NAME = "lumina_photos"

object DeviceMediaHelper {

    private fun photosDir(context: Context): File {
        val dir = File(context.filesDir, PHOTOS_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun localPhotoFile(context: Context, fileName: String): File? {
        if (fileName.isBlank() || fileName.contains("..") || fileName.contains("/")) return null
        val file = File(photosDir(context), fileName)
        return if (file.exists()) file else null
    }

    suspend fun saveBitmapLocally(context: Context, photoId: String, bitmap: Bitmap): String =
        withContext(Dispatchers.IO) {
            val safeId = photoId.replace(Regex("[^a-zA-Z0-9_\\-]"), "")
            val fileName = "${safeId}.png"
            val target = File(photosDir(context), fileName)
            FileOutputStream(target).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            fileName
        }

    suspend fun loadBitmapLocally(context: Context, fileName: String): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = localPhotoFile(context, fileName) ?: return@withContext null
            try {
                BitmapFactory.decodeFile(file.absolutePath)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode local photo: $fileName", e)
                null
            }
        }

    suspend fun deleteLocalPhoto(context: Context, fileName: String) = withContext(Dispatchers.IO) {
        localPhotoFile(context, fileName)?.delete()
    }

    suspend fun decodeScaledBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1280
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) return@withContext null

            var sampleSize = 1
            while (
                boundsOptions.outWidth / sampleSize > maxDimension * 2 ||
                boundsOptions.outHeight / sampleSize > maxDimension * 2
            ) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@withContext null

            val maxSide = maxOf(decoded.width, decoded.height)
            if (maxSide <= maxDimension) return@withContext decoded

            val scale = maxDimension.toFloat() / maxSide.toFloat()
            val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
            val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode bitmap from uri", e)
            null
        }
    }

    suspend fun saveBitmapToGallery(
        context: Context,
        bitmap: Bitmap,
        displayTitle: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val safeTitle = displayTitle
                .replace(Regex("[^a-zA-Z0-9_\\- ]"), "")
                .trim()
                .take(40)
                .ifBlank { "lumina_photo" }
            val fileName = "Lumina_${safeTitle}_${System.currentTimeMillis()}.png"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/Lumina"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext Result.failure(IllegalStateException("Unable to create gallery entry"))

            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("Failed to write PNG bytes")
                }
            } ?: throw IllegalStateException("Unable to open gallery output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val completeValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, completeValues, null, null)
            }
            Result.success(uri)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save image to gallery", e)
            Result.failure(e)
        }
    }

    fun sharePhoto(context: Context, fileName: String, caption: String): Boolean {
        val file = localPhotoFile(context, fileName) ?: return false
        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                if (caption.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, caption)
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Send Lumina photo")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share photo", e)
            false
        }
    }

    fun shareText(context: Context, subject: String, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, subject)
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
