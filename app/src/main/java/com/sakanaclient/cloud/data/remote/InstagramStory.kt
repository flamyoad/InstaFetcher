package com.sakanaclient.cloud.data.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun storyItem(response: JsonObject, storyId: String): JsonObject {
    when (response.string("message")) {
        "challenge_required", "checkpoint_required" -> error("Complete verification in Instagram first.")
        "feedback_required", "rate_limit_error" -> error("Instagram limited requests. Try again later.")
    }
    if (response.string("status") == "fail") {
        error("Instagram couldn't fetch this Story directly. Try opening it below.")
    }
    val items = response["items"] as? JsonArray
    return items?.filterIsInstance<JsonObject>()?.firstOrNull { item ->
        val id = item.string("pk") ?: item.string("id")
        id?.substringBefore('_') == storyId
    } ?: error("This Story may have expired or be unavailable to your account.")
}
