package com.sakanaclient.cloud.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLinkParserTest {
    private val parser = MediaLinkParser(InstagramUrlParser())
    private val noteLink = "https://www.xiaohongshu.com/explore/68a2a7c3000000001d013628?xsec_token=abc%2B&xsec_source=pc_share"

    @Test
    fun findsXiaohongshuShareLinksWithoutDroppingTheToken() {
        val shortLink = "http://xhslink.com/o/TestCode"
        assertEquals(shortLink, parser.extractForPreview("看看这篇笔记 $shortLink。打开小红书查看"))
        assertEquals(noteLink, parser.extractForPreview("看看 $noteLink。"))
    }

    @Test
    fun keepsInstagramDispatchAndMixedShareOrder() {
        val story = "https://www.instagram.com/stories/username/12345/"
        val reel = "https://www.instagram.com/reel/CJc24/"
        assertTrue(parser.isInstagramStory(story))
        assertFalse(parser.isInstagramStory(noteLink))
        assertEquals(listOf(reel, noteLink, story), parser.extractAll("$reel $noteLink $story $noteLink"))
        assertEquals(reel, parser.extractFromSharedText("Check this out: $reel?igsh=a"))
    }

    @Test
    fun ignoresLookalikesAndDoesNotExtractAnInstagramLinkInsideAnXhsQuery() {
        val nested = "$noteLink&extra=https://www.instagram.com/p/notTheSharedPost/"
        assertEquals(listOf(nested), parser.extractAll(nested))
        assertNull(parser.extractForPreview("https://notxiaohongshu.com/explore/68a2a7c3000000001d013628"))
        assertNull(parser.extractForPreview("https://www.xiaohongshu.com.example.com/explore/68a2a7c3000000001d013628"))
    }
}
