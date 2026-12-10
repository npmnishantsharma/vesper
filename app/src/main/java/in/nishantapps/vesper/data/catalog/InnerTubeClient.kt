package `in`.nishantapps.vesper.data.catalog

import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.data.downloads.QualityCatalog
import `in`.nishantapps.vesper.data.downloads.reportedAudioMetadata
import `in`.nishantapps.vesper.data.downloads.qualityProfile
import `in`.nishantapps.vesper.data.downloads.TrackQualityProfile
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.lyrics.*
import `in`.nishantapps.vesper.ui.home.*

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import org.brotli.dec.BrotliInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/** Independent HTTP and JSON implementation, kept inside the app's existing package. */
enum class YouTubeKind { SONG, ALBUM, ARTIST, PLAYLIST }
data class YouTubePage(
    val records: List<Record>, val continuation: String? = null, val sections: List<YouTubeSection> = emptyList()
)
data class YouTubeSuggestions(val queries: List<String>, val records: List<Record>)
data class YouTubeSearchFilter(val value: String, val kind: YouTubeKind? = null) {
    companion object {
        val SONG = YouTubeSearchFilter("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D", YouTubeKind.SONG)
        val VIDEO = YouTubeSearchFilter("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D", YouTubeKind.SONG)
        val ALBUM = YouTubeSearchFilter("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D", YouTubeKind.ALBUM)
        val ARTIST = YouTubeSearchFilter("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D", YouTubeKind.ARTIST)
        val FEATURED_PLAYLIST = YouTubeSearchFilter("EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D", YouTubeKind.PLAYLIST)
        val COMMUNITY_PLAYLIST = YouTubeSearchFilter("EgeKAQQoAEABagoQAxAEEAoQCRAF", YouTubeKind.PLAYLIST)
    }
}
data class YouTubeEndpoint(val browseId: String, val params: String? = null)
data class YouTubeSection(
    val title: String, val records: List<Record>, val more: YouTubeEndpoint? = null,
    val subtitle: String = "", val layout: HomeLayout = HomeLayout.AUTO,
    val destinations: List<YouTubeMoodGenre> = emptyList()
)
data class YouTubeArtistPage(
    val title: String, val artUri: String?, val description: String?, val sections: List<YouTubeSection>,
    val shuffleEndpoint: YouTubeWatchEndpoint? = null, val radioEndpoint: YouTubeWatchEndpoint? = null
)
data class YouTubeCollectionPage(
    val record: Record, val tracks: List<Track>, val continuation: String?,
    val shuffleEndpoint: YouTubeWatchEndpoint? = null, val radioEndpoint: YouTubeWatchEndpoint? = null
)
data class YouTubeMoodGenre(val title: String, val endpoint: YouTubeEndpoint, val artUri: String?)
data class YouTubeExplorePage(val newReleaseAlbums: List<Record>, val moodsAndGenres: List<YouTubeMoodGenre>)
data class YouTubeWatchEndpoint(
    val videoId: String?, val playlistId: String? = null, val playlistSetVideoId: String? = null,
    val index: Int? = null, val params: String? = null
)
data class YouTubeNextPage(
    val title: String?, val tracks: List<Track>, val currentIndex: Int?,
    val lyrics: YouTubeEndpoint?, val related: YouTubeEndpoint?, val continuation: String?,
    val endpoint: YouTubeWatchEndpoint? = null,
    val automix: YouTubeWatchEndpoint? = null
)
data class YouTubeTranscriptCue(val startOffsetMs: Long, val durationMs: Long, val text: String)
data class YouTubeAccountInfo(val name: String, val email: String?, val channelHandle: String?)

private class CatalogHttpException(val status: Int) : IOException("YouTube Music returned HTTP $status")

