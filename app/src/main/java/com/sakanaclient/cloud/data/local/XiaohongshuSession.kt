package com.sakanaclient.cloud.data.local

import android.content.Context
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Keeps a copy of the web session for first-party Xiaohongshu note requests. */
class XiaohongshuSession(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "xiaohongshu_session_encrypted",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    internal fun cookiesFor(url: HttpUrl): String? = if (XiaohongshuLinks.isWebPage(url)) {
        prefs.getString(url.host, null)
    } else {
        null
    }

    fun hasSession(): Boolean = prefs.all.isNotEmpty()

    fun saveFromWebView(page: String): Boolean {
        val url = page.toHttpUrlOrNull()?.takeIf(XiaohongshuLinks::isWebPage) ?: return false
        val cookieManager = CookieManager.getInstance()
        val cookies = cookieManager.getCookie("https://${url.host}/") ?: return false
        val hasSession = cookies.split(';').any { cookie ->
            cookie.substringBefore('=').trim() == SESSION_COOKIE && cookie.substringAfter('=', "").isNotBlank()
        }
        if (!hasSession) return false
        prefs.edit().putString(url.host, cookies).apply()
        cookieManager.flush()
        return true
    }

    fun clear() {
        val cookieManager = CookieManager.getInstance()
        for (domain in listOf("xiaohongshu.com", "rednote.com")) {
            val expired = "$SESSION_COOKIE=; Max-Age=0; Path=/; Secure"
            cookieManager.setCookie("https://$domain/", "$expired; Domain=$domain")
            cookieManager.setCookie("https://$domain/", expired)
            cookieManager.setCookie("https://www.$domain/", expired)
        }
        cookieManager.flush()
        prefs.edit().clear().apply()
    }

    private companion object {
        const val SESSION_COOKIE = "web_session"
    }
}
