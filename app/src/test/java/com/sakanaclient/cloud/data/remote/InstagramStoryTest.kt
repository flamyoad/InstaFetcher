package com.sakanaclient.cloud.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InstagramStoryTest {
    private val id = "4000000000000000001"
    private fun obj(body: String) = Json.parseToJsonElement(body).jsonObject

    @Test
    fun preservesNumericStoryId() {
        val response = obj("""{"items":[{"pk":$id,"media_type":2}]}""")
        assertEquals("2", storyItem(response, id).get("media_type").toString())
    }

    @Test
    fun reportsRejectedRequestEvenWithHttpSuccess() {
        val failure = obj("""{"status":"fail","status_code":"200","message":"Please try again."}""")
        val error = assertThrows(IllegalStateException::class.java) { storyItem(failure, id) }
        assertEquals(true, error.message.orEmpty().contains("directly"))
    }

    @Test
    fun matchesCompositeIdWithoutSubstitutingAnotherStory() {
        val response = obj("""{"items":[{"pk":"123"},{"id":"${id}_42","media_type":1}]}""")
        assertEquals("1", storyItem(response, id)["media_type"].toString())
        assertThrows(IllegalStateException::class.java) { storyItem(response, "42") }
        assertThrows(IllegalStateException::class.java) { storyItem(obj("""{"items":[]}"""), id) }
    }

    @Test
    fun stopsAtVerificationChallenge() {
        assertThrows(IllegalStateException::class.java) {
            storyItem(obj("""{"message":"challenge_required"}"""), id)
        }
    }
}
