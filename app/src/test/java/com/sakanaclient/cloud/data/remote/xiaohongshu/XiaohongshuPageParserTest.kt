package com.sakanaclient.cloud.data.remote.xiaohongshu

import com.sakanaclient.cloud.data.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class XiaohongshuPageParserTest {
    private val noteId = "68a2a7c3000000001d013628"

    @Test
    fun parsesDesktopCarouselInOrder() {
        val html = page("""{"note":{"noteDetailMap":{"$noteId":{"note":{
            "type":"normal","desc":"undefined is part of the caption",
            "ignoreThis":undefined,"imageList":[
                {"urlDefault":"http://sns-webpic.xhscdn.com/first"},
                {"infoList":[{"imageScene":"WB_DFT","url":"//sns-webpic.xhscdn.com/second"}]}
            ]
        }}}}}""")
        val media = requireNotNull(XiaohongshuPageParser.parse(html, noteId))

        assertEquals(MediaType.CAROUSEL, media.mediaType)
        assertEquals("undefined is part of the caption", media.caption)
        assertEquals("xiaohongshu_$noteId", media.filenameStem)
        assertEquals(
            listOf("https://sns-webpic.xhscdn.com/first", "https://sns-webpic.xhscdn.com/second"),
            media.carouselMedia.map { it.displayUrl }
        )
    }

    @Test
    fun parsesSinglePhotoFromMobileRedNotePage() {
        val html = mobileNote(""""type":"normal","imageList":[{"url":"//sns-web-i10.rednotecdn.com/photo"}]""")
        val media = requireNotNull(XiaohongshuPageParser.parse(html, noteId))

        assertEquals(MediaType.IMAGE, media.mediaType)
        assertEquals("https://sns-web-i10.rednotecdn.com/photo", media.displayUrl)
    }

    @Test
    fun parsesMobileVideoAndPreservesSignedQuery() {
        val html = mobileNote("""
            "type":"video","imageList":[{"url":"https://sns-web-i10.rednotecdn.com/cover"}],
            "video":{"media":{"stream":{"h264":[
                {"format":"m3u8","height":1920,"masterUrl":"https://sns-v11.rednotecdn.com/index.m3u8"},
                {"format":"mp4","height":720,"masterUrl":"http:\/\/sns-v11.rednotecdn.com\/video.mp4?sign=test%2Bvalue&t=42"}
            ]}}}
        """)
        val media = requireNotNull(XiaohongshuPageParser.parse(html, noteId))

        assertEquals(MediaType.VIDEO, media.mediaType)
        assertEquals("https://sns-v11.rednotecdn.com/video.mp4?sign=test%2Bvalue&t=42", media.videoUrl)
        assertEquals("https://sns-web-i10.rednotecdn.com/cover", media.displayUrl)
    }

    @Test(expected = IOException::class)
    fun doesNotTreatVideoCoverAsDownloadableVideo() {
        XiaohongshuPageParser.parse(mobileNote("""
            "type":"video","video":{},"imageList":[{"url":"https://sns-webpic.xhscdn.com/cover"}]
        """), noteId)
    }

    @Test
    fun rejectsUnrelatedNoteAndMissingPageState() {
        assertNull(XiaohongshuPageParser.parse(mobileNote(""""type":"normal"""), "0".repeat(24)))
        assertNull(XiaohongshuPageParser.parse("<html>Login required</html>", noteId))
    }

    private fun page(state: String) = "<script>window.__INITIAL_STATE__ = $state;</script>"

    private fun mobileNote(fields: String) = page("""{"noteData":{"data":{"noteData":{"noteId":"$noteId",$fields}}}}""")
}
