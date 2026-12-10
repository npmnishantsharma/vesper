package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.downloads.AudioFormatInfo
import `in`.nishantapps.vesper.data.downloads.DownloadQuality
import `in`.nishantapps.vesper.data.downloads.selectFormatForQuality

import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.PlayerConfig
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.selectBestAudioFormat
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.YouTubeLocale
import com.metrolist.innertubex.models.response.PlayerResponse.StreamingData.Format
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrChunk
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale

/** Native playback profiles verified against yt_playback_decoder.py and innertubex v0.13.2. */
internal object NativePlayerSpecs {
    val IOS = YouTubeClient.IOS.copy(
        clientName = "IOS",
        clientVersion = "21.26.4",
        clientId = "5",
        userAgent = "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        osName = "iPhone",
        osVersion = "18.3.2.22D82",
        deviceMake = "Apple",
        deviceModel = "iPhone16,2"
    )
    val IOS_PRODUCER = YouTubeClient.IOS_PRODUCER
    const val IOS_DIRECT_PARAMS = "2AMB"
}

/** Content/account policy denials: never retry under another client or identity. */
internal val hardPlaybackDenials = setOf(
    "age_restricted", "account_restricted", "region_unavailable",
    "entitlement_required", "content_unavailable", "protected"
)

internal fun buildNativePlayerBody(
    spec: YouTubeClient,
    videoId: String,
    hl: String = "en",
    gl: String = "IN",
    visitorData: String? = null,
    params: String? = null
): JSONObject {
    val client = JSONObject().apply {
        put("clientName", spec.clientName)
        put("clientVersion", spec.clientVersion)
        put("userAgent", spec.userAgent)
        spec.osName?.let { put("osName", it) }
        spec.osVersion?.let { put("osVersion", it) }
        spec.deviceMake?.let { put("deviceMake", it) }
        spec.deviceModel?.let { put("deviceModel", it) }
        put("hl", hl)
        put("gl", gl)
        visitorData?.takeIf { it.isNotBlank() }?.let { put("visitorData", it) }
    }
    return JSONObject()
        .put("context", JSONObject().put("client", client))
        .put("videoId", videoId)
        .put("contentCheckOk", true)
        .put("racyCheckOk", true)
        .put("videoCheckOk", true)
        .put("playbackContext", JSONObject().put("contentPlaybackContext",
            JSONObject().put("html5Preference", "HTML5_PREF_WANTS")))
        .apply { params?.let { put("params", it) } }
}

internal fun nativePlayerHeaders(spec: YouTubeClient, visitorData: String? = null): Map<String, String> =
    buildMap {
        put("User-Agent", spec.userAgent)
        put("X-YouTube-Client-Name", spec.clientId)
        put("X-YouTube-Client-Version", spec.clientVersion)
        put("X-Goog-Api-Format-Version", "1")
        put("Origin", "https://www.youtube.com")
        put("Referer", "https://www.youtube.com/")
        visitorData?.takeIf { it.isNotBlank() }?.let { put("X-Goog-Visitor-Id", it) }
    }

private val cpnAlphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray()

internal fun generateClientPlaybackNonce(random: SecureRandom = SecureRandom()): String =
    buildString(16) { repeat(16) { append(cpnAlphabet[random.nextInt(cpnAlphabet.size)]) } }

internal fun appendClientPlaybackNonce(url: String, cpn: String): String {
    if (cpn.isBlank() || !isAllowedMediaUrl(url)) return url
    val fragmentIndex = url.indexOf('#')
    val base = if (fragmentIndex >= 0) url.substring(0, fragmentIndex) else url
    val fragment = if (fragmentIndex >= 0) url.substring(fragmentIndex) else ""
    if (Regex("(?:^|[?&])cpn=").containsMatchIn(base)) return url
    val separator = if ('?' in base) '&' else '?'
    return base + separator + "cpn=" + URLEncoder.encode(cpn, "UTF-8") + fragment
}

internal fun nativeMediaHeaders(spec: YouTubeClient): Map<String, String> =
    mapOf("User-Agent" to spec.userAgent)

