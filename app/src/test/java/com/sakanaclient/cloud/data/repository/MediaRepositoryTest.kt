package com.sakanaclient.cloud.data.repository

import com.sakanaclient.cloud.data.model.InstagramMedia
import com.sakanaclient.cloud.data.model.MediaResult
import com.sakanaclient.cloud.data.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaRepositoryTest {
    private val preview = InstagramMedia(
        shortcode = "example",
        mediaType = MediaType.IMAGE,
        displayUrl = "https://cdn.example/preview.jpg",
        isLowResolution = true
    )

    @Test
    fun previewOnlyPostIsSkippedBeforeDownload() {
        assertEquals(MediaResult.PreviewOnly, preview.asDownloadResult())
    }

    @Test
    fun keepsNormalImagesStoriesAndVideosWithSmallThumbnails() {
        val downloadable = listOf(
            preview.copy(isLowResolution = false),
            preview.copy(isStory = true),
            preview.copy(mediaType = MediaType.VIDEO, videoUrl = "https://cdn.example/video.mp4")
        )
        for (media in downloadable) {
            assertEquals(MediaResult.Success(media), media.asDownloadResult())
        }
    }
}
