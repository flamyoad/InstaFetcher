package com.sakanaclient.cloud.domain.usecase

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Use case for downloading media and saving to device storage.
 */
class DownloadMediaUseCase(
    private val context: Context,
    private val httpClient: HttpClient
) {
    companion object {
        private const val TAG = "DownloadMediaUseCase"
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        private const val FOLDER_NAME = "SakanaClient"
    }

    /**
     * Downloads an image from URL and saves it to the device gallery.
     * 
     * @param imageUrl The URL of the image to download
     * @param filename The desired filename (without extension)
     * @return Result indicating success or failure
     */
    suspend fun downloadImage(imageUrl: String, filename: String): DownloadResult = withContext(Dispatchers.IO) {
        val referrer = XiaohongshuLinks.mediaReferrer(imageUrl)
        try {
            Log.d(TAG, "Downloading image: $filename")
            
            // Download the image
            val response = httpClient.get(imageUrl) {
                headers {
                    append(HttpHeaders.UserAgent, if (referrer == null) USER_AGENT else XiaohongshuLinks.MOBILE_USER_AGENT)
                    referrer?.let { append(HttpHeaders.Referrer, it) }
                }
            }
            
            if (!response.status.isSuccess()) {
                return@withContext DownloadResult.Error("Image download failed (HTTP ${response.status.value})")
            }
            if (referrer != null && response.headers[HttpHeaders.ContentType]?.startsWith("image/") != true) {
                return@withContext DownloadResult.Error("Xiaohongshu did not return an image. Fetch the post again.")
            }

            // Read all bytes first to ensure we have the full content
            val channel = response.bodyAsChannel()
            val buffer = ByteArrayOutputStream()
            channel.toInputStream().use { input ->
                input.copyTo(buffer)
            }
            val bytes = buffer.toByteArray()
            Log.d(TAG, "Downloaded ${bytes.size} bytes")
            
            if (bytes.isEmpty()) {
                return@withContext DownloadResult.Error("Downloaded 0 bytes - URL may be invalid or expired", null)
            }
            
            saveMedia(filename, isVideo = false) { output ->
                writeImage(bytes, output)
            }

            DownloadResult.Success(filename)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download image", e)
            DownloadResult.Error("Failed to download: ${e.message}", e)
        }
    }

    /**
     * Downloads a video from URL and saves it to the device gallery.
     */
    suspend fun downloadVideo(videoUrl: String, filename: String): DownloadResult = withContext(Dispatchers.IO) {
        val referrer = XiaohongshuLinks.mediaReferrer(videoUrl)
        try {
            val response = httpClient.get(videoUrl) {
                headers {
                    append(HttpHeaders.UserAgent, if (referrer == null) USER_AGENT else XiaohongshuLinks.MOBILE_USER_AGENT)
                    referrer?.let { append(HttpHeaders.Referrer, it) }
                }
            }
            
            if (!response.status.isSuccess()) {
                return@withContext DownloadResult.Error("Video download failed (HTTP ${response.status.value})")
            }
            val contentType = response.headers[HttpHeaders.ContentType]?.substringBefore(';')
            if (referrer != null && contentType !in setOf("video/mp4", "application/octet-stream")) {
                return@withContext DownloadResult.Error("Xiaohongshu did not return an MP4. Fetch the post again.")
            }

            response.bodyAsChannel().toInputStream().use { input ->
                saveMedia(filename, isVideo = true) { output -> input.copyTo(output) }
            }

            DownloadResult.Success(filename)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DownloadResult.Error("Failed to download video: ${e.message}", e)
        }
    }

    private fun writeImage(bytes: ByteArray, output: OutputStream) {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (bitmap == null) {
            output.write(bytes)
            return
        }

        try {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 100, output)) {
                throw IOException("Could not encode image")
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun saveMedia(filename: String, isVideo: Boolean, write: (OutputStream) -> Unit) {
        val fullName = if (isVideo) "$filename.mp4" else "$filename.jpg"
        val mimeType = if (isVideo) "video/mp4" else "image/jpeg"
        val directory = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fullName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/$FOLDER_NAME")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            saveToMediaStore(collection, values, write)
        } else {
            saveToExternalStorage(fullName, mimeType, directory, write)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(
        collection: Uri,
        values: ContentValues,
        write: (OutputStream) -> Unit
    ) {
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values)
            ?: throw IOException("Could not create gallery entry")

        try {
            val output = resolver.openOutputStream(uri)
                ?: throw IOException("Could not open gallery file for writing")
            output.use(write)
            val input = resolver.openInputStream(uri)
                ?: throw IOException("Could not verify the saved gallery file")
            input.use {
                if (it.read() == -1) throw IOException("Saved file is empty (0 bytes)")
            }

            val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, published, null, null) == 0) {
                throw IOException("Could not publish gallery file")
            }
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (cleanupError: Exception) {
                e.addSuppressed(cleanupError)
            }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveToExternalStorage(
        filename: String,
        mimeType: String,
        directory: String,
        write: (OutputStream) -> Unit
    ) {
        val appDir = File(Environment.getExternalStoragePublicDirectory(directory), FOLDER_NAME)
        val file = File(appDir, filename)
        appDir.mkdirs()
        try {
            FileOutputStream(file).use(write)
            if (file.length() == 0L) throw IOException("Saved file is empty (0 bytes)")
        } catch (e: Exception) {
            file.delete()
            throw e
        }

        android.media.MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf(mimeType),
            null
        )
    }
}

sealed class DownloadResult {
    data class Success(val filename: String) : DownloadResult()
    data class Error(val message: String, val exception: Throwable? = null) : DownloadResult()
}