internal fun parseAudioFormats(array: org.json.JSONArray?): List<Format> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        val json = array.optJSONObject(i) ?: return@mapNotNull null
        if (json.has("drmFamilies") || json.has("drmTrackType")) return@mapNotNull null
        Format(
            itag = json.optInt("itag", -1),
            url = json.optString("url").ifBlank { null },
            mimeType = json.optString("mimeType"),
            bitrate = json.optInt("bitrate", 0),
            averageBitrate = json.optString("averageBitrate").toIntOrNull(),
            width = if (json.has("width")) json.optInt("width") else null,
            height = if (json.has("height")) json.optInt("height") else null,
            contentLength = json.optString("contentLength").toLongOrNull()?.takeIf { it > 0L },
            audioQuality = json.optString("audioQuality").ifBlank { null },
            approxDurationMs = json.optString("approxDurationMs").ifBlank { null },
            audioSampleRate = json.optString("audioSampleRate").toIntOrNull(),
            audioChannels = if (json.has("audioChannels")) json.optInt("audioChannels") else null,
            loudnessDb = if (json.has("loudnessDb")) json.optDouble("loudnessDb") else null,
            xtags = json.optString("xtags").ifBlank { null },
            audioTrack = json.optJSONObject("audioTrack")?.let { track ->
                Format.AudioTrack(
                    id = track.optString("id").ifBlank { null },
                    displayName = track.optString("displayName").ifBlank { null },
                    audioIsDefault = if (track.has("audioIsDefault")) track.optBoolean("audioIsDefault") else null
                )
            },
            isDrc = json.optBoolean("isDrc", false),
            signatureCipher = json.optString("signatureCipher").ifBlank { null },
            cipher = json.optString("cipher").ifBlank { null }
        )
    }
}

/** Metrolist policy: original audio track first, non-DRC preferred, then quality/bitrate. */
internal fun selectPreferredAudioFormat(formats: List<Format>,quality:AudioQuality=AudioQuality.HIGH): Format? {
    val clear = formats.filter { !it.url.isNullOrBlank() && isAllowedMediaUrl(it.url.orEmpty()) }
    val nonDrc = clear.filter { !it.isDrc }.ifEmpty { clear }
    return selectBestAudioFormat(nonDrc, quality, requireUrl = true)
}

/** iOS Producer only exposes muxed itag 18 (video/mp4 containing AAC); never accept video otherwise. */
internal fun selectMuxedAudioFormat(formats: List<Format>): Format? =
    formats.filter {
        it.itag == 18 && it.mimeType.startsWith("video/mp4", ignoreCase = true) &&
            !it.url.isNullOrBlank() && isAllowedMediaUrl(it.url.orEmpty())
    }.maxByOrNull { it.bitrate }

internal fun nativeAudioStreamFromPlayer(
    player: JSONObject,
    spec: YouTubeClient,
    allowMuxed: Boolean = false,
    cpn: String = generateClientPlaybackNonce(),
    quality:AudioQuality=AudioQuality.HIGH,
    downloadQuality:`in`.nishantapps.vesper.data.downloads.DownloadQuality?=null
): RemoteAudioStream? {
    if (playbackAccessFailure(player) != null) return null
    val data = player.optJSONObject("streamingData") ?: return null
    val ttl = data.optString("expiresInSeconds").toLongOrNull()?.coerceIn(0L, 1800L) ?: 120L
    val formats=parseAudioFormats(data.optJSONArray("adaptiveFormats"))
    val selected=if(downloadQuality==null)selectPreferredAudioFormat(formats,quality) else {
        val clear=formats.filter{it.mimeType.startsWith("audio/") && isAllowedMediaUrl(it.url.orEmpty())}
        val ordered=clear.filter{!it.isDrc}.ifEmpty{clear}.sortedBy{it.bitrate}
        ordered.getOrNull(when(downloadQuality.name){"LOW"->0;"MEDIUM"->(ordered.size-1).coerceAtLeast(0)/2;else->ordered.lastIndex})
    }
    val chosen = (selected
        ?: if (allowMuxed) selectMuxedAudioFormat(parseAudioFormats(data.optJSONArray("formats"))) else null)
        ?: return null
    val chosenMimeType = chosen.mimeType
    val isMuxed = chosenMimeType.startsWith("video/", ignoreCase = true)
    return RemoteAudioStream(
        url = appendClientPlaybackNonce(requireNotNull(chosen.url), cpn),
        ttlSeconds = ttl,
        headers = nativeMediaHeaders(spec),
        transport = AudioTransport.DIRECT,
        contentLength = chosen.contentLength,
        itag = chosen.itag.takeIf { it > 0 },
        mimeType = if (isMuxed) chosenMimeType else null,
        bitrateKbps = (chosen.bitrate / 1000L).toInt()
    ).takeIf(::isSupportedStream)
}

