package com.sakanaclient.cloud.data.model

import kotlinx.serialization.Serializable

/**
 * Represents media content extracted from an Instagram post.
 */
@Serializable
data class InstagramMedia(
    val shortcode: String,
    override val mediaType: MediaType,
    override val displayUrl: String,
    val thumbnailUrl: String? = null,
    override val videoUrl: String? = null,
    override val caption: String? = null,
    val timestamp: Long? = null,
    override val ownerUsername: String? = null,
    override val isCarousel: Boolean = false,
    override val carouselMedia: List<CarouselItem> = emptyList(),
    /**
     * Indicates if only a low-resolution thumbnail could be retrieved.
     * This happens when the embed is disabled for the post.
     */
    override val isLowResolution: Boolean = false,
    val isStory: Boolean = false
) : MediaPost {
    override val filenameStem: String get() = "instagram_$shortcode"

    override val storyPreviewImageUrl: String?
        get() = if (isStory && mediaType == MediaType.VIDEO) {
            displayUrl.takeIf { it.isNotBlank() } ?: thumbnailUrl?.takeIf { it.isNotBlank() }
        } else {
            null
        }
}
