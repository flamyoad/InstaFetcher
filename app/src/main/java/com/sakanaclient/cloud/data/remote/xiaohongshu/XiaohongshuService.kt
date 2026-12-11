package com.sakanaclient.cloud.data.remote.xiaohongshu

import com.sakanaclient.cloud.data.local.XiaohongshuSession
import com.sakanaclient.cloud.data.model.MediaResult
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks.asHttps
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class XiaohongshuService(private val session: XiaohongshuSession) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    internal suspend fun fetch(url: HttpUrl): MediaResult {
        val userAgents = listOf(XiaohongshuLinks.MOBILE_USER_AGENT, XiaohongshuLinks.DESKTOP_USER_AGENT)
        var error = "Xiaohongshu did not return this post. Try a fresh link from the Share menu."
        for (userAgent in userAgents) {
            try {
                val page = fetchPage(url, userAgent)
                val media = XiaohongshuPageParser.parse(page.html, page.noteId)
                if (media != null) return MediaResult.Success(media)
            } catch (e: IOException) {
                error = e.message ?: error
            }
        }
        return MediaResult.Error(error)
    }

    private suspend fun fetchPage(start: HttpUrl, userAgent: String): NotePage {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            val noteId = XiaohongshuLinks.noteId(url)
            if (noteId == null && !XiaohongshuLinks.isShortLink(url)) {
                throw IOException("Xiaohongshu did not open the post. Try a fresh share link or sign in to Xiaohongshu.")
            }
            val request = Request.Builder().url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml")
                .apply {
                    if (noteId != null) {
                        header("Referer", "https://${url.host}/")
                        session.cookiesFor(url)?.let { header("Cookie", it) }
                    }
                }
                .build()
            val response = requestPage(request)
            if (response.location != null) {
                url = url.resolve(response.location)?.asHttps()
                    ?: throw IOException("Invalid Xiaohongshu redirect.")
            } else {
                if (noteId == null) {
                    throw IOException("Xiaohongshu could not resolve this short link. Try copying the link again.")
                }
                return NotePage(noteId, response.html.orEmpty())
            }
        }
        throw IOException("Too many redirects while opening the Xiaohongshu post.")
    }

    private suspend fun requestPage(request: Request): PageResponse = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(IOException("Could not connect to Xiaohongshu.", e))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        val location = it.header("Location")
                        when {
                            it.isRedirect && location != null -> PageResponse(location = location)
                            !it.isSuccessful -> throw IOException("Xiaohongshu returned HTTP ${it.code}.")
                            else -> PageResponse(html = it.peekBody(MAX_PAGE_BYTES).string())
                        }
                    }
                }
                continuation.resumeWith(result)
            }
        })
    }

    private data class NotePage(val noteId: String, val html: String)
    private data class PageResponse(val html: String? = null, val location: String? = null)

    private companion object {
        const val MAX_REDIRECTS = 6
        const val MAX_PAGE_BYTES = 8 * 1024 * 1024L
    }
}