/** Enables tokenless IOS_PRODUCER (itag 18) alongside WEB_REMIX_SABR in InnerTubeExtractor. */
internal fun playbackContentHints(): ContentHints =
    ContentHints(wantVideo = false).withStreamCapabilities(
        allowHls = true, allowSabr = true, allowBoundedRange = true, allowProgressive = true
    )

internal fun hasMediaPoToken(url: String): Boolean =
    url.substringBefore('#').substringAfter('?', "").split('&').any { part ->
        part.substringBefore('=') == "pot" && part.substringAfter('=', "").isNotBlank()
    }

private val webGvsPoTokenClients = setOf(
    "WEB_REMIX", "WEB", "WEB_CREATOR", "MWEB", "WEB_EMBEDDED_PLAYER", "WEB_SAFARI"
)

/** Web direct/ranged GVS requires a video-bound BotGuard PO token (pot=) unless Premium bypasses it.
 * Without a TokenProvider we never return unattested web GVS URLs: googlevideo 403s them at byte 0. */
internal fun isUnattestedWebDirectStream(clientName: String, transport: AudioTransport, url: String): Boolean =
    clientName in webGvsPoTokenClients &&
        (transport == AudioTransport.DIRECT || transport == AudioTransport.RANGED) &&
        !hasMediaPoToken(url)

internal fun extractedToRemoteAudioStream(stream: ExtractedStream): RemoteAudioStream? {
    val mime = stream.mimeType.orEmpty()
    val isMuxedProgressive = stream.itag == 18 && mime.startsWith("video/mp4", ignoreCase = true)
    val transport = when {
        stream.sabrBootstrap != null -> AudioTransport.SABR
        mime.contains("mpegurl", ignoreCase = true) -> AudioTransport.HLS
        isMuxedProgressive -> AudioTransport.DIRECT
        !mime.startsWith("audio/", ignoreCase = true) -> return null
        stream.requireBoundedRange || stream.useRangeChunks -> AudioTransport.RANGED
        else -> AudioTransport.DIRECT
    }
    if (isUnattestedWebDirectStream(stream.clientName, transport, stream.audioUrl)) {
        debugPlayback("rejected_unattested_web_direct")
        return null
    }
    val ttl = stream.expiresAt?.let { (it.toEpochMilliseconds() - System.currentTimeMillis()) / 1000L } ?: 120L
    return RemoteAudioStream(
        url = stream.audioUrl,
        ttlSeconds = ttl,
        headers = stream.headers,
        transport = transport,
        contentLength = stream.contentLengthBytes,
        rangeChunkSize = stream.rangeChunkSizeBytes,
        sabr = stream.sabrBootstrap,
        itag = stream.itag.takeIf { it > 0 },
        mimeType = if (isMuxedProgressive) mime else null
    ).takeIf(::isSupportedStream)
}

private val accountCredentialHeaders = listOf(
    "Cookie", "Authorization", "Proxy-Authorization", "X-Goog-AuthUser", "X-Goog-PageId"
)

/** Network-level credential firewall for account-bound InnerTubeExtractor:
 * - YouTube Music's HTTPS InnerTube API endpoints: account credentials allowed.
 * - www.youtube.com / *.googlevideo.com (HTTPS 443): credentials ALWAYS stripped.
 * - Everything else (other hosts, http, non-443, user-info, non-API Music paths): blocked.
 * Engine redirects are disabled, and innertubex's no-redirect clients share this same engine. */
internal fun sanitizeExtractionRequest(request: Request): Request {
    val url = request.url
    if (!url.isHttps || url.port != 443 || url.encodedUsername.isNotEmpty()) {
        throw IOException("Blocked non-HTTPS playback endpoint")
    }
    val host = url.host.lowercase(Locale.ROOT)
    if (host == "music.youtube.com") {
        if (!url.encodedPath.startsWith("/youtubei/v1/")) throw IOException("Blocked non-API Music endpoint")
        return request
    }
    val publicHost = host == "www.youtube.com" || host == "youtube.com" ||
        host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    if (!publicHost) throw IOException("Blocked unexpected playback host")
    return request.newBuilder().apply {
        for (name in accountCredentialHeaders) removeHeader(name)
    }.build()
}

