package com.afterglow.recordroom

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Independent HTTP and JSON implementation, kept inside the app's existing package. */
enum class YouTubeKind { SONG, ALBUM, ARTIST, PLAYLIST }
data class YouTubePage(val records: List<Record>, val continuation: String? = null)

private class CatalogHttpException(val status: Int) : IOException("YouTube Music returned HTTP $status")

class InnerTubeClient(context: Context) {
    private val prefs = context.getSharedPreferences("youtube_public_context", Context.MODE_PRIVATE)
    private val session = YouTubeSession(context)
    internal val sessionRevision: Long get() = session.revision
    private val language = Locale.getDefault().language.ifBlank { "en" }
    private val country = Locale.getDefault().country.ifBlank { "IN" }
    private data class Profile(val version: String, val key: String?, val visitor: String?, val fetchedAt: Long)
    private var profile: Profile? = null
    private val origin = "https://music.youtube.com"
    internal val agent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    // Discover and cache the public profile; no third-party account credentials or static API key.
    @Synchronized
    private fun publicProfile(): Profile {
        val previous = profile ?: prefs.getString("version", null)?.let {
            Profile(it, prefs.getString("key", null), prefs.getString("visitor", null), prefs.getLong("fetched", 0))
        }
        val now = System.currentTimeMillis()
        if (previous != null && now - previous.fetchedAt < 12 * 60 * 60 * 1000L) {
            profile = previous
            return previous
        }
        try {
            val page = request(origin + "/?hl=" + encode(language) + "&gl=" + encode(country))
            val version = extract(page, "INNERTUBE_CONTEXT_CLIENT_VERSION")
                ?: extract(page, "INNERTUBE_CLIENT_VERSION")
                ?: throw IOException("YouTube Music did not provide a client configuration")
            val key = extract(page, "INNERTUBE_API_KEY")
            val visitor = runCatching { visitorFromServiceWorker(request("$origin/sw.js_data")) }.getOrNull()
                ?: extract(page, "VISITOR_DATA")
            return Profile(version, key, visitor, now).also {
                profile = it
                prefs.edit().putString("version", it.version).putString("key", it.key)
                    .putString("visitor", it.visitor).putLong("fetched", now).apply()
            }
        } catch (error: Exception) {
            if (previous != null) return previous.also { profile = it }
            throw IOException("Could not initialize YouTube Music. Check your connection or try again.", error)
        }
    }

