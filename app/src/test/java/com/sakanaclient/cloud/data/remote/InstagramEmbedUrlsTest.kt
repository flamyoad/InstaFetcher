package com.sakanaclient.cloud.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class InstagramEmbedUrlsTest {
    @Test
    fun decodesNestedJsonWithoutChangingTheSignatureOrExpiry() {
        val html = """{\"display_url\":\"https:\\\/\\\/cdn.example\\\/a_n.jpg?key=x\\u00253D\\u0026oh=abc%2Bdef&oe=1234ABCD\"}"""

        assertEquals(
            listOf("https://cdn.example/a_n.jpg?key=x%3D&oh=abc%2Bdef&oe=1234ABCD"),
            extractAllDisplayUrlsFromEmbed(html)
        )
    }

    @Test
    fun skipsInvalidFieldsAndKeepsCarouselOrderWhenUpgradingResolution() {
        val html = """
            {\"display_url\":\"https://cdn.example/a_n.jpg?stp=s640x640\"}
            {\"display_url\":\"https://cdn.example/bad_n.jpg?key=\q\"}
            {\"display_url\":\"https:\/\/cdn.example\/b_n.jpg?oh=abc&amp;oe=123\"}
            {\"display_url\":\"https://cdn.example/a_n.jpg?stp=s1080x1080\"}
        """.trimIndent()

        assertEquals(
            listOf("https://cdn.example/a_n.jpg?stp=s1080x1080", "https://cdn.example/b_n.jpg?oh=abc&oe=123"),
            extractAllDisplayUrlsFromEmbed(html)
        )
    }
}