/** Native iOS direct audio first, then InnerTubeX, then iOS Producer within one anonymous session. */
@OptIn(ExperimentalSabrApi::class)
internal class InnerTubeXAudioProvider(private val catalog: InnerTubeClient) : DirectAudioProvider {
    private val http = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false })
        }
    }
    private val innerTube = InnerTube(httpClient = http).apply {
        locale = YouTubeLocale(
            Locale.getDefault().country.ifBlank { "IN" },
            Locale.getDefault().language.ifBlank { "en" }
        )
    }
    private val config = RemotePlayerConfigStore(http, PlayerConfigRepository.disabled())
    private val cipher = YouTubeCipherService(http, config)
    private val configParser = YtConfigParserImpl(http, innerTube, config, cipherService = cipher)
    private val extractor = InnerTubeExtractor(
        configParser = configParser,
        cipherService = cipher,
        innerTube = innerTube
    )
    private val playerConfigLock = Any()
    private val playerConfigs = LinkedHashMap<String, PlayerConfig>(16, 0.75f, true)

    override val sessionRevision: Long get() = catalog.sessionRevision

    private fun ensureAccountCurrent(revision: Long) {
        if (!catalog.hasConnectedAccount || catalog.sessionRevision != revision) {
            throw RemoteAudioUnavailable("Account changed. Retry playback.")
        }
    }

    private suspend fun publicPlayerConfig(videoId: String): PlayerConfig? {
        synchronized(playerConfigLock) { playerConfigs[videoId] }?.let { return it }
        val fetched = try {
            configParser.fetchConfig(videoId, useLoginCookies = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugPlayback("player_config_unavailable " + playbackExceptionTypes(e))
            null
        }
        return fetched?.also { cfg ->
            synchronized(playerConfigLock) {
                playerConfigs[videoId] = cfg
                while (playerConfigs.size > 32) playerConfigs.remove(playerConfigs.keys.first())
            }
        }
    }

    override fun resolveAudio(videoId:String)=resolveAudio(videoId,AudioQuality.HIGH)

    override fun resolveAudio(videoId: String,quality:AudioQuality): RemoteAudioStream = runBlocking(Dispatchers.IO) {
        debugPlayback("resolve_start")
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw RemoteAudioUnavailable("Invalid track ID.")
        if (catalog.hasConnectedAccount) {
            debugPlayback("access_check_connected_account")
            return@runBlocking resolveConnectedAudio(videoId, catalog.sessionRevision,quality)
        }
        val cpn = generateClientPlaybackNonce()
        var lastFailure: RemoteAudioUnavailable? = null

        // 1. Native iOS 21.26.4 + params=2AMB: direct unciphered adaptive audio without a PO token.
        val ios = try {
            catalog.nativePlayerDocument(NativePlayerSpecs.IOS, videoId, NativePlayerSpecs.IOS_DIRECT_PARAMS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugPlayback("ios_2amb_request_failed " + playbackExceptionTypes(e))
            ErrorReporter.report("playback", "native_ios_player", e)
            lastFailure = RemoteAudioUnavailable("YouTube player request failed. Check your connection and retry.")
            null
        }
        if (ios != null) {
            if (catalog.hasConnectedAccount) throw RemoteAudioUnavailable("Account changed. Retry playback.")
            val denial = playbackAccessFailure(ios)
            if (denial == null) {
                nativeAudioStreamFromPlayer(ios, NativePlayerSpecs.IOS, cpn = cpn,quality=quality)?.let { stream ->
                    debugPlayback("resolved_direct itag=" + stream.itag)
                    debugPlayback("stream_url=" + redactedStreamUrl(stream.url))
                    return@runBlocking stream
                }
                lastFailure = RemoteAudioUnavailable(AudioFailure.MISSING_URL.explanation)
            } else {
                debugPlayback("ios_2amb_" + denial.first)
                if (denial.first in hardPlaybackDenials) {
                    ErrorReporter.report("playback", "innertubex_" + denial.first)
                    throw RemoteAudioUnavailable(denial.second)
                }
                lastFailure = RemoteAudioUnavailable(denial.second)
            }
        }

        // 2. InnerTubeX multi-client extraction (WEB_REMIX_SABR, native probes, HLS, IOS_PRODUCER).
        val extracted = try {
            extractor.extract(
                videoId = videoId,
                hints = playbackContentHints(),
                audioQuality = quality
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: StreamResolveException) {
            debugPlayback("extract_" + e.reason.name.lowercase(Locale.ROOT))
            ErrorReporter.report("playback", "innertubex_" + e.reason.name.lowercase(Locale.ROOT), e)
            if (e.reason == StreamResolveException.Reason.AGE_RESTRICTED) {
                throw RemoteAudioUnavailable("This track is age-restricted.")
            }
            null
        } catch (e: Exception) {
            debugPlayback("extract_failed " + playbackExceptionTypes(e))
            null
        }
        if (extracted != null) {
            extractedToRemoteAudioStream(extracted)?.let { result ->
                debugPlayback("resolved_" + result.transport.name.lowercase(Locale.ROOT) +
                    " profile=" + safeProfileLabel(extracted.profileId) + " itag=" + result.itag)
                debugPlayback("stream_url=" + redactedStreamUrl(result.sabr?.serverAbrStreamingUrl ?: result.url))
                return@runBlocking result
            }
        }

        // 3. Tokenless iOS Producer progressive AAC (itag 18) last resort, same anonymous identity.
        val producer = try {
            catalog.nativePlayerDocument(NativePlayerSpecs.IOS_PRODUCER, videoId)
        } catch (e: Exception) {
            debugPlayback("ios_producer_failed " + playbackExceptionTypes(e))
            null
        }
        if (producer != null) {
            if (catalog.hasConnectedAccount) throw RemoteAudioUnavailable("Account changed. Retry playback.")
            val denial = playbackAccessFailure(producer)
            if (denial != null && denial.first in hardPlaybackDenials) throw RemoteAudioUnavailable(denial.second)
            if (denial == null) {
                nativeAudioStreamFromPlayer(producer, NativePlayerSpecs.IOS_PRODUCER, allowMuxed = true, cpn = cpn,quality=quality)?.let { stream ->
                    debugPlayback("resolved_muxed itag=" + stream.itag)
                    return@runBlocking stream
                }
            }
        }
        throw lastFailure ?: RemoteAudioUnavailable("InnerTubeX could not resolve a playable audio stream.")
    }

    private suspend fun resolveConnectedAudio(videoId: String, revision: Long,quality:AudioQuality): RemoteAudioStream {
        val pageSession = catalog.playbackPageSession(revision)
        val accountCookie = catalog.playbackAccountCookie(revision)
        val dataSyncId = normalizedDataSyncId(pageSession.dataSyncId)
        // Player JS URL + signatureTimestamp come from the public watch page (no account cookies).
        val playerConfig = publicPlayerConfig(videoId)

        // Phase 1: Account authorization gate. Strictly music.youtube.com/youtubei/v1/player.
        val accountHttp = HttpClient(OkHttp) {
            followRedirects = false
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    addInterceptor { chain ->
                        val request = chain.request()
                        val url = request.url
                        if (!url.isHttps || url.host != "music.youtube.com" ||
                            url.port != 443 || url.encodedPath != "/youtubei/v1/player") {
                            debugPlayback("account_http_blocked_endpoint")
                            throw IOException("Unexpected authenticated playback endpoint")
                        }
                        if (request.header("Authorization").isNullOrBlank() ||
                            request.header("Cookie").isNullOrBlank()) {
                            debugPlayback("account_http_missing_auth")
                            throw IOException("Authenticated playback headers missing")
                        }
                        debugPlayback("account_http_request")
                        chain.proceed(request).also {
                            debugPlayback("account_http_status=" + it.code)
                        }
                    }
                }
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false })
            }
        }
        val gateClient = InnerTube(httpClient = accountHttp)
        try {
            gateClient.locale = innerTube.locale
            gateClient.replaceSession(
                cookie = accountCookie,
                visitorData = pageSession.visitorData,
                dataSyncId = dataSyncId,
                authUser = pageSession.authUser,
                useLoginForBrowse = false
            )
            if (!gateClient.hasSapCookieAuth()) throw RemoteAudioUnavailable("Reconnect your YouTube Music account.")
            val httpResponse = gateClient.player(
                YouTubeClient.WEB_REMIX, videoId,
                signatureTimestamp = playerConfig?.signatureTimestamp
            )
            debugPlayback("account_player_http_status=" + httpResponse.status.value)
            if (httpResponse.status.value !in 200..299)
                throw RemoteAudioUnavailable("YouTube Music player returned HTTP " + httpResponse.status.value + ".")
            val response = JSONObject(httpResponse.bodyAsText())
            ensureAccountCurrent(revision)
            // Any account denial stops here; never resolve under another client/identity on a denial.
            checkPlaybackAccess(response, "account_innertubex")
            debugPlayback(streamFieldSummary(response))
            if (response.optJSONObject("streamingData") == null) {
                throw RemoteAudioUnavailable("No authorized media formats were returned.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RemoteAudioUnavailable) {
            throw e
        } catch (e: Exception) {
            debugPlayback("account_player_exception " + playbackExceptionTypes(e))
            throw RemoteAudioUnavailable("Account playback request failed (" + playbackExceptionTypes(e) + ").")
        } finally {
            gateClient.close()
            accountHttp.close()
        }

        // Phase 2: The account explicitly ALLOWED playback (status=OK). Resolve a tokenless
        // transport (WEB_REMIX_SABR or IOS_PRODUCER itag 18) via InnerTubeExtractor.
        // Unattested WEB_REMIX direct GVS requires a BotGuard pot= token and 403s at byte 0.
        val extractorHttp = HttpClient(OkHttp) {
            followRedirects = false
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    addInterceptor { chain ->
                        val original = chain.request()
                        val sanitized = try {
                            sanitizeExtractionRequest(original)
                        } catch (e: IOException) {
                            debugPlayback("account_extractor_blocked_endpoint")
                            throw e
                        }
                        if (sanitized !== original) debugPlayback("account_extractor_stripped_off_music_credentials")
                        chain.proceed(sanitized).also {
                            if (original.url.host == "music.youtube.com") {
                                debugPlayback("account_extractor_http_status=" + it.code)
                            }
                        }
                    }
                }
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false })
            }
        }
        val extractorClient = InnerTube(httpClient = extractorHttp)
        try {
            ensureAccountCurrent(revision)
            extractorClient.locale = innerTube.locale
            extractorClient.replaceSession(
                cookie = accountCookie,
                visitorData = pageSession.visitorData,
                dataSyncId = dataSyncId,
                authUser = pageSession.authUser,
                useLoginForBrowse = false
            )
            // Shared `cipher` only fetches public base.js via cookie-less `http` and caches compiled programs.
            val accountExtractor = InnerTubeExtractor(
                configParser = YtConfigParserImpl(extractorHttp, extractorClient, config, cipherService = cipher),
                cipherService = cipher,
                innerTube = extractorClient
            )
            val extracted = try {
                accountExtractor.extract(
                    videoId = videoId,
                    hints = playbackContentHints(),
                    audioQuality = quality
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: StreamResolveException) {
                debugPlayback("account_extract_" + e.reason.name.lowercase(Locale.ROOT))
                ErrorReporter.report("playback", "account_extract_" + e.reason.name.lowercase(Locale.ROOT), e)
                throw RemoteAudioUnavailable(
                    if (e.reason == StreamResolveException.Reason.AGE_RESTRICTED) "This track is age-restricted."
                    else "No supported tokenless stream is available for this track right now. Retry or open in YouTube Music."
                )
            }
            ensureAccountCurrent(revision)
            val resolved = extracted
                ?: throw RemoteAudioUnavailable("YouTube Music did not return a supported tokenless audio stream.")
            val result = extractedToRemoteAudioStream(resolved)
                ?: throw RemoteAudioUnavailable("YouTube Music did not return a supported tokenless audio stream.")
            debugPlayback("resolved_" + result.transport.name.lowercase(Locale.ROOT) +
                " profile=" + safeProfileLabel(resolved.profileId) + " itag=" + result.itag)
            debugPlayback("stream_url=" + redactedStreamUrl(result.sabr?.serverAbrStreamingUrl ?: result.url))
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: RemoteAudioUnavailable) {
            throw e
        } catch (e: Exception) {
            debugPlayback("account_extract_exception " + playbackExceptionTypes(e))
            throw RemoteAudioUnavailable("Account stream resolution failed (" + playbackExceptionTypes(e) + ").")
        } finally {
            extractorClient.close()
            extractorHttp.close()
        }
    }

    fun sabrChunks(stream: RemoteAudioStream): Flow<SabrChunk> =
        SabrAudioStream(http, requireNotNull(stream.sabr)).chunks()

    override fun close() {
        innerTube.close()
        http.close()
    }
}

