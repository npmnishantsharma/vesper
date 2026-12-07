package `in`.nishantapps.vesper.data.account



import android.content.Context
import android.webkit.CookieManager
import java.security.MessageDigest
import org.json.JSONObject

internal const val MUSIC_ORIGIN = "https://music.youtube.com"

internal data class YouTubeAccount(val name: String)
/** "123||" means a personal account (no delegated page); YouTube returns HTTP 500 if sent as onBehalfOfUser. */
internal fun normalizedDataSyncId(raw: String?): String? =
    raw?.trim()?.takeIf { it.isNotBlank() && !it.endsWith("||") }
    
/** Account metadata read only from the signed-in Music page after user confirmation. */
internal class MusicPageSession(
    val authUser: String,
    val visitorData: String?,
    val dataSyncId: String?
) {
    override fun toString() = "MusicPageSession([private])"
    companion object {
        fun parse(raw: String): MusicPageSession? = runCatching {
            val doc = JSONObject(raw)
            val index = doc.optString("authUser")
            if (!index.matches(Regex("[0-9]{1,3}"))) return null
            fun safe(name: String): String? = doc.optString(name).takeIf {
                it.isNotBlank() && it.length <= 2048 && it.all { c -> c.code in 33..126 }
            }
            MusicPageSession(index, safe("visitorData"), safe("dataSyncId"))
        }.getOrNull()
    }
}

/**
 * No copied browser cookies, password form or external account server.
 * WebView owns its app-private cookie store. Only after explicit account
 * connection may the client use the Music-origin session for its own API.
 */
internal class YouTubeSession(context: Context) {
    private val prefs = context.getSharedPreferences("youtube_account", Context.MODE_PRIVATE)
    val enabled: Boolean get() = prefs.getBoolean("connected", false)
    val revision: Long get() = prefs.getLong("revision", 0L)

    fun pageSession(): MusicPageSession? {
        if (!enabled) return null
        val index = prefs.getString("auth_user", null) ?: return null
        return MusicPageSession(index, prefs.getString("visitor_data", null), prefs.getString("data_sync_id", null))
    }

    fun requestHeaders(verify: Boolean = false, candidate: MusicPageSession? = null): Map<String, String> {
        if (!enabled && !verify) return emptyMap()
        val cookie = CookieManager.getInstance().getCookie("$MUSIC_ORIGIN/").orEmpty()
        val metadata = candidate ?: pageSession() ?: return emptyMap()
        return musicSessionHeaders(cookie, System.currentTimeMillis() / 1000, metadata.authUser)
    }

    fun confirm(metadata: MusicPageSession) {
        CookieManager.getInstance().flush()
        prefs.edit().putBoolean("connected", true).putLong("revision", revision + 1)
            .putString("auth_user", metadata.authUser)
            .putString("visitor_data", metadata.visitorData)
            .putString("data_sync_id", metadata.dataSyncId).apply()
    }

    fun disable() {
        prefs.edit().putBoolean("connected", false).putLong("revision", revision + 1)
            .remove("auth_user").remove("visitor_data").remove("data_sync_id").apply()
    }
}

/** The origin is deliberately fixed; these headers are never sent to media CDNs or redirects. */
internal fun musicSessionHeaders(cookie: String, timestamp: Long, authUser: String = "0"): Map<String, String> {
    if (!authUser.matches(Regex("[0-9]{1,3}"))) return emptyMap()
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
        "X-Goog-AuthUser" to authUser
    )
}
