package com.sakanaclient.cloud.domain.usecase

import com.sakanaclient.cloud.data.model.MediaResult
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuService
import com.sakanaclient.cloud.data.repository.MediaRepository

/**
 * Resolves a supported post link into downloadable media.
 */
class ExtractMediaUrlUseCase(
    private val mediaRepository: MediaRepository,
    private val xiaohongshuService: XiaohongshuService
) {
    suspend operator fun invoke(url: String): MediaResult {
        if (url.isBlank()) {
            return MediaResult.Error("URL cannot be empty")
        }
        XiaohongshuLinks.parse(url)?.let { return xiaohongshuService.fetch(it) }
        return mediaRepository.fetchMediaFromUrl(url)
    }
}