private fun safeProfileLabel(profileId: String): String =
    profileId.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,40}")) } ?: "unknown"

/** Debug-only local logging: fixed categories, redacted media endpoints and numeric metadata. */
internal fun debugPlayback(event: String) {
    if (BuildConfig.DEBUG) Log.d("VesperPlayback", event)
}

internal fun playbackAccessFailure(player: JSONObject): Pair<String, String>? {
    val status = player.optJSONObject("playabilityStatus")
    val code = status?.optString("status").orEmpty()
    if (status?.optBoolean("ageGated", false) == true) return "age_restricted" to "This track is age-restricted."
    if (code != "OK") {
        val reason = playbackReasonText(status).lowercase(Locale.ROOT)
        // Only classify the provider's explanation; never log raw response text.
        when {
            "age-restricted" in reason || "age restricted" in reason || "verify your age" in reason ->
                return "age_restricted" to "YouTube Music requires age verification."
            "restricted mode" in reason || "supervised" in reason || "parental" in reason ->
                return "account_restricted" to "This track is restricted for the connected account."
            "country" in reason || "region" in reason ->
                return "region_unavailable" to "This track is unavailable in your region."
            "premium" in reason || "membership" in reason || "purchase" in reason ->
                return "entitlement_required" to "This track requires a subscription or purchase."
            "sign in" in reason || "log in" in reason ->
                return "login_required" to "YouTube Music requires sign-in or verification."
            "private" in reason || "removed" in reason || "deleted" in reason ->
                return "content_unavailable" to "This track is private or no longer available."
            code in setOf("UNPLAYABLE", "ERROR") && "the page needs to be reloaded" in reason ->
                return "reload_required" to "YouTube Music requires a page reload. Reopen its sign-in page and retry."
            "app" in reason || "browser" in reason || "client" in reason ->
                return "client_unsupported" to "YouTube Music does not support playback through this client."
        }
        return when (code) {
            "LOGIN_REQUIRED" -> "login_required" to "YouTube Music requires sign-in or verification."
            "AGE_CHECK_REQUIRED", "AGE_VERIFICATION_REQUIRED" -> "age_restricted" to "This track is age-restricted."
            "UNPLAYABLE" -> "unplayable" to "YouTube Music marked this track unavailable."
            "ERROR" -> "provider_error" to "YouTube Music could not open this track."
            else -> "unknown_status" to "YouTube Music did not confirm playback access."
        }
    }
    val data = player.optJSONObject("streamingData")
    for (key in listOf("adaptiveFormats", "formats")) {
        val formats = data?.optJSONArray(key) ?: continue
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            if (f.has("drmFamilies") || f.has("drmTrackType")) {
                return "protected" to "This track requires protected playback."
            }
        }
    }
    return null
}

