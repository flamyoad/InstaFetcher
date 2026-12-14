package com.sakanaclient.cloud.data.model

import kotlinx.serialization.Serializable

/** The media and metadata used by the preview and download flows. */
interface MediaPost {
    val filenameStem: String
    val mediaType: MediaType
    val displayUrl: String
    val videoUrl: String?
    val caption: String?
    val ownerUsername: String?
    val isCarousel: Boolean
    val carouselMedia: List<CarouselItem>
    val isLowResolution: Boolean get() = false
    val storyPreviewImageUrl: String? get() = null
}

@Serializable
data class CarouselItem(
    val displayUrl: String,
    val mediaType: MediaType,
    val videoUrl: String? = null
)

@Serializable
enum class MediaType {
    IMAGE,
    VIDEO,
    CAROUSEL
}

sealed class MediaResult {
    data class Success(val media: MediaPost) : MediaResult()
    data class Error(val message: String, val exception: Throwable? = null) : MediaResult()
    data object PreviewOnly : MediaResult() {
        const val message = "Skipped: Instagram returned only a low-resolution preview."
    }
    data object Loading : MediaResult()
}
