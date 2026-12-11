package com.sakanaclient.cloud.ui.login

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.sakanaclient.cloud.data.local.XiaohongshuSession
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks
import com.sakanaclient.cloud.ui.theme.SakanaClientTheme
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.koin.android.ext.android.inject

class XiaohongshuLoginActivity : ComponentActivity() {
    private val session: XiaohongshuSession by inject()
    private lateinit var webView: WebView
    private var useRedNote by mutableStateOf(false)

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        useRedNote = savedInstanceState?.getBoolean(KEY_REDNOTE) ?: false

        webView = createWebView()
        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            loadLoginPage()
        }

        setContent {
            SakanaClientTheme {
                Scaffold(topBar = {
                    TopAppBar(
                        title = { Text("Xiaohongshu sign-in") },
                        navigationIcon = { TextButton(onClick = ::finish) { Text("Close") } },
                        actions = { TextButton(onClick = ::saveSession) { Text("Done") } }
                    )
                }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        TextButton(onClick = {
                            useRedNote = !useRedNote
                            loadLoginPage()
                        }) {
                            Text(if (useRedNote) "Use Xiaohongshu sign-in" else "Use RedNote sign-in")
                        }
                        AndroidView(factory = { webView }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() = WebView(this).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = XiaohongshuLinks.DESKTOP_USER_AGENT
            useWideViewPort = true
            loadWithOverviewMode = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return request.url.scheme != "https"
                val url = request.url.toString().toHttpUrlOrNull() ?: return true
                return !XiaohongshuLinks.isWebPage(url)
            }
        }
    }

    private fun loadLoginPage() {
        val origin = if (useRedNote) "https://www.rednote.com/" else XiaohongshuLinks.HOME
        webView.loadUrl(origin + "login")
    }

    private fun saveSession() {
        if (webView.url?.let(session::saveFromWebView) == true) {
            setResult(RESULT_OK)
            finish()
        } else {
            Toast.makeText(this, "Complete sign-in on the website, then tap Done.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_REDNOTE, useRedNote)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        super.onDestroy()
        webView.destroy()
    }

    private companion object {
        const val KEY_REDNOTE = "use_rednote"
    }
}