internal fun playbackReasonText(status: JSONObject?): String {
    if (status == null) return ""
    val parts = mutableListOf<String>()
    fun collect(value: Any?, depth: Int) {
        if (depth > 8 || parts.size >= 32) return
        when (value) {
            is String -> parts.add(value.take(256))
            is JSONObject -> {
                for (key in listOf("reason", "subreason", "messages", "message", "errorScreen",
                    "playerErrorMessageRenderer", "playerLegacyDesktopYpcOfferRenderer",
                    "simpleText", "runs", "text")) {
                    collect(value.opt(key), depth + 1)
                }
            }
            is org.json.JSONArray -> {
                for (i in 0 until minOf(value.length(), 16)) collect(value.opt(i), depth + 1)
            }
        }
    }
    collect(status, 0)
    return parts.distinct().joinToString(" ")
}

/** Human-readable server explanation, not a raw player response. Local debug only. */
internal fun sanitizedPlaybackReason(status: JSONObject?): String =
    playbackReasonText(status)
        .replace(Regex("""(?i)https?://\S+"""), "[link]")
        .replace(Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""), "[email]")
        .replace(Regex("""(?i)\b(?:cookie|authorization|sapisid|token|signature|credential|password|bearer)\b[^\n]*"""), "[sensitive detail]")
        .replace(Regex("""\b(?:[0-9]{1,3}\.){3}[0-9]{1,3}\b"""), "[address]")
        .replace(Regex("""[A-Za-z0-9_+/=%-]{24,}"""), "[redacted]")
        .replace(Regex("""[\p{Cc}\p{Cf}]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(300)

private fun checkPlaybackAccess(player: JSONObject, stage: String) {
    val status = player.optJSONObject("playabilityStatus")
    val rawCode = status?.optString("status").orEmpty()
    val knownCode = rawCode.takeIf { it in setOf("OK", "UNPLAYABLE", "ERROR", "LOGIN_REQUIRED",
        "AGE_CHECK_REQUIRED", "AGE_VERIFICATION_REQUIRED", "LIVE_STREAM_OFFLINE") } ?: "UNKNOWN"
    val data = player.optJSONObject("streamingData")
    debugPlayback("player_response stage=" + stage + " status=" + knownCode +
        " reason_present=" + playbackReasonText(status).isNotBlank() +
        " formats=" + (data?.optJSONArray("formats")?.length() ?: 0) +
        " adaptive_formats=" + (data?.optJSONArray("adaptiveFormats")?.length() ?: 0))
    playbackAccessFailure(player)?.let { (code, message) ->
        debugPlayback("player_status_" + stage + "_" + code)
        debugPlayback("player_reason stage=" + stage + " text=" +
            sanitizedPlaybackReason(status).ifBlank { "[not provided]" })
        debugPlayback("stream_url=unavailable (playability check rejected)")
        ErrorReporter.report("playback", "innertubex_" + code)
        throw RemoteAudioUnavailable(message)
    }
}

/** Choose only clear streams present in the same explicitly authorized account response. */
/**
 * Every clear audio-only format in one authorized response, as the quality catalog and the
 * download picker both see it. Protected or unsafe URLs are never included.
 */
internal fun availableAudioFormats(response: JSONObject): List<AudioFormatInfo> {
    val formats = response.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
        ?: return emptyList()
    return (0 until minOf(formats.length(), 64)).mapNotNull { i ->
        val format = formats.optJSONObject(i) ?: return@mapNotNull null
        val url = format.optString("url")
        val mimeType = format.optString("mimeType")
        val bitrate = format.optLong("bitrate")
        if (bitrate <= 0L) return@mapNotNull null
        val value = DirectAudioFormat(url, mimeType, bitrate, format.optBoolean("isDrc"))
        if (selectDirectAudio(listOf(value)) == null) return@mapNotNull null
        AudioFormatInfo(format.optInt("itag"), (bitrate / 1000L).toInt(), mimeType, url,
            format.optLong("contentLength").takeIf { it > 0 }, format.optBoolean("isDrc"))
    }
}

internal fun authorizedAccountStream(response: JSONObject, quality:DownloadQuality = DownloadQuality.HIGH): RemoteAudioStream {
    playbackAccessFailure(response)?.let { throw RemoteAudioUnavailable(it.second) }
    val data = response.optJSONObject("streamingData")
        ?: throw RemoteAudioUnavailable("No authorized media formats were returned.")
    val ttl = data.optLong("expiresInSeconds", 120).coerceIn(0L, 1800L)
    val formats = availableAudioFormats(response)
    val ordered = formats.filter{!it.isDrc}.ifEmpty{formats}.sortedBy{it.bitrateKbps}
    val selected = selectFormatForQuality(ordered, quality)
    if (selected != null) {
        return RemoteAudioStream(selected.url, ttl,
            contentLength = selected.contentLength,
            itag = selected.itag.takeIf { it > 0 },
            mimeType = selected.mimeType.takeIf { it.isNotBlank() },
            bitrateKbps = selected.bitrateKbps)
    }
    val hls = data.optString("hlsManifestUrl")
    if (isAllowedHlsUrl(hls)) return RemoteAudioStream(hls, ttl, transport = AudioTransport.HLS)
    if (data.optString("serverAbrStreamingUrl").isNotBlank()) {
        throw RemoteAudioUnavailable("This account response requires a supported SABR authorization flow. Open in YouTube Music.")
    }
    throw RemoteAudioUnavailable("No authorized clear audio was returned. Open this track in YouTube Music.")
}

/** Fixed diagnostic metadata only: exception names and HTTP status, no request URLs or messages. */
internal fun playbackExceptionTypes(error: Throwable): String =
    generateSequence(error) { it.cause }.take(5).joinToString(" > ") {
        val type = it.javaClass.simpleName.takeIf { name ->
            name.matches(Regex("[A-Za-z0-9_]{1,100}"))
        } ?: "UnknownError"
        when (it) {
            is com.metrolist.innertubex.InnerTubeHttpException -> type + "(HTTP " + it.status.value + ")"
            is io.ktor.client.plugins.ResponseException -> type + "(HTTP " + it.response.status.value + ")"
            else -> type
        }
    }

/** Presence and counts only: never emits opaque signed URLs or cipher values. */
internal fun streamFieldSummary(doc: JSONObject): String {
    val data = doc.optJSONObject("streamingData")
    val adaptive = data?.optJSONArray("adaptiveFormats")
    val formats = data?.optJSONArray("formats")
    fun has(key: String): Boolean = listOfNotNull(adaptive, formats).any { list ->
        (0 until list.length()).any { i -> list.optJSONObject(i)?.optString(key)?.isNotBlank() == true }
    }
    return "stream_fields streaming_data_present=" + (data != null) +
        " adaptive_formats_count=" + (adaptive?.length() ?: 0) +
        " direct_url_present=" + has("url") +
        " signature_cipher_present=" + (has("signatureCipher") || has("cipher")) +
        " sabr_url_present=" + (data?.optString("serverAbrStreamingUrl")?.isNotBlank() == true) +
        " hls_manifest_present=" + (data?.optString("hlsManifestUrl")?.isNotBlank() == true)
}