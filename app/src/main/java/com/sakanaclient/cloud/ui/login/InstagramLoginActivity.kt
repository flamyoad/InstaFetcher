package com.sakanaclient.cloud.ui.login

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.sakanaclient.cloud.R
import com.sakanaclient.cloud.data.local.InstagramCookieManager
import org.koin.android.ext.android.inject
import java.net.URISyntaxException

/**
 * Activity that displays a WebView for Instagram login.
 * After successful login, extracts cookies and stores them for API access.
 */
class InstagramLoginActivity : ComponentActivity() {
    
    companion object {
        private const val TAG = "InstagramLoginActivity"
        private const val INSTAGRAM_LOGIN_URL = "https://www.instagram.com/accounts/login/"
        private const val INSTAGRAM_APP_LINK_HOST = "applink.instagram.com"
        
        const val RESULT_LOGIN_SUCCESS = 100
        const val RESULT_LOGIN_CANCELLED = 101
    }
    
    private val cookieManager: InstagramCookieManager by inject()
    
    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private var debugStatus: TextView? = null
    private var lastPageStage: String? = null
    private var lastCookieState: Pair<Boolean, Boolean>? = null
    private val sessionCheck = object : Runnable {
        override fun run() {
            val page = webView.url?.let(Uri::parse)
            if (page != null && isInstagramPage(page)) checkLoginStatus()
            if (!isFinishing) webView.postDelayed(this, 1500)
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_instagram_login)
        
        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            val frame = webView.parent as FrameLayout
            debugStatus = TextView(this).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                setTextColor(android.graphics.Color.BLACK)
                gravity = Gravity.CENTER
                frame.addView(this, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
                addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
                    val params = webView.layoutParams as FrameLayout.LayoutParams
                    if (params.bottomMargin != bottom - top) {
                        params.bottomMargin = bottom - top
                        webView.layoutParams = params
                    }
                }
            }
        }
        setupWebView()
        setupBackNavigation()
        
        cookieManager.prepareWebSession {
            if (!isFinishing && !isDestroyed &&
                (savedInstanceState == null || webView.restoreState(savedInstanceState) == null)
            ) {
                webView.loadUrl(INSTAGRAM_LOGIN_URL)
            }
        }
    }
    
    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        // The verification widget is embedded on a different origin from Instagram.
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
        }
        
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                url?.let { recordStage(Uri.parse(it)) }
                progressBar.visibility = View.VISIBLE
            }
            
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
                val page = url?.let(Uri::parse) ?: return
                if (isInstagramPage(page)) checkLoginStatus()
            }
            
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                url?.let { recordStage(Uri.parse(it)) }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val navigation = request ?: return true
                val url = navigation.url
                if (!navigation.isForMainFrame) {
                    // HTTPS frames let Instagram render its embedded verification page.
                    return !"https".equals(url.scheme, ignoreCase = true)
                }
                if (isInstagramAppLink(url)) {
                    // Only follow an explicit first-party web fallback from Instagram.
                    // A fresh login URL here would discard the current verification page.
                    val fallback = try {
                        Intent.parseUri(url.toString(), Intent.URI_INTENT_SCHEME)
                            .getStringExtra("browser_fallback_url")?.let(Uri::parse)
                    } catch (_: URISyntaxException) {
                        null
                    }
                    if (fallback != null && isInstagramPage(fallback)) {
                        webView.loadUrl(fallback.toString())
                    } else if (navigation.hasGesture()) {
                        Toast.makeText(this@InstagramLoginActivity,
                            "Continue with the web sign-in option on this page.", Toast.LENGTH_LONG).show()
                    }
                    Log.d(TAG, "Instagram app link intercepted")
                    return true
                }
                return !isInstagramPage(url) && !isFacebookLoginOrigin(url)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    Log.d(TAG, "Sign-in page load error code=${error?.errorCode}")
                }
            }
        }
        
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                progressBar.progress = newProgress
            }
        }
    }

    private fun recordStage(url: Uri) {
        val path = url.path.orEmpty()
        val stage = when {
            isFacebookLoginOrigin(url) -> "Facebook"
            !isInstagramPage(url) -> "Other"
            path.startsWith("/auth_platform/") || path.startsWith("/challenge/") ||
                path.startsWith("/checkpoint/") -> "Verification"
            path.startsWith("/accounts/login") -> "Login"
            path == "/" || path.isEmpty() -> "Landing"
            else -> "Instagram page"
        }
        if (stage != lastPageStage) {
            Log.d(TAG, "Sign-in navigation: $stage")
            lastPageStage = stage
            updateDebugStatus()
        }
    }

    private fun updateDebugStatus() {
        val state = lastCookieState ?: return
        val session = if (state.first) "present" else "absent"
        val csrf = if (state.second) "present" else "absent"
        debugStatus?.text = "${lastPageStage ?: "Loading"} · session $session · CSRF $csrf"
    }

    private fun isInstagramPage(url: Uri): Boolean {
        if (!"https".equals(url.scheme, ignoreCase = true)) return false
        val host = url.host ?: return false
        return host.equals("instagram.com", ignoreCase = true) ||
            host.endsWith(".instagram.com", ignoreCase = true)
    }

    private fun isInstagramAppLink(url: Uri): Boolean =
        "intent".equals(url.scheme, ignoreCase = true) &&
            INSTAGRAM_APP_LINK_HOST.equals(url.host, ignoreCase = true)

    // Instagram can offer "Continue with Facebook" inside its own sign-in page.
    private fun isFacebookLoginOrigin(url: Uri): Boolean =
        url.scheme == "https" && url.host in setOf("facebook.com", "www.facebook.com", "m.facebook.com")

    override fun onResume() {
        super.onResume()
        webView.post(sessionCheck)
    }

    override fun onPause() {
        webView.removeCallbacks(sessionCheck)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    setResult(RESULT_LOGIN_CANCELLED)
                    finish()
                }
            }
        })
    }
    
    private fun checkLoginStatus() {
        if (isFinishing || isDestroyed) return
        // Get cookies from the CookieManager
        val webCookieManager = CookieManager.getInstance()
        
        // Get cookies from multiple Instagram domains
        val mainCookies = webCookieManager.getCookie("https://www.instagram.com") ?: ""
        val apiCookies = webCookieManager.getCookie("https://i.instagram.com") ?: ""
        val rootCookies = webCookieManager.getCookie("https://instagram.com") ?: ""
        
        // Merge all cookies, preferring main domain
        val allCookies = mergeCookies(mainCookies, apiCookies, rootCookies)
        
        val cookieMap = parseCookieString(allCookies)
        val hasSession = !cookieMap["sessionid"].isNullOrBlank()
        val hasCsrf = !cookieMap["csrftoken"].isNullOrBlank()
        val state = hasSession to hasCsrf
        if (state != lastCookieState) {
            Log.d(TAG, "Sign-in cookies present: session=$hasSession csrf=$hasCsrf")
            lastCookieState = state
            updateDebugStatus()
        }
        if (hasSession && hasCsrf) {
            Log.d(TAG, "Instagram sign-in completed")
            
            // Save cookies to our secure storage
            cookieManager.saveCookies(allCookies)
            
            // Show success message
            Toast.makeText(this, "Login successful!", Toast.LENGTH_SHORT).show()
            
            // Return success result
            setResult(RESULT_LOGIN_SUCCESS)
            finish()
        }
    }
    
    /**
     * Merges cookies from multiple sources, removing duplicates.
     */
    private fun mergeCookies(vararg cookieStrings: String): String {
        val cookieMap = mutableMapOf<String, String>()
        
        for (cookieString in cookieStrings) {
            if (cookieString.isBlank()) continue
            
            cookieString.split(";").forEach { cookie ->
                val parts = cookie.trim().split("=", limit = 2)
                if (parts.size == 2) {
                    val key = parts[0].trim()
                    val value = parts[1].trim()
                    // Only add if not already present or if it's a more valuable cookie
                    if (cookieMap[key].isNullOrBlank() && value.isNotBlank()) {
                        cookieMap[key] = value
                    }
                }
            }
        }
        
        return cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
    
    private fun parseCookieString(cookieString: String): Map<String, String> {
        return cookieString
            .split(";")
            .mapNotNull { cookie ->
                val parts = cookie.trim().split("=", limit = 2)
                if (parts.size == 2) {
                    parts[0].trim() to parts[1].trim()
                } else null
            }
            .toMap()
    }
    
    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
