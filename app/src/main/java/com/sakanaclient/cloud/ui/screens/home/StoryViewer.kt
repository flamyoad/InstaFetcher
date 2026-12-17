package com.sakanaclient.cloud.ui.screens.home

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sakanaclient.cloud.data.model.InstagramMedia
import com.sakanaclient.cloud.data.model.MediaType
import org.json.JSONArray
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun StoryViewer(
    username: String,
    storyId: String,
    onMedia: (InstagramMedia) -> Unit,
    onDismiss: () -> Unit
) {
    val url = "https://www.instagram.com/stories/$username/$storyId/"
    var webView by remember { mutableStateOf<WebView?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                    request.url.scheme != "https" || request.url.host != "www.instagram.com"
                            }
                            webView = this
                            loadUrl(url)
                        }
                    },
                    onRelease = { it.destroy() }
                )
                if (unavailable) Text("No downloadable media found. Make sure the linked Story is visible.")
                TextButton(onClick = onDismiss) { Text("Close") }
                LaunchedEffect(Unit) {
                    delay(15000)
                    unavailable = true
                }
                LaunchedEffect(webView) {
                    val viewer = webView ?: return@LaunchedEffect
                    while (true) {
                        delay(250)
                        viewer.evaluateJavascript(visibleStoryScript) { result ->
                            val values = runCatching { JSONArray(result) }.getOrNull() ?: return@evaluateJavascript
                            val image = mediaUrl(values.optString(1))
                            val video = mediaUrl(values.optString(2))
                            if (values.optString(0) != url || (image == null && video == null) ||
                                (values.optBoolean(3) && video == null)) return@evaluateJavascript
                            onMedia(InstagramMedia(
                                shortcode = storyId,
                                mediaType = if (video == null) MediaType.IMAGE else MediaType.VIDEO,
                                displayUrl = image.orEmpty(),
                                videoUrl = video,
                                ownerUsername = username,
                                isStory = true
                            ))
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}

private fun mediaUrl(value: String?): String? {
    val uri = Uri.parse(value ?: return null)
    val host = uri.host ?: return null
    return value.takeIf { uri.scheme == "https" && (host.endsWith(".cdninstagram.com") || host.endsWith(".fbcdn.net")) }
}

// Instagram can preload adjacent Stories. Only consider the media covering the viewer's center.
private const val visibleStoryScript = """
(() => {
    const visible = el => {
        const r = el.getBoundingClientRect();
        return r.width > innerWidth / 2 && r.height > innerHeight / 2 &&
            r.left < innerWidth / 2 && r.right > innerWidth / 2 &&
            r.top < innerHeight && r.bottom > 0 &&
            getComputedStyle(el).visibility === 'visible' && getComputedStyle(el).opacity !== '0';
    };
    const video = Array.from(document.querySelectorAll('video')).find(visible);
    const image = Array.from(document.images).find(i => i.naturalWidth >= 320 && visible(i));
    return [location.origin + location.pathname, video?.poster || image?.currentSrc || '',
        video?.currentSrc || '', !!video];
})()
"""
