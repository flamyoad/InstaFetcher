package com.sakanaclient.cloud.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstagramUrlParserTest {
    private val parser = InstagramUrlParser()

    @Test
    fun extractsTheNumericStoryIdFromASharedLink() {
        val url = "https://www.instagram.com/stories/example.user/1234567890123456789/?igsh=abc"

        assertEquals("example.user" to "1234567890123456789", parser.extractStoryInfo(url))
        assertNull(parser.extractShortcode(url))
    }

    @Test
    fun rejectsHighlightAndMalformedStoryIds() {
        assertNull(parser.extractStoryInfo("https://www.instagram.com/stories/highlights/123/"))
        assertNull(parser.extractStoryInfo("https://www.instagram.com/stories/example/123x/"))
    }

    @Test
    fun keepsStoriesAndPostsInShareOrder() {
        val story = "https://www.instagram.com/stories/example/123/"
        val reel = "https://www.instagram.com/reel/ALink/"
        val post = "https://www.instagram.com/p/BLink/"

        assertEquals(listOf(story, reel, post), parser.extractAllInstagramUrls("($story) $reel $post $story"))
    }
}
