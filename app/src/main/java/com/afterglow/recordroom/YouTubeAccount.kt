package com.afterglow.recordroom

import android.content.Context
import android.webkit.CookieManager
import java.security.MessageDigest

internal const val MUSIC_ORIGIN = "https://music.youtube.com"

internal data class YouTubeAccount(val name: String)

/**
 * No copied browser cookies, password form or external account server.
 * WebView owns its app-private cookie store. Only after explicit account
 * connection may the client use the Music-origin session for its own API.
 */
internal class YouTubeSession(context: Context) {
    private val prefs = context.getSharedPreferences("youtube_account", Context.MODE_PRIVATE)
    val enabled: Boolean get() = prefs.getBoolean("connected", false)
    val revision: Long get() = prefs.getLong("revision", 0L)

    fun requestHeaders(verify: Boolean = false): Map<String, String> {
        if (!enabled && !verify) return emptyMap()
        val cookie = CookieManager.getInstance().getCookie("$MUSIC_ORIGIN/").orEmpty()
        return musicSessionHeaders(cookie, System.currentTimeMillis() / 1000)
    }

    fun confirm() {
        CookieManager.getInstance().flush()
        prefs.edit().putBoolean("connected", true).putLong("revision", revision + 1).apply()
    }

    fun disable() {
        prefs.edit().putBoolean("connected", false).putLong("revision", revision + 1).apply()
    }
}

/** The origin is deliberately fixed; these headers are never sent to media CDNs or redirects. */
internal fun musicSessionHeaders(cookie: String, timestamp: Long): Map<String, String> {
    if (cookie.isBlank() || cookie.any { it == '\r' || it == '\n' }) return emptyMap()
    val values = cookie.split(';').mapNotNull { part ->
        val pair = part.trim().split('=', limit = 2)
        if (pair.size == 2) pair[0] to pair[1] else null
    }.toMap()
    val session = values["SAPISID"] ?: values["__Secure-3PAPISID"] ?: return emptyMap()
    if (session.isBlank()) return emptyMap()
    val hash = MessageDigest.getInstance("SHA-1")
        .digest("$timestamp $session $MUSIC_ORIGIN".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    return mapOf(
        "Cookie" to cookie,
        "Authorization" to "SAPISIDHASH ${timestamp}_$hash",
        "X-Origin" to MUSIC_ORIGIN,
        "X-Goog-AuthUser" to "0"
    )
}