    private fun extract(source: String, name: String): String? =
        Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]+)\"")
            .find(source)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

    internal fun visitorFromServiceWorker(raw: String): String? {
        val json = raw.trimStart().let { if (it.startsWith(")]}'")) it.lineSequence().drop(1).joinToString("\n") else it }
        val values = JSONArray(json).optJSONArray(0)?.optJSONArray(2) ?: return null
        for (i in 0 until values.length()) {
            val value = values.opt(i)
            if (value is String && value.startsWith("Cgt")) return value
        }
        return null
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun request(address: String, body: JSONObject? = null, headers: Map<String, String> = emptyMap()): String {
        val target = URL(address)
        val authenticated = headers.containsKey("Authorization") || headers.containsKey("Cookie")
        if (authenticated && (target.protocol != "https" || target.host != "music.youtube.com" ||
                    !target.path.startsWith("/youtubei/v1/") || target.port !in listOf(-1, 443))) {
            throw IOException("Refused to send an account session outside YouTube Music.")
        }
        val connection = target.openConnection() as HttpURLConnection
        try {
            // Never forward signed-in session headers on an HTTP redirect.
            if (authenticated) connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.setRequestProperty("User-Agent", agent)
            connection.setRequestProperty("Accept", if (body == null) "*/*" else "application/json")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw CatalogHttpException(status)
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun post(
        endpoint: String, arguments: JSONObject, continuation: String? = null,
        verifySession: Boolean = false
    ): JSONObject = try {
        postInternal(endpoint, arguments, continuation, verifySession)
    } catch (error: Exception) {
        ErrorReporter.report("catalog", endpoint.replace('/', '_'), error, (error as? CatalogHttpException)?.status)
        throw error
    }

    private fun postInternal(
        endpoint: String, arguments: JSONObject, continuation: String?, verifySession: Boolean
    ): JSONObject {
        val client = publicProfile()
        val ctx = JSONObject().put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", client.version)
            put("hl", language)
            put("gl", country)
            client.visitor?.let { put("visitorData", it) }
        })
        val url = buildString {
            append("$origin/youtubei/v1/$endpoint?prettyPrint=false")
            client.key?.let { append("&key=").append(encode(it)) }
            continuation?.let {
                append("&continuation=").append(encode(it))
                append("&ctoken=").append(encode(it))
                if (endpoint == "browse") append("&type=next")
            }
        }
        val headers = mutableMapOf(
            "X-YouTube-Client-Name" to "67", "X-YouTube-Client-Version" to client.version,
            "X-Goog-Api-Format-Version" to "1", "Origin" to origin, "Referer" to "$origin/"
        )
        client.visitor?.let { headers["X-Goog-Visitor-Id"] = it }
        // All InnerTube endpoints share the user's confirmed Music-origin session.
        // Guests get no session headers; verification is the only pre-connection exception.
        val auth = session.requestHeaders(verifySession)
        if (auth.isEmpty()) {
            if (verifySession) throw IOException("Finish signing in on the Google page first.")
            if (session.enabled) throw IOException("YouTube Music session expired. Reconnect your account.")
        }
        headers.putAll(auth)
        arguments.put("context", ctx)
        return JSONObject(request(url, arguments, headers))
    }

    private fun browseDocument(id: String? = null, params: String? = null, continuation: String? = null): JSONObject {
        return post("browse", JSONObject().apply {
            id?.let { put("browseId", it) }; params?.let { put("params", it) }
        }, continuation)
    }

    suspend fun search(query: String, kind: YouTubeKind, continuation: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (continuation == null) {
            body.put("query", query)
            body.put("params", when (kind) {
                YouTubeKind.SONG -> "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
                YouTubeKind.ALBUM -> "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
                YouTubeKind.ARTIST -> "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"
                YouTubeKind.PLAYLIST -> "EgeKAQQoAEABagoQAxAEEAoQCRAF"
            })
        }
        val doc = post("search", body, continuation)
        YouTubePage(parseRecords(doc).filter { it.remoteKind == kind }, continuationOf(doc))
    }

    suspend fun suggestions(input: String): JSONObject = withContext(Dispatchers.IO) {
        post("music/get_search_suggestions", JSONObject().put("input", input))
    }
    suspend fun home(): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument("FEmusic_home")
        YouTubePage(parseRecords(doc), continuationOf(doc))
    }
    suspend fun explore(kind: YouTubeKind, continuation: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val doc = if (continuation == null) browseDocument(if (kind == YouTubeKind.ALBUM) "FEmusic_new_releases_albums" else "FEmusic_home")
                  else browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc).filter { it.remoteKind == kind }, continuationOf(doc))
    }
    suspend fun browse(id: String, params: String? = null): JSONObject = withContext(Dispatchers.IO) {
        browseDocument(id, params)
    }
    suspend fun next(videoId: String, playlistId: String? = null): JSONObject = withContext(Dispatchers.IO) {
        post("next", JSONObject().put("videoId", videoId).apply { playlistId?.let { put("playlistId", it) } })
    }
    suspend fun queue(videoIds: List<String>): JSONObject = withContext(Dispatchers.IO) {
        post("music/get_queue", JSONObject().put("videoIds", JSONArray(videoIds)))
    }
    private fun playerDocument(videoId: String): JSONObject {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw RemoteAudioUnavailable("Invalid track ID.")
        return post("player", JSONObject().put("videoId", videoId)
            .put("playbackContext", JSONObject().put("contentPlaybackContext",
                JSONObject().put("html5Preference", "HTML5_PREF_WANTS"))))
    }

    /** Verify the signed-in account before enabling it for playback. */
    internal suspend fun verifyAccount(): YouTubeAccount = withContext(Dispatchers.IO) {
        val doc = post("account/account_menu", JSONObject(), verifySession = true)
        val header = findObject(doc, "activeAccountHeaderRenderer")
            ?: throw IOException("YouTube Music did not confirm a signed-in account. Finish sign-in and try again.")
        val name = header.optJSONObject("accountName")?.let(::readText)?.takeIf { it.isNotBlank() }
            ?: "YouTube Music account"
        YouTubeAccount(name)
    }

    suspend fun playerInfo(videoId: String): JSONObject = withContext(Dispatchers.IO) {
        playerDocument(videoId)
    }

    /** Called by Media3's background loader, not the UI thread. Use only direct, clear audio URLs
     * issued by the provider; do not manufacture signatures or override playability decisions. */
    internal fun resolveAudio(videoId: String): RemoteAudioStream {
        val doc = playerDocument(videoId)
        val status = doc.optJSONObject("playabilityStatus")?.optString("status")
        if (status != "OK") {
            ErrorReporter.report("playback", when(status) {
                "LOGIN_REQUIRED" -> "login_required"
                "UNPLAYABLE" -> "unplayable"
                else -> "provider_rejected"
            })
            throw RemoteAudioUnavailable(when (status) {
            "LOGIN_REQUIRED" -> "YouTube Music requires sign-in or verification before playback."
            "UNPLAYABLE" -> "YouTube Music marked this track as unavailable."
            else -> "This track is not available for playback."
            })
        }
        val data = doc.optJSONObject("streamingData")
            ?: throw RemoteAudioUnavailable("No audio stream was returned for this track.")
        val candidates = mutableListOf<DirectAudioFormat>()
        for (key in listOf("adaptiveFormats", "formats")) {
            val array = data.optJSONArray(key) ?: continue
            for (i in 0 until array.length()) {
                val format = array.optJSONObject(i) ?: continue
                if (format.has("drmFamilies") || format.has("drmTrackType")) continue
                candidates += DirectAudioFormat(
                    format.optString("url"), format.optString("mimeType"),
                    format.optLong("bitrate", 0L), format.optBoolean("isDrc", false)
                )
            }
        }
        val chosen = selectDirectAudio(candidates)
            ?: throw RemoteAudioUnavailable("YouTube Music did not return a supported direct audio stream.")
        val ttl = data.optString("expiresInSeconds").toLongOrNull() ?: 120L
        return RemoteAudioStream(chosen.url, ttl.coerceIn(0L, 1800L))
    }

    suspend fun details(record: Record): Record = withContext(Dispatchers.IO) {
        val id = record.remoteId ?: return@withContext record
        if (record.remoteKind == YouTubeKind.SONG) return@withContext record
        val doc = browseDocument(id, record.remoteParams)
        var tracks = parseRecords(doc).filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }
        if (record.remoteKind == YouTubeKind.ALBUM) {
            val canonical = doc.optJSONObject("microformat")?.optJSONObject("microformatDataRenderer")?.optString("urlCanonical").orEmpty()
            val playlist = runCatching { Uri.parse(canonical).getQueryParameter("list") }.getOrNull()
            if (!playlist.isNullOrBlank()) {
                val albumTracks = runCatching { loadTrackPages(browseDocument("VL" + playlist.removePrefix("VL"))) }.getOrNull()
                if (!albumTracks.isNullOrEmpty()) tracks = albumTracks
            }
        } else if (record.remoteKind == YouTubeKind.PLAYLIST) {
            tracks = loadTrackPages(doc)
        }
        val header = findObject(doc, "musicResponsiveHeaderRenderer") ?: findObject(doc, "musicDetailHeaderRenderer")
            ?: findObject(doc, "musicImmersiveHeaderRenderer")
        val title = header?.optJSONObject("title")?.let(::readText)?.ifBlank { null } ?: record.title
        val author = header?.optJSONObject("straplineTextOne")?.let(::readText)?.ifBlank { null } ?: record.artist
        val art = header?.let(::thumbnail) ?: record.artUri
        record.copy(title = title, artist = author, artUri = art, tracks = tracks.distinctBy { it.id })
    }
    private fun loadTrackPages(initial: JSONObject): List<Track> {
        val tracks = parseRecords(initial).filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }.toMutableList()
        var token = continuationOf(initial)
        val seen = mutableSetOf<String>()
        repeat(5) {
            val next = token ?: return@repeat
            if (!seen.add(next)) return@repeat
            val doc = browseDocument(continuation = next)
            tracks += parseRecords(doc).filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }
            token = continuationOf(doc)
        }
        return tracks
    }

    companion object {
        private val rendererKeys = setOf("musicTwoRowItemRenderer", "musicResponsiveListItemRenderer", "musicMultiRowListItemRenderer")
        private fun visit(value: Any?, onObject: (JSONObject) -> Unit) {
            when (value) {
                is JSONObject -> {
                    onObject(value)
                    val keys = value.keys()
                    while (keys.hasNext()) visit(value.opt(keys.next()), onObject)
                }
                is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i), onObject)
            }
        }
        private fun findObject(root: JSONObject, key: String): JSONObject? {
            var result: JSONObject? = null
            visit(root) { if (result == null) result = it.optJSONObject(key) }
            return result
        }
        private fun readText(value: JSONObject): String {
            if (value.has("simpleText")) return value.optString("simpleText")
            val list = value.optJSONArray("runs") ?: return ""
            return (0 until list.length()).joinToString("") { list.optJSONObject(it)?.optString("text").orEmpty() }
        }
        private fun firstRun(value: JSONObject?): JSONObject? = value?.optJSONArray("runs")?.optJSONObject(0)
        private fun column(node: JSONObject, i: Int): JSONObject? = node.optJSONArray("flexColumns")?.optJSONObject(i)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        private fun thumbnail(node: JSONObject): String? {
            val arr = findObject(node, "musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: findObject(node, "croppedSquareThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                ?: return null
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("url").startsWith("https://") }
                .maxByOrNull { it.optInt("width") }?.optString("url")
        }
        private fun duration(value: String): Int {
            val match = Regex("\\b\\d{1,3}:\\d{2}(?::\\d{2})?\\b").find(value)?.value ?: return 0
            return match.split(':').fold(0) { sum, part -> sum * 60 + (part.toIntOrNull() ?: 0) }
        }
        private fun record(node: JSONObject): Record? {
            val titleObj = column(node, 0) ?: node.optJSONObject("title") ?: return null
            val title = readText(titleObj).trim().takeIf { it.isNotBlank() } ?: return null
            val subtitleObj = column(node, 1) ?: node.optJSONObject("subtitle")
            val subtitle = subtitleObj?.let(::readText).orEmpty()
            val nav = firstRun(titleObj)?.optJSONObject("navigationEndpoint") ?: node.optJSONObject("navigationEndpoint")
            val browse = nav?.optJSONObject("browseEndpoint")
            val browseId = browse?.optString("browseId")?.takeIf { it.isNotBlank() }
            val pageType = browse?.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
            val watch = nav?.optJSONObject("watchEndpoint")
                ?: findObject(node.optJSONObject("overlay") ?: JSONObject(), "watchEndpoint")
                ?: findObject(node.optJSONObject("thumbnailOverlay") ?: JSONObject(), "watchEndpoint")
            val videoId = (node.optJSONObject("playlistItemData")?.optString("videoId")?.ifBlank { null }
                ?: watch?.optString("videoId")?.ifBlank { null })?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            val kind = when {
                pageType.contains("ALBUM") || browseId?.startsWith("MPRE") == true -> YouTubeKind.ALBUM
                pageType.contains("PLAYLIST") || browseId?.startsWith("VL") == true -> YouTubeKind.PLAYLIST
                pageType.contains("ARTIST") || browseId?.startsWith("UC") == true || browseId?.startsWith("MPLA") == true -> YouTubeKind.ARTIST
                videoId != null -> YouTubeKind.SONG
                else -> return null
            }
            val remoteId = (if (kind == YouTubeKind.SONG) videoId else browseId) ?: return null
            val runs = subtitleObj?.optJSONArray("runs")
            val artistRuns = if (runs == null) emptyList() else (0 until runs.length()).mapNotNull { i ->
                val run = runs.optJSONObject(i) ?: return@mapNotNull null
                val linked = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                run.optString("text").takeIf { linked.startsWith("UC") || linked.startsWith("MPLA") }
            }
            val labels = setOf("song","video","album","single","ep","playlist","artist","official music video")
            val author = artistRuns.distinct().joinToString(", ").ifBlank {
                subtitle.split(" · ", " • ").map { it.trim() }.firstOrNull { s ->
                    s.isNotBlank() && s.lowercase(Locale.ROOT) !in labels &&
                        !s.matches(Regex("\\d{4}|\\d+:\\d{2}|[\\d,.]+\\s.*"))
                }.orEmpty()
            }.ifBlank { if (kind == YouTubeKind.ARTIST) "Artist" else "YouTube Music" }
            val fixed = node.optJSONArray("fixedColumns")?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")?.let(::readText).orEmpty()
            val tracks = if (kind == YouTubeKind.SONG) listOf(Track(title, duration("$fixed $subtitle"),
                "https://music.youtube.com/watch?v=$remoteId", "yt-track-$remoteId")) else emptyList()
            return Record(id = "yt-" + kind.name.lowercase(Locale.ROOT) + "-" + remoteId, title = title, artist = author,
                source = Source.YOUTUBE, genre = kind.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() },
                artUri = thumbnail(node), tracks = tracks, remoteKind = kind, remoteId = remoteId,
                remoteParams = browse?.optString("params")?.ifBlank { null })
        }
        internal fun parseRecords(doc: JSONObject): List<Record> {
            val result = mutableListOf<Record>()
            visit(doc) { obj ->
                for (key in rendererKeys) obj.optJSONObject(key)?.let { renderer -> record(renderer)?.let(result::add) }
            }
            return result.distinctBy { it.id }
        }
        internal fun continuationOf(doc: JSONObject): String? {
            var found: String? = null
            visit(doc) { obj ->
                if (found == null) found = obj.optJSONObject("nextContinuationData")?.optString("continuation")?.ifBlank { null }
                    ?: obj.optJSONObject("continuationCommand")?.optString("token")?.ifBlank { null }
            }
            return found
        }
    }
}
