package com.sakanaclient.cloud.util

import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks

class MediaLinkParser(private val instagram: InstagramUrlParser) {
    fun extractAll(text: String): List<String> {
        val xiaohongshu = XiaohongshuLinks.linksIn(text).distinct().toList()
        val remainingText = xiaohongshu.fold(text) { remaining, url ->
            remaining.replace(url, " ".repeat(url.length))
        }
        return (instagram.extractAllInstagramUrls(remainingText) + xiaohongshu)
            .sortedBy { text.indexOf(it) }
    }

    fun extractForPreview(text: String): String? = XiaohongshuLinks.linksIn(text).firstOrNull()
        ?: text.takeIf(instagram::isValidInstagramUrl)

    fun extractFromSharedText(text: String): String? = XiaohongshuLinks.linksIn(text).firstOrNull()
        ?: instagram.extractInstagramUrlFromText(text)

    fun isInstagramStory(url: String): Boolean =
        XiaohongshuLinks.parse(url) == null && instagram.extractStoryInfo(url) != null

    fun displayId(url: String): String = XiaohongshuLinks.parse(url)?.let {
        XiaohongshuLinks.noteId(it) ?: it.pathSegments.lastOrNull(String::isNotEmpty)
    } ?: instagram.extractShortcode(url) ?: url.takeLast(11)
}
