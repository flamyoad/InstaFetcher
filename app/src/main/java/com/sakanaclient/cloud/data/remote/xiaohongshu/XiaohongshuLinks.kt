package com.sakanaclient.cloud.data.remote.xiaohongshu

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object XiaohongshuLinks {
    const val HOME = "https://www.xiaohongshu.com/"
    const val DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36"
    const val MOBILE_USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Mobile Safari/537.36"

    private val webHosts = setOf("xiaohongshu.com", "www.xiaohongshu.com", "rednote.com", "www.rednote.com")
    private val shortHosts = setOf("xhslink.com", "www.xhslink.com", "xhslink.cn", "www.xhslink.cn")
    private val notePath = Regex("""/(?:explore|discovery/item|item)/([0-9a-fA-F]{24})/?""")
    private val shortPath = Regex("""/(?:[a-zA-Z]/)?[a-zA-Z0-9_-]+/?""")
    private val urlInText = Regex(
        """(?<![\w.@/:=-])(?:https?://)?(?:www\.)?(?:xiaohongshu\.com|rednote\.com|xhslink\.(?:com|cn))/[^\s<>"'，。！？；：、（）【】]+""",
        RegexOption.IGNORE_CASE
    )

    fun linksIn(text: String): Sequence<String> = urlInText.findAll(text).mapNotNull { match ->
        val url = match.value.trimEnd('.', ',', ')', ']', '}', '!', '?', ';')
        url.takeIf { parse(it) != null }
    }

    fun parse(value: String): HttpUrl? {
        val hasScheme = value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)
        val candidate = if (hasScheme) value else "https://$value"
        val url = candidate.toHttpUrlOrNull()?.asHttps() ?: return null
        return url.takeIf { noteId(it) != null || isShortLink(it) }
    }

    fun isWebPage(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty() && url.host in webHosts

    fun isShortLink(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty() && url.host in shortHosts &&
        shortPath.matches(url.encodedPath)

    fun noteId(url: HttpUrl): String? = if (isWebPage(url)) {
        notePath.matchEntire(url.encodedPath)?.groupValues?.get(1)
    } else {
        null
    }

    fun mediaUrl(value: String?): String? {
        val url = value?.let { if (it.startsWith("//")) "https:$it" else it }
            ?.toHttpUrlOrNull()?.asHttps() ?: return null
        return url.toString().takeIf {
            url.host == "ci.xiaohongshu.com" || url.host.endsWith(".xhscdn.com") ||
                url.host.endsWith(".rednotecdn.com")
        }
    }

    fun mediaReferrer(url: String): String? {
        val host = mediaUrl(url)?.toHttpUrlOrNull()?.host ?: return null
        return if (host.endsWith(".rednotecdn.com")) "https://www.rednote.com/" else HOME
    }

    fun HttpUrl.asHttps(): HttpUrl? {
        if (username.isNotEmpty() || password.isNotEmpty()) return null
        val defaultPort = if (isHttps) 443 else 80
        if (port != defaultPort) return null
        return newBuilder().scheme("https").port(443).fragment(null).build()
    }
}
