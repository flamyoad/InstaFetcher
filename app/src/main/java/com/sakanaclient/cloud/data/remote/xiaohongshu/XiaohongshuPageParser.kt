package com.sakanaclient.cloud.data.remote.xiaohongshu

import com.sakanaclient.cloud.data.model.CarouselItem
import com.sakanaclient.cloud.data.model.MediaPost
import com.sakanaclient.cloud.data.model.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException

internal object XiaohongshuPageParser {
    private val stateAssignment = Regex("""window\.__INITIAL_STATE__\s*=\s*(?=\{)""")
    private val stateTokens = Regex(""""(?:[^"\\]++|\\.)*+"|\bundefined\b""")
    private val codecs = listOf("h264", "h265", "av1")

    fun parse(html: String, noteId: String): MediaPost? {
        val start = stateAssignment.find(html)?.range?.last?.plus(1) ?: return null
        val end = html.indexOf("</script", start, ignoreCase = true)
        if (end == -1) return null
        val state = decodeObject(html.substring(start, end).trim().trimEnd(';')) ?: return null
        val desktopNote = state.obj("note")?.obj("noteDetailMap")?.obj(noteId)?.obj("note")
        val note = desktopNote ?: state.obj("noteData")?.obj("data")?.obj("noteData") ?: return null
        val returnedId = note.text("noteId") ?: note.text("id")
        if (returnedId != null && !returnedId.equals(noteId, ignoreCase = true)) return null

        val images = note.objects("imageList")
        val caption = listOfNotNull(note.text("title"), note.text("desc")).distinct()
            .joinToString("\n").takeIf(String::isNotEmpty)
        val user = note.obj("user")
        val owner = user?.text("nickname") ?: user?.text("nickName")
        val video = note.obj("video")
        if (note.text("type") == "video" || video != null) {
            val videoUrl = video?.let(::videoUrl)
                ?: throw IOException("No downloadable video was found in this Xiaohongshu post.")
            val cover = note.obj("cover")?.let(::imageUrl) ?: images.firstNotNullOfOrNull(::imageUrl)
            return XiaohongshuMedia(noteId, MediaType.VIDEO, cover.orEmpty(), videoUrl, caption, owner)
        }

        val photos = images.mapNotNull(::imageUrl).map { CarouselItem(it, MediaType.IMAGE) }
        val firstPhoto = photos.firstOrNull()
            ?: throw IOException("No downloadable photos were found in this Xiaohongshu post.")
        val carousel = photos.size > 1
        return XiaohongshuMedia(
            noteId, if (carousel) MediaType.CAROUSEL else MediaType.IMAGE, firstPhoto.displayUrl,
            caption = caption, ownerUsername = owner, carouselMedia = photos.takeIf { carousel }.orEmpty()
        )
    }

    private fun imageUrl(image: JsonObject): String? {
        val variants = image.objects("infoList")
        val preferred = variants.firstOrNull { it.text("imageScene") == "WB_DFT" }
        return sequenceOf(image.text("urlDefault"), preferred?.text("url"), image.text("url"), image.text("urlPre"))
            .plus(variants.asSequence().map { it.text("url") })
            .firstNotNullOfOrNull(XiaohongshuLinks::mediaUrl)
    }

    private fun videoUrl(video: JsonObject): String? {
        val mediaV2 = video.obj("mediaV2") ?: video.text("mediaV2")?.let(::decodeObject)
        val streams = listOfNotNull(video.obj("media")?.obj("stream"), video.obj("stream"), mediaV2?.obj("stream"))
        val streamUrl = codecs.asSequence().flatMap { codec ->
            streams.flatMap { it.objects(codec) }.sortedWith(
                compareByDescending<JsonObject> { it.text("format") == "mp4" }
                    .thenByDescending { it.text("height")?.toIntOrNull() ?: 0 }
            )
        }.filter { it.text("format") !in setOf("m3u8", "hls", "dash") }
            .firstNotNullOfOrNull { stream ->
                sequenceOf(stream.text("masterUrl"), stream.text("master_url"))
                    .plus((stream["backupUrls"] as? JsonArray).orEmpty().asSequence().map {
                        (it as? JsonPrimitive)?.contentOrNull
                    }).firstNotNullOfOrNull(::directVideoUrl)
            }
        val extraStreams = mediaV2?.obj("opaque1")
        return streamUrl ?: directVideoUrl(video.text("url"))
            ?: directVideoUrl(extraStreams?.text("hd_screencast_stream"))
            ?: directVideoUrl(extraStreams?.text("default_screencast_stream"))
    }

    private fun directVideoUrl(value: String?): String? = XiaohongshuLinks.mediaUrl(value)?.takeUnless {
        it.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
            it.substringBefore('?').endsWith(".mpd", ignoreCase = true)
    }

    private fun decodeObject(value: String): JsonObject? = try {
        Json.parseToJsonElement(stateTokens.replace(value) { token ->
            if (token.value == "undefined") "null" else token.value
        }) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun JsonObject.obj(key: String) = get(key) as? JsonObject
    private fun JsonObject.objects(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    private data class XiaohongshuMedia(
        val noteId: String,
        override val mediaType: MediaType,
        override val displayUrl: String,
        override val videoUrl: String? = null,
        override val caption: String? = null,
        override val ownerUsername: String? = null,
        override val carouselMedia: List<CarouselItem> = emptyList()
    ) : MediaPost {
        override val filenameStem: String get() = "xiaohongshu_$noteId"
        override val isCarousel: Boolean get() = carouselMedia.isNotEmpty()
    }
}