class InnerTubeClient(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("youtube_public_context", Context.MODE_PRIVATE)
    private val session = YouTubeSession(context)
    internal val sessionRevision: Long get() = session.revision
    internal val hasConnectedAccount: Boolean get() = session.enabled

    internal fun playbackPageSession(expectedRevision: Long): MusicPageSession {
        if (!session.enabled || session.revision != expectedRevision)
            throw RemoteAudioUnavailable("Account changed. Retry playback.")
        return session.pageSession()
            ?: throw RemoteAudioUnavailable("Reconnect your YouTube Music account to refresh session information.")
    }

    /** Only the confirmed app-private Music session. */
    internal fun playbackAccountCookie(expectedRevision: Long): String {
        if (!session.enabled || session.revision != expectedRevision)
            throw RemoteAudioUnavailable("Account changed. Retry playback.")
        val cookie = session.requestHeaders()["Cookie"]
        if (!session.enabled || session.revision != expectedRevision || cookie.isNullOrBlank())
            throw RemoteAudioUnavailable("YouTube Music session expired. Reconnect your account.")
        return cookie
    }
    private var language = Locale.getDefault().language.ifBlank { "en" }
    private var country = Locale.getDefault().country.ifBlank { "IN" }
    private var networkProxy: Proxy? = null
    private data class Profile(val version: String, val key: String?, val visitor: String?, val fetchedAt: Long)
    private var profile: Profile? = null
    private val origin = "https://music.youtube.com"
    internal val agent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun setLocale(language: String, country: String) {
        this.language = language.takeIf { it.matches(Regex("[A-Za-z-]{2,12}")) } ?: "en"
        this.country = country.takeIf { it.matches(Regex("[A-Za-z]{2}")) } ?: "US"
        profile = null
    }

    fun setProxy(proxy: Proxy?) {
        networkProxy = proxy
    }

    fun setVisitorData(visitor: String?) {
        val valid = visitor?.takeIf { it.startsWith("Cgt") }
        prefs.edit().putString("visitor", valid).apply()
        profile = profile?.copy(visitor = valid, fetchedAt = System.currentTimeMillis())
    }

    // Discover and cache the public profile; no third-party account credentials or static API key.
    @Synchronized
    private fun publicProfile(forceRefresh: Boolean = false): Profile {
        val previous = profile ?: prefs.getString("version", null)?.let {
            Profile(it, prefs.getString("key", null), prefs.getString("visitor", null), prefs.getLong("fetched", 0))
        }
        val now = System.currentTimeMillis()
        if (!forceRefresh && previous != null && now - previous.fetchedAt < 12 * 60 * 60 * 1000L) {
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
            if (!forceRefresh && previous != null) return previous.also { profile = it }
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

    private fun request(
        address: String, body: JSONObject? = null, headers: Map<String, String> = emptyMap(),
        userAgent: String = agent
    ): String {
        val target = URL(address)
        val authenticated = headers.containsKey("Authorization") || headers.containsKey("Cookie")
        if (authenticated && (target.protocol != "https" || target.host != "music.youtube.com" ||
                    !target.path.startsWith("/youtubei/v1/") || target.port !in listOf(-1, 443))) {
            throw IOException("Refused to send an account session outside YouTube Music.")
        }
        val connection = (networkProxy?.let { target.openConnection(it) } ?: target.openConnection()) as HttpURLConnection
        try {
            // Never forward signed-in session headers on an HTTP redirect.
            if (authenticated) connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", if (body == null) "*/*" else "application/json")
            connection.setRequestProperty("Accept-Encoding", "gzip, deflate, br")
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
            return decodeContentEncoding(connection.inputStream, connection.getHeaderField("Content-Encoding"))
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun post(
        endpoint: String, arguments: JSONObject, continuation: String? = null,
        verifySession: Boolean = false, contextOverride: JSONObject? = null, candidate: MusicPageSession? = null
    ): JSONObject = try {
        postInternal(endpoint, arguments, continuation, verifySession, contextOverride, candidate)
    } catch (error: Exception) {
        ErrorReporter.report("catalog", endpoint.replace('/', '_'), error, (error as? CatalogHttpException)?.status)
        throw error
    }

    private fun postInternal(
        endpoint: String, arguments: JSONObject, continuation: String?, verifySession: Boolean,
        contextOverride: JSONObject?, candidate: MusicPageSession?
    ): JSONObject {
        val client = publicProfile()
        val accountContext = candidate ?: session.pageSession()
        val visitor = if (accountContext != null) accountContext.visitorData else client.visitor
        val ctx = JSONObject().put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", client.version)
            put("userAgent", agent)
            put("hl", language)
            put("gl", country)
            visitor?.let { put("visitorData", it) }
        })
        if (!endpoint.startsWith("account/")) {
            normalizedDataSyncId(accountContext?.dataSyncId)?.let {
                ctx.put("user", JSONObject().put("onBehalfOfUser", it))
            }
        }
        val url = buildString {
            append("$origin/youtubei/v1/$endpoint?prettyPrint=false")
            client.key?.let { append("&key=").append(encode(it)) }
            continuation?.let {
                append("&continuation=").append(encode(it))
                append("&ctoken=").append(encode(it))
                if (endpoint == "browse") append("&type=next")
            }
        }
        val overrideClient = contextOverride?.optJSONObject("client")
        val requestVersion = overrideClient?.optString("clientVersion")?.takeIf { it.isNotBlank() } ?: client.version
        val requestClientId = if (overrideClient?.optString("clientName") == "WEB") "1" else "67"
        val headers = mutableMapOf(
            "X-YouTube-Client-Name" to requestClientId, "X-YouTube-Client-Version" to requestVersion,
            "X-Goog-Api-Format-Version" to "1", "Origin" to origin, "Referer" to "$origin/"
        )
        visitor?.let { headers["X-Goog-Visitor-Id"] = it }
        // All InnerTube endpoints share the user's confirmed Music-origin session.
        // Guests get no session headers; verification is the only pre-connection exception.
        val auth = session.requestHeaders(verifySession, candidate)
        if (auth.isEmpty()) {
            if (verifySession) throw IOException("Finish signing in on the Google page first.")
            if (session.enabled) throw IOException("YouTube Music session expired. Reconnect your account.")
        }
        headers.putAll(auth)
        arguments.put("context", contextOverride ?: ctx)
        return JSONObject(request(url, arguments, headers))
    }

    private fun browseDocument(id: String? = null, params: String? = null, continuation: String? = null): JSONObject {
        return post("browse", JSONObject().apply {
            id?.let { put("browseId", it) }; params?.let { put("params", it) }
        }, continuation)
    }

    suspend fun search(query: String, kind: YouTubeKind? = null, continuation: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val filter = when (kind) {
            YouTubeKind.SONG -> YouTubeSearchFilter.SONG
            YouTubeKind.ALBUM -> YouTubeSearchFilter.ALBUM
            YouTubeKind.ARTIST -> YouTubeSearchFilter.ARTIST
            YouTubeKind.PLAYLIST -> YouTubeSearchFilter.COMMUNITY_PLAYLIST
            null -> null
        }
        searchFiltered(query, filter, continuation)
    }

    suspend fun searchFiltered(query: String, filter: YouTubeSearchFilter?, continuation: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (continuation == null) {
            body.put("query", query)
            filter?.let { body.put("params", it.value) }
        }
        val doc = post("search", body, continuation)
        YouTubePage(
            parseRecords(doc).filter { filter?.kind == null || it.remoteKind == filter.kind },
            continuationOf(doc), parseSections(doc)
        )
    }

    suspend fun searchSummary(query: String): List<YouTubeSection> = withContext(Dispatchers.IO) {
        parseSections(post("search", JSONObject().put("query", query)))
    }

    suspend fun suggestions(input: String): YouTubeSuggestions = withContext(Dispatchers.IO) {
        if (input.isBlank()) return@withContext YouTubeSuggestions(emptyList(), emptyList())
        parseSuggestions(post("music/get_search_suggestions", JSONObject().put("input", input.take(200))))
    }
    suspend fun home(): YouTubePage = withContext(Dispatchers.IO) {
        // Render page 0 immediately (~0.25s) instead of draining the infinite feed before first paint.
        val doc = browseDocument("FEmusic_home")
        YouTubePage(parseRecords(doc).distinctBy { it.id }, homeContinuationOf(doc), parseHomeSections(doc))
    }
    suspend fun homeContinuation(continuation: String): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc).distinctBy { it.id }, homeContinuationOf(doc), parseHomeSections(doc))
    }
    suspend fun explore(kind: YouTubeKind?, continuation: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val doc = if (continuation == null) browseDocument(if (kind == YouTubeKind.ALBUM) "FEmusic_new_releases_albums" else "FEmusic_explore")
                  else browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc).filter { kind == null || it.remoteKind == kind }, continuationOf(doc))
    }
    suspend fun browse(id: String, params: String? = null): JSONObject = withContext(Dispatchers.IO) {
        browseDocument(id, params)
    }
    suspend fun browsePage(id: String, params: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(id, params)
        YouTubePage(parseRecords(doc), continuationOf(doc), parseSections(doc))
    }
    suspend fun albumSongs(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val doc = browseDocument("VL${playlistId.removePrefix("VL")}")
        loadTrackPages(doc)
    }
    suspend fun artist(browseId: String): YouTubeArtistPage = withContext(Dispatchers.IO) {
        val doc = browseDocument(browseId)
        val header = findObject(doc, "musicImmersiveHeaderRenderer") ?: findObject(doc, "musicVisualHeaderRenderer")
            ?: throw IOException("YouTube Music did not return an artist header.")
        YouTubeArtistPage(
            title = header.optJSONObject("title")?.let(::readText).orEmpty(),
            artUri = thumbnail(header),
            description = header.optJSONObject("description")?.let(::readText),
            sections = parseSections(doc),
            shuffleEndpoint = watchEndpoint(header.optJSONObject("playButton")?.optJSONObject("buttonRenderer")?.optJSONObject("navigationEndpoint")),
            radioEndpoint = watchEndpoint(header.optJSONObject("startRadioButton")?.optJSONObject("buttonRenderer")?.optJSONObject("navigationEndpoint"))
        )
    }
    suspend fun artistItems(endpoint: YouTubeEndpoint): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(endpoint.browseId, endpoint.params)
        YouTubePage(parseRecords(doc), continuationOf(doc), parseSections(doc))
    }
    suspend fun artistItemsContinuation(continuation: String): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc), continuationOf(doc), parseSections(doc))
    }
    suspend fun playlist(playlistId: String): YouTubeCollectionPage = withContext(Dispatchers.IO) {
        val id = playlistId.removePrefix("VL")
        val doc = browseDocument("VL$id")
        val header = findObject(doc, "musicResponsiveHeaderRenderer")
            ?: findObject(doc, "musicEditablePlaylistDetailHeaderRenderer")?.let { it.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer") }
            ?: throw IOException("YouTube Music did not return a playlist header.")
        val shuffle = endpointForIcon(header, "MUSIC_SHUFFLE")
        val radio = endpointForIcon(header, "MIX")
        val record = collectionRecord(YouTubeKind.PLAYLIST, "VL$id", header).copy(
            remoteShuffleEndpoint = shuffle, remoteRadioEndpoint = radio
        )
        YouTubeCollectionPage(record, tracksFrom(doc), continuationOf(doc), shuffle, radio)
    }
    suspend fun playlistContinuation(continuation: String): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc).filter { it.remoteKind == YouTubeKind.SONG }, continuationOf(doc), parseSections(doc))
    }
    suspend fun explorePage(): YouTubeExplorePage = withContext(Dispatchers.IO) {
        val doc = browseDocument("FEmusic_explore")
        val releases = mutableListOf<Record>()
        val moods = mutableListOf<YouTubeMoodGenre>()
        visit(doc) { parent ->
            val carousel = parent.optJSONObject("musicCarouselShelfRenderer") ?: return@visit
            val header = carousel.optJSONObject("header")?.let { findObject(it, "musicCarouselShelfBasicHeaderRenderer") } ?: return@visit
            val browse = findObject(header, "moreContentButton")?.optJSONObject("buttonRenderer")
                ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return@visit
            when (browse.optString("browseId")) {
                "FEmusic_new_releases_albums" -> releases += parseRecords(carousel).filter { it.remoteKind == YouTubeKind.ALBUM }
                "FEmusic_moods_and_genres" -> moods += parseMoodGenres(carousel)
            }
        }
        if (releases.isEmpty() && moods.isEmpty()) {
            val sections = parseSections(doc)
            releases += sections.flatMap { it.records }.filter { it.remoteKind == YouTubeKind.ALBUM }
            moods += parseMoodGenres(doc)
        }
        YouTubeExplorePage(releases.distinctBy { it.id }, moods.distinctBy { it.endpoint })
    }
    suspend fun newReleaseAlbums(): List<Record> = withContext(Dispatchers.IO) {
        parseRecords(browseDocument("FEmusic_new_releases_albums")).filter { it.remoteKind == YouTubeKind.ALBUM }
    }
    suspend fun moodAndGenres(): List<YouTubeMoodGenre> = withContext(Dispatchers.IO) {
        parseMoodGenres(browseDocument("FEmusic_moods_and_genres"))
    }
    suspend fun likedPlaylists(): List<Record> = withContext(Dispatchers.IO) {
        if (!session.enabled) throw IOException("Connect your YouTube Music account to load liked playlists.")
        parseRecords(browseDocument("FEmusic_liked_playlists")).filter { it.remoteKind == YouTubeKind.PLAYLIST }
    }
    suspend fun next(videoId: String, playlistId: String? = null): JSONObject = withContext(Dispatchers.IO) {
        post("next", JSONObject().put("videoId", videoId).apply { playlistId?.let { put("playlistId", it) } })
    }
    suspend fun nextPage(endpoint: YouTubeWatchEndpoint, continuation: String? = null): YouTubeNextPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            endpoint.videoId?.let { put("videoId", it) }
            endpoint.playlistId?.let { put("playlistId", it) }
            endpoint.playlistSetVideoId?.let { put("playlistSetVideoId", it) }
            endpoint.index?.let { put("index", it) }
            endpoint.params?.let { put("params", it) }
            continuation?.let { put("continuation", it) }
        }
        val doc = post("next", body)
        parseNextPage(doc, endpoint)
    }
    suspend fun queue(videoIds: List<String>, playlistId: String? = null): JSONObject = withContext(Dispatchers.IO) {
        if (videoIds.size > 1000) throw IllegalArgumentException("YouTube Music queue accepts at most 1000 video IDs.")
        post("music/get_queue", JSONObject().apply {
            if (videoIds.isNotEmpty()) put("videoIds", JSONArray(videoIds))
            playlistId?.let { put("playlistId", it) }
        })
    }
    suspend fun queueTracks(videoIds: List<String> = emptyList(), playlistId: String? = null): List<Track> = withContext(Dispatchers.IO) {
        val doc = queue(videoIds, playlistId)
        val tracks = mutableListOf<Track>()
        visit(doc) { obj ->
            val rows = obj.optJSONArray("queueDatas") ?: return@visit
            for (index in 0 until rows.length()) {
                val renderer = rows.optJSONObject(index)?.optJSONObject("content")?.optJSONObject("playlistPanelVideoRenderer") ?: continue
                trackFromPanel(renderer)?.let(tracks::add)
            }
        }
        tracks
    }
    internal suspend fun lyrics(endpoint: YouTubeEndpoint): ProviderLyrics = withContext(Dispatchers.IO) {
        val doc = browseDocument(endpoint.browseId, endpoint.params)
        val native = parseProviderTimedLyrics(findObject(doc,"timedLyricsModel")?.optJSONObject("lyricsData"))
        native ?: ProviderLyrics(findObject(doc, "musicDescriptionShelfRenderer")?.optJSONObject("description")
            ?.let(::readText)?.ifBlank { null },emptyList())
    }
    suspend fun related(endpoint: YouTubeEndpoint): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(endpoint.browseId, endpoint.params)
        YouTubePage(parseRecords(doc), continuationOf(doc), parseSections(doc))
    }
    suspend fun transcript(videoId: String): List<YouTubeTranscriptCue> = withContext(Dispatchers.IO) {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw IOException("Invalid track ID.")
        val client = publicProfile()
        val context = JSONObject().put("client", JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", com.metrolist.innertubex.models.YouTubeClient.WEB.clientVersion)
            put("hl", language)
            put("gl", country)
            client.visitor?.let { put("visitorData", it) }
        })
        val token = transcriptParams(videoId)
        val doc = post("get_transcript", JSONObject().put("params", token), contextOverride = context)
        val result = mutableListOf<YouTubeTranscriptCue>()
        visit(doc) { obj ->
            val cue = obj.optJSONObject("transcriptCueRenderer") ?: return@visit
            val text = cue.optJSONObject("cue")?.optString("simpleText")?.trim('♪', ' ').orEmpty()
            if (text.isNotBlank()) result += YouTubeTranscriptCue(cue.optLong("startOffsetMs"), cue.optLong("durationMs"), text)
        }
        result
    }
    suspend fun visitorData(refresh: Boolean = false): String? = withContext(Dispatchers.IO) {
        val current = publicProfile()
        if (!refresh) return@withContext current.visitor
        val visitor = visitorFromServiceWorker(request("$origin/sw.js_data")) ?: return@withContext current.visitor
        current.copy(visitor = visitor, fetchedAt = System.currentTimeMillis()).also { updated ->
            synchronized(this@InnerTubeClient) {
                profile = updated
                prefs.edit().putString("visitor", visitor).putLong("fetched", updated.fetchedAt).apply()
            }
        }.visitor
    }
    internal fun currentVisitorData(): String? = profile?.visitor ?: prefs.getString("visitor", null)

    /** Anonymous native player request (iOS 2AMB / iOS Producer). Never sends account credentials. */
    internal fun nativePlayerDocument(
        spec: com.metrolist.innertubex.models.YouTubeClient,
        videoId: String,
        params: String? = null
    ): JSONObject {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw RemoteAudioUnavailable("Invalid track ID.")
        if (session.enabled) throw RemoteAudioUnavailable("Native anonymous player is not used for a connected account.")
        val visitor = currentVisitorData()
        val body = buildNativePlayerBody(spec, videoId, language, country, visitor, params)
        return try {
            JSONObject(request(
                "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                body, nativePlayerHeaders(spec, visitor), spec.userAgent
            ))
        } catch (error: IOException) {
            ErrorReporter.report("playback", "player_" + spec.clientName.lowercase(Locale.ROOT),
                error, (error as? CatalogHttpException)?.status)
            throw error
        }
    }

    private fun playerDocument(videoId: String): JSONObject {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw RemoteAudioUnavailable("Invalid track ID.")
        return post("player", JSONObject().put("videoId", videoId)
            .put("playbackContext", JSONObject().put("contentPlaybackContext",
                JSONObject().put("html5Preference", "HTML5_PREF_WANTS"))))
    }

    /** Verify the signed-in account before enabling it for playback. */
    internal suspend fun verifyAccount(candidate: MusicPageSession): YouTubeAccountInfo = withContext(Dispatchers.IO) {
        accountInfo(verifySession = true, candidate = candidate)
    }

    suspend fun accountInfo(): YouTubeAccountInfo = withContext(Dispatchers.IO) {
        accountInfo(verifySession = false)
    }

    private fun accountInfo(verifySession: Boolean, candidate: MusicPageSession? = null): YouTubeAccountInfo {
        val doc = post("account/account_menu", JSONObject(), verifySession = verifySession, candidate = candidate)
        val header = findObject(doc, "activeAccountHeaderRenderer")
            ?: throw IOException("YouTube Music did not confirm a signed-in account. Finish sign-in and try again.")
        return YouTubeAccountInfo(
            name = header.optJSONObject("accountName")?.let(::readText)?.takeIf { it.isNotBlank() } ?: "YouTube Music account",
            email = header.optJSONObject("email")?.let(::readText)?.ifBlank { null },
            channelHandle = header.optJSONObject("channelHandle")?.let(::readText)?.ifBlank { null }
        )
    }

    suspend fun playerInfo(videoId: String): JSONObject = withContext(Dispatchers.IO) {
        playerDocument(videoId)
    }

    /** Read reported format properties only; never resolve or fetch audio for a quality badge. */
    internal suspend fun audioQualityMetadata(videoId:String):TrackQualityProfile? {
        val revision=session.revision
        val connected=session.enabled
        val response=playerInfo(videoId)
        currentCoroutineContext().ensureActive()
        if(revision!=session.revision || connected!=session.enabled)return null
        val formats=reportedAudioMetadata(response)
        val profile=qualityProfile(formats,System.currentTimeMillis()) ?: return null
        withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            if(revision==session.revision && connected==session.enabled) {
                QualityCatalog.init(appContext)
                QualityCatalog.record("yt:"+videoId,formats)
            }
        }
        return profile
    }

    /** Refresh cached public page configuration; retry only with the unchanged account. */
    internal suspend fun reloadPlayerInfo(videoId: String, expectedRevision: Long): JSONObject =
        withContext(Dispatchers.IO) {
            if (!session.enabled || session.revision != expectedRevision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            publicProfile(forceRefresh = true)
            if (!session.enabled || session.revision != expectedRevision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            val result = playerDocument(videoId)
            if (!session.enabled || session.revision != expectedRevision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            result
        }

    internal fun resolveAudio(videoId: String, downloadQuality:`in`.nishantapps.vesper.data.downloads.DownloadQuality?=null): RemoteAudioStream {
        val cpn = generateClientPlaybackNonce()
        if (session.enabled) {
            val revision = session.revision
            val doc = playerDocument(videoId)
            if (!session.enabled || session.revision != revision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            recordQuality(videoId,doc)
            return authorizedAccountStream(doc,downloadQuality ?: `in`.nishantapps.vesper.data.downloads.DownloadQuality.HIGH)
        }
        var lastFailure: RemoteAudioUnavailable? = null
        for ((spec, params) in listOf(
            NativePlayerSpecs.IOS to NativePlayerSpecs.IOS_DIRECT_PARAMS,
            NativePlayerSpecs.IOS_PRODUCER to null
        )) {
            val doc = try {
                nativePlayerDocument(spec, videoId, params)
            } catch (error: CatalogHttpException) {
                lastFailure = RemoteAudioUnavailable("YouTube player request failed (HTTP " + error.status + ").")
                continue
            }
            val denial = playbackAccessFailure(doc)
            if (denial != null) {
                if (denial.first in hardPlaybackDenials) throw RemoteAudioUnavailable(denial.second)
                lastFailure = RemoteAudioUnavailable(denial.second)
                continue
            }
            val stream = nativeAudioStreamFromPlayer(
                doc, spec, allowMuxed = downloadQuality==null && spec == NativePlayerSpecs.IOS_PRODUCER, cpn = cpn, downloadQuality=downloadQuality
            )
            if (stream != null) {
                recordQuality(videoId,doc)
                return stream
            }
            lastFailure = RemoteAudioUnavailable(AudioFailure.MISSING_URL.explanation)
        }
        throw lastFailure ?: RemoteAudioUnavailable("Native playback is unavailable for this track.")
    }

    /** Remember the real audio ladder for quality badges. Never stores signed URLs. */
    private fun recordQuality(videoId:String,response:JSONObject) {
        runCatching {
            QualityCatalog.init(appContext)
            QualityCatalog.record("yt:"+videoId,availableAudioFormats(response))
        }
    }

    suspend fun details(record: Record): Record = withContext(Dispatchers.IO) {
        val id = record.remoteId ?: return@withContext record
        if (record.remoteKind == YouTubeKind.SONG) return@withContext record
        if (record.remoteKind == YouTubeKind.ARTIST) {
            val page = artist(id)
            val tracks = page.sections.flatMap { section ->
                section.records.filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }
            }.distinctBy { it.id }
            return@withContext record.copy(
                title = page.title.ifBlank { record.title }, artUri = page.artUri ?: record.artUri,
                tracks = tracks.map { it.copy(destinations=it.destinationsIn(record.copy(title=page.title.ifBlank{record.title}))) }, remoteSections = page.sections,
                remoteShuffleEndpoint = page.shuffleEndpoint, remoteRadioEndpoint = page.radioEndpoint
            )
        }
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
            ?: if (record.remoteKind == YouTubeKind.PLAYLIST) tracks.firstNotNullOfOrNull { it.artUri } else null
        record.copy(
            title = title, artist = author, artUri = art, tracks = tracks.distinctBy { it.id }.map { it.copy(destinations=it.destinationsIn(record.copy(title=title))) },
            remoteSections = if (record.remoteKind == YouTubeKind.ALBUM) parseSections(doc) else record.remoteSections,
            remoteShuffleEndpoint = if (record.remoteKind == YouTubeKind.PLAYLIST) endpointForIcon(doc, "MUSIC_SHUFFLE") else record.remoteShuffleEndpoint,
            remoteRadioEndpoint = if (record.remoteKind == YouTubeKind.PLAYLIST) endpointForIcon(doc, "MIX") else record.remoteRadioEndpoint
        )
    }
    private fun loadTrackPages(initial: JSONObject): List<Track> {
        val tracks = parseRecords(initial).filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }.toMutableList()
        var token = continuationOf(initial)
        val seen = mutableSetOf<String>()
        while (token != null && seen.size < 5) {
            val next = token ?: break
            if (!seen.add(next)) break
            val doc = try { browseDocument(continuation = next) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                ErrorReporter.report("catalog", "track_continuation", error)
                break
            }
            tracks += parseRecords(doc).filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }
            token = continuationOf(doc)
        }
        return tracks.distinctBy { it.id }
    }

    companion object {
        internal fun transcriptParams(videoId: String): String =
            Base64.getEncoder().encodeToString("\n\u000b$videoId".toByteArray(Charsets.UTF_8))

        private fun collectionRecord(kind: YouTubeKind, id: String, header: JSONObject): Record {
            val title = header.optJSONObject("title")?.let(::readText)?.ifBlank { null } ?: "YouTube Music"
            val artist = header.optJSONObject("straplineTextOne")?.let(::readText)?.ifBlank { null } ?: "YouTube Music"
            return Record(
                id = "yt-${kind.name.lowercase(Locale.ROOT)}-$id", title = title, artist = artist,
                source = Source.YOUTUBE, genre = kind.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() },
                artUri = thumbnail(header), tracks = emptyList(), remoteKind = kind, remoteId = id
            )
        }

        private fun tracksFrom(doc: JSONObject): List<Track> =
            parseRecords(doc).filter { it.remoteKind == YouTubeKind.SONG }.flatMap { it.tracks }.distinctBy { it.id }

        private fun browseEndpoint(node: JSONObject?): YouTubeEndpoint? {
            val browse = node?.optJSONObject("browseEndpoint") ?: return null
            val id = browse.optString("browseId").takeIf { it.isNotBlank() } ?: return null
            return YouTubeEndpoint(id, browse.optString("params").ifBlank { null })
        }

        internal fun watchEndpoint(node: JSONObject?): YouTubeWatchEndpoint? {
            val endpoint = node?.optJSONObject("watchEndpoint") ?: node?.optJSONObject("watchPlaylistEndpoint") ?: return null
            val videoId = endpoint.optString("videoId").ifBlank { null }
            val playlistId = endpoint.optString("playlistId").ifBlank { null }
            if (videoId == null && playlistId == null) return null
            return YouTubeWatchEndpoint(
                videoId = videoId, playlistId = playlistId,
                playlistSetVideoId = endpoint.optString("playlistSetVideoId").ifBlank { null },
                index = if (endpoint.has("index")) endpoint.optInt("index") else null,
                params = endpoint.optString("params").ifBlank { null }
            )
        }

        private fun endpointForIcon(root: JSONObject, iconType: String): YouTubeWatchEndpoint? {
            var endpoint: YouTubeWatchEndpoint? = null
            visit(root) { parent ->
                val item = parent.optJSONObject("menuNavigationItemRenderer") ?: return@visit
                if (item.optJSONObject("icon")?.optString("iconType") == iconType) {
                    endpoint = watchEndpoint(item.optJSONObject("navigationEndpoint"))
                }
            }
            return endpoint
        }

        internal fun parseSections(doc: JSONObject): List<YouTubeSection> {
            val contents = findObject(doc, "sectionListRenderer")?.optJSONArray("contents") ?: return emptyList()
            return (0 until contents.length()).mapNotNull { index ->
                val content = contents.optJSONObject(index) ?: return@mapNotNull null
                val shelf = content.optJSONObject("musicShelfRenderer")
                val carousel = content.optJSONObject("musicCarouselShelfRenderer")
                val grid = content.optJSONObject("gridRenderer")
                val card = content.optJSONObject("musicCardShelfRenderer")
                val titleObject = shelf?.optJSONObject("title")
                    ?: carousel?.optJSONObject("header")?.let { findObject(it, "musicCarouselShelfBasicHeaderRenderer")?.optJSONObject("title") }
                    ?: grid?.optJSONObject("header")?.let { findObject(it, "gridHeaderRenderer")?.optJSONObject("title") }
                    ?: card?.optJSONObject("header")?.let { findObject(it, "musicCardShelfHeaderBasicRenderer")?.optJSONObject("title") }
                    ?: return@mapNotNull null
                val records = parseRecords(content)
                if (records.isEmpty()) return@mapNotNull null
                val moreButton = carousel?.optJSONObject("header")?.let { findObject(it, "moreContentButton") }
                    ?: grid?.optJSONObject("header")?.let { findObject(it, "moreContentButton") }
                    ?: shelf?.optJSONObject("bottomEndpoint")
                val more = browseEndpoint(
                    moreButton?.optJSONObject("buttonRenderer")?.optJSONObject("navigationEndpoint")
                        ?: moreButton?.optJSONObject("navigationEndpoint")
                        ?: moreButton
                )
                YouTubeSection(readText(titleObject), records, more)
            }
        }

        /** Keep Home shelves in response order, including continuation shelf renderers. */
        internal fun parseHomeSections(doc: JSONObject): List<YouTubeSection> {
            val sections = mutableListOf<YouTubeSection>()
            val kinds = listOf("musicCarouselShelfRenderer", "musicShelfRenderer", "gridRenderer",
                "musicCardShelfRenderer", "musicImmersiveHeaderRenderer",
                "musicCarouselShelfContinuation", "musicShelfContinuation", "gridContinuation")
            visit(doc) { parent ->
                for (kind in kinds) {
                    val shelf = parent.optJSONObject(kind) ?: continue
                    val header = shelf.optJSONObject("header")
                    val basic = header?.let {
                        findObject(it, "musicCarouselShelfBasicHeaderRenderer")
                            ?: findObject(it, "musicCardShelfHeaderBasicRenderer")
                            ?: findObject(it, "gridHeaderRenderer")
                            ?: it
                    }
                    val title = (basic?.optJSONObject("title") ?: shelf.optJSONObject("title")
                        ?: shelf.optJSONObject("headline"))?.let(::readText)?.trim().orEmpty()
                    val subtitle = (basic?.optJSONObject("strapline") ?: basic?.optJSONObject("subtitle")
                        ?: shelf.optJSONObject("subtitle"))?.let(::readText).orEmpty()
                    val records = parseRecords(shelf).let { records ->
                        if (kind == "musicCardShelfRenderer") (listOfNotNull(record(shelf)) + records).distinctBy { it.id }
                        else records
                    }
                    val destinations = parseMoodGenres(shelf)
                    if (records.isEmpty() && destinations.isEmpty()) continue
                    val button = header?.let { findObject(it, "moreContentButton") }
                        ?: shelf.optJSONObject("bottomEndpoint")
                    val more = browseEndpoint(button?.optJSONObject("buttonRenderer")?.optJSONObject("navigationEndpoint")
                        ?: button?.optJSONObject("navigationEndpoint") ?: button)
                    val layout = when {
                        kind.contains("Card") || kind.contains("Immersive") -> HomeLayout.FEATURE
                        kind.contains("grid", true) -> HomeLayout.GRID
                        kind.contains("musicShelf", true) -> HomeLayout.LIST
                        else -> HomeLayout.CAROUSEL
                    }
                    sections += YouTubeSection(title.ifBlank { "More music" }, records, more, subtitle, layout, destinations)
                }
            }
            return mergeHomeSections(emptyList(), sections)
        }

        internal fun parseMoodGenres(doc: JSONObject): List<YouTubeMoodGenre> {
            val result = mutableListOf<YouTubeMoodGenre>()
            visit(doc) { parent ->
                val button = parent.optJSONObject("musicNavigationButtonRenderer") ?: return@visit
                val endpoint = browseEndpoint(button.optJSONObject("navigationEndpoint")) ?: return@visit
                val title = button.optJSONObject("buttonText")?.let(::readText)
                    ?: button.optJSONObject("text")?.let(::readText).orEmpty()
                if (title.isNotBlank()) result += YouTubeMoodGenre(title, endpoint, thumbnail(button))
            }
            return result.distinctBy { it.endpoint }
        }

        internal fun parseNextPage(doc:JSONObject, endpoint:YouTubeWatchEndpoint):YouTubeNextPage {
            val panel=findObject(doc,"playlistPanelRenderer") ?: findObject(doc,"playlistPanelContinuation")
            val items=mutableListOf<Track>()
            var selected:Int?=null
            var automix:YouTubeWatchEndpoint?=null
            val contents=panel?.optJSONArray("contents")
            if(contents!=null) for(i in 0 until contents.length()) {
                val row=contents.optJSONObject(i) ?: continue
                val direct=row.optJSONObject("playlistPanelVideoRenderer")
                val wrapper=row.optJSONObject("playlistPanelVideoWrapperRenderer")
                val renderer=direct ?: wrapper?.optJSONObject("primaryRenderer")?.optJSONObject("playlistPanelVideoRenderer")
                if(renderer!=null) {
                    val track=trackFromPanel(renderer) ?: continue
                    if(renderer.optBoolean("selected")) selected=items.size
                    items+=track
                }
                val mix=row.optJSONObject("automixPreviewVideoRenderer")
                if(mix!=null && automix==null) {
                    val navigation=findObject(mix,"automixPlaylistVideoRenderer")?.optJSONObject("navigationEndpoint")
                        ?: mix.optJSONObject("navigationEndpoint")
                    automix=watchEndpoint(navigation)
                }
            }
            // Some continuation responses wrap rows in appendContinuationItemsAction.
            val appended=findObject(doc,"appendContinuationItemsAction")?.optJSONArray("continuationItems")
            if(panel==null && appended!=null) for(i in 0 until appended.length()) {
                val row=appended.optJSONObject(i) ?: continue
                val renderer=row.optJSONObject("playlistPanelVideoRenderer")
                    ?: row.optJSONObject("playlistPanelVideoWrapperRenderer")?.optJSONObject("primaryRenderer")
                        ?.optJSONObject("playlistPanelVideoRenderer")
                renderer?.let(::trackFromPanel)?.let(items::add)
            }
            val tabs=findObject(doc,"watchNextTabbedResultsRenderer")?.optJSONArray("tabs")
            fun endpointAt(index:Int):YouTubeEndpoint? {
                val browse=tabs?.optJSONObject(index)?.optJSONObject("tabRenderer")?.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
                val id=browse?.optString("browseId")?.takeIf { it.isNotBlank() } ?: return null
                return YouTubeEndpoint(id,browse.optString("params").ifBlank { null })
            }
            return YouTubeNextPage(
                title=findObject(doc,"musicQueueHeaderRenderer")?.optJSONObject("subtitle")?.let(::readText),
                tracks=items.distinctBy { it.id },
                currentIndex=selected?.let { items.getOrNull(it)?.id }?.let { id -> items.distinctBy { it.id }.indexOfFirst { it.id==id } },
                lyrics=endpointAt(1),related=endpointAt(2),
                continuation=panel?.let(::continuationOf) ?: if(appended!=null) continuationOf(doc) else null,
                endpoint=endpoint,automix=automix
            )
        }

        internal fun songDestinations(vararg text:JSONObject?):SongDestinations {
            val links=mutableListOf<SongDestination>()
            for(obj in text) {
                val runs=obj?.optJSONArray("runs") ?: continue
                for(i in 0 until runs.length()) {
                    val run=runs.optJSONObject(i) ?: continue
                    val endpoint=run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                    val id=endpoint.optString("browseId")
                    val kind=when {
                        validDestination(id,YouTubeKind.ALBUM)->YouTubeKind.ALBUM
                        validDestination(id,YouTubeKind.ARTIST)->YouTubeKind.ARTIST
                        else->continue
                    }
                    val title=run.optString("text").trim().take(512)
                    if(title.isNotBlank())links+=SongDestination(id,title,kind,endpoint.optString("params").ifBlank{null})
                }
            }
            return SongDestinations(links.firstOrNull{it.kind==YouTubeKind.ALBUM},
                links.filter{it.kind==YouTubeKind.ARTIST}.distinctBy{it.id}.take(20))
        }

        internal fun trackFromPanel(renderer: JSONObject): Track? {
            val videoId = renderer.optString("videoId").takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return null
            val title = renderer.optJSONObject("title")?.let(::readText)?.ifBlank { null } ?: return null
            val duration = renderer.optJSONObject("lengthText")?.let(::readText)?.let(::duration) ?: 0
            return Track(title, duration, "https://music.youtube.com/watch?v=$videoId", "yt-track-$videoId",
                thumbnail(renderer), renderer.optJSONObject("shortBylineText")?.let(::readText)?.ifBlank { null },
                destinations=songDestinations(renderer.optJSONObject("shortBylineText"),renderer.optJSONObject("longBylineText")))
        }

        internal fun decodeContentEncoding(input: InputStream, contentEncoding: String?): InputStream =
            contentEncoding.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).asReversed()
                .fold(input) { stream, encoding ->
                    when (encoding.lowercase(Locale.ROOT)) {
                        "identity" -> stream
                        "gzip", "x-gzip" -> GZIPInputStream(stream)
                        "deflate" -> InflaterInputStream(stream)
                        "br" -> BrotliInputStream(stream)
                        else -> throw IOException("Unsupported response encoding: $encoding")
                    }
                }

        private val rendererKeys = setOf("musicTwoRowItemRenderer", "musicResponsiveListItemRenderer", "musicMultiRowListItemRenderer", "musicCardShelfRenderer")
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
        internal fun thumbnail(node: JSONObject): String? {
            // Prefer the item's own artwork over images nested in its menus or overlays.
            val roots = listOfNotNull(node.optJSONObject("thumbnail"),
                node.optJSONObject("thumbnailRenderer"), node.optJSONObject("image"),
                node.optJSONObject("thumbnailViewModel"), node.optJSONObject("avatar"),
                node.optJSONObject("foregroundThumbnail"))
            fun best(root: JSONObject): String? {
                val candidates = mutableListOf<Pair<String, Long>>()
                visit(root) { obj ->
                    for (key in listOf("thumbnails", "sources")) {
                        val arr = obj.optJSONArray(key) ?: continue
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val url = normalizedArtworkUrl(item.optString("url")) ?: continue
                            val size = item.optInt("width").toLong().coerceAtLeast(0) *
                                item.optInt("height", item.optInt("width")).toLong().coerceAtLeast(0)
                            candidates += url to size
                        }
                    }
                }
                return candidates.maxByOrNull { it.second }?.first
            }
            for (root in roots) best(root)?.let { return it }
            for (key in listOf("musicThumbnailRenderer", "croppedSquareThumbnailRenderer", "thumbnailViewModel")) {
                findObject(node, key)?.let(::best)?.let { return it }
            }
            return null
        }
        private fun duration(value: String): Int {
            val match = Regex("\\b\\d{1,3}:\\d{2}(?::\\d{2})?\\b").find(value)?.value ?: return 0
            return match.split(':').fold(0) { sum, part -> sum * 60 + (part.toIntOrNull() ?: 0) }
        }
        private fun record(node: JSONObject): Record? {
            val titleObj = column(node, 0) ?: node.optJSONObject("title")
                ?: node.optJSONObject("headline") ?: return null
            val title = readText(titleObj).trim().takeIf { it.isNotBlank() } ?: return null
            val subtitleObj = column(node, 1) ?: node.optJSONObject("subtitle")
            val subtitle = subtitleObj?.let(::readText).orEmpty()
            val nav = firstRun(titleObj)?.optJSONObject("navigationEndpoint")
                ?: node.optJSONObject("navigationEndpoint") ?: node.optJSONObject("onTap")
            val browse = nav?.optJSONObject("browseEndpoint")
            val browseId = browse?.optString("browseId")?.takeIf { it.isNotBlank() }
            val pageType = browse?.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
            val watch = nav?.optJSONObject("watchEndpoint")
                ?: findObject(node.optJSONObject("overlay") ?: JSONObject(), "watchEndpoint")
                ?: findObject(node.optJSONObject("thumbnailOverlay") ?: JSONObject(), "watchEndpoint")
                ?: findObject(node.optJSONObject("onTap") ?: JSONObject(), "watchEndpoint")
            val videoId = (node.optJSONObject("playlistItemData")?.optString("videoId")?.ifBlank { null }
                ?: watch?.optString("videoId")?.ifBlank { null })?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            val kind = when {
                pageType.contains("ALBUM") || browseId?.startsWith("MPRE") == true -> YouTubeKind.ALBUM
                pageType.contains("PLAYLIST") || browseId?.startsWith("VL") == true ||
                    browseId?.startsWith("MPSPPL") == true || browseId?.startsWith("MPSP") == true -> YouTubeKind.PLAYLIST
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
                "https://music.youtube.com/watch?v=$remoteId", "yt-track-$remoteId", thumbnail(node), author,destinations=songDestinations(subtitleObj,column(node,2),column(node,3)))) else emptyList()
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
        internal fun parseSuggestions(doc: JSONObject): YouTubeSuggestions {
            val queries = linkedSetOf<String>()
            visit(doc) { obj ->
                val text = obj.optJSONObject("searchSuggestionRenderer")
                    ?.optJSONObject("suggestion")?.let(::readText)?.trim().orEmpty()
                if (text.isNotBlank()) queries.add(text)
            }
            return YouTubeSuggestions(queries.take(8), parseRecords(doc).take(5))
        }
        /** Prefer feed-level continuation over tokens belonging to an individual shelf. */
        internal fun homeContinuationOf(doc: JSONObject): String? {
            for (name in listOf("sectionListContinuation", "sectionListRenderer")) {
                val root = findObject(doc, name) ?: continue
                root.optJSONArray("continuations")?.let { items ->
                    for (i in 0 until items.length()) {
                        items.optJSONObject(i)?.let(::continuationOf)?.let { return it }
                    }
                }
                root.optJSONArray("contents")?.let { items ->
                    for (i in 0 until items.length()) {
                        items.optJSONObject(i)?.optJSONObject("continuationItemRenderer")
                            ?.let(::continuationOf)?.let { return it }
                    }
                }
            }
            for (name in listOf("appendContinuationItemsAction", "reloadContinuationItemsCommand")) {
                val items = findObject(doc, name)?.optJSONArray("continuationItems") ?: continue
                for (i in 0 until items.length()) {
                    items.optJSONObject(i)?.optJSONObject("continuationItemRenderer")
                        ?.let(::continuationOf)?.let { return it }
                }
            }
            // The provider may return a standalone continuation shelf.
            return continuationOf(doc)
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
