package com.sakanaclient.cloud.data.repository

import android.util.Log
import com.sakanaclient.cloud.data.model.InstagramMedia
import com.sakanaclient.cloud.data.model.MediaResult
import com.sakanaclient.cloud.data.model.MediaType
import com.sakanaclient.cloud.data.remote.InstagramService
import com.sakanaclient.cloud.util.InstagramUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun InstagramMedia.asDownloadResult(): MediaResult =
    if (isLowResolution && mediaType == MediaType.IMAGE && !isStory) {
        MediaResult.PreviewOnly
    } else {
        MediaResult.Success(this)
    }

class MediaRepository(
    private val instagramService: InstagramService,
    private val urlParser: InstagramUrlParser
) {
    companion object {
        private const val TAG = "MediaRepository"
    }

    /**
     * Fetches Instagram media from a URL.
     * 
     * @param url The full Instagram URL (e.g., https://www.instagram.com/p/ABC123/)
     * @return MediaResult containing either the media data or an error
     */
    suspend fun fetchMediaFromUrl(url: String): MediaResult = withContext(Dispatchers.IO) {
        try {
            val story = urlParser.extractStoryInfo(url)
            val media = if (story != null) {
                instagramService.fetchStory(story.second)
            } else {
                val shortcode = urlParser.extractShortcode(url)
                    ?: return@withContext MediaResult.Error("Invalid Instagram URL. Could not extract post ID.")
                instagramService.fetchMedia(shortcode)
            }
            media.asDownloadResult()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching media", e)
            MediaResult.Error(
                message = "Failed to fetch media: ${e.message ?: "Unknown error"}",
                exception = e
            )
        }
    }

    /**
     * Fetches Instagram media by shortcode.
     */
    suspend fun fetchMediaByShortcode(shortcode: String): MediaResult = withContext(Dispatchers.IO) {
        try {
            val media = instagramService.fetchMedia(shortcode)
            media.asDownloadResult()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MediaResult.Error(
                message = "Failed to fetch media: ${e.message ?: "Unknown error"}",
                exception = e
            )
        }
    }
}
