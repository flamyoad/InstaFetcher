package com.sakanaclient.cloud.data.remote

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val displayUrlField = Regex("""\\"display_url\\"\s*:\s*\\"(https:[^"]+)\\"""")
private val imageName = Regex("""/([^/]+_n\.(?:jpg|jpeg|png|webp|heic))""")

internal fun extractAllDisplayUrlsFromEmbed(html: String): List<String> {
    val urlsByName = linkedMapOf<String, String>()
    for (match in displayUrlField.findAll(html)) {
        // The embed wraps JSON in another JSON string. Consume the closing \" in
        // the regex and decode both layers without changing signed query parameters.
        val url = try {
            val inner = Json.decodeFromString<String>("\"${match.groupValues[1]}\"")
            Json.decodeFromString<String>("\"$inner\"").replace("&amp;", "&")
        } catch (_: SerializationException) {
            continue
        }
        val name = imageName.find(url)?.groupValues?.get(1) ?: continue
        val existing = urlsByName[name]
        if (existing == null ||
            ("s1080x1080" in url && "s1080x1080" !in existing) ||
            ("1080" in url && "1080" !in existing)
        ) {
            urlsByName[name] = url
        }
    }
    return urlsByName.values.toList()
}
