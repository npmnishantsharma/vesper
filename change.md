Let me check if a fresh workspace is attached so I can write the actual files for you directly:

The sandbox in this chat is dead on Arena's side (`Failed to reconnect E2B workspace`), so I can't attach files here — below are the **exact files and changes**, ready to copy-paste into Android Studio.

**What to touch:**
- **Replace completely (1 file):** `InnerTubeXAudioProvider.kt`
- **Add new test file (1 file):** `AfterglowPlaybackFixTest.kt`
- **Small find → replace edits (8 files):** `RemoteAudio.kt`, `RemoteMediaSources.kt`, `InnerTubeClient.kt`, `RoomModel.kt`, `HomeShowcase.kt`, `YouTubeLoginScreen.kt`, plus two 1-line test updates.

---

## 1. Replace `app/src/main/java/com/afterglow/recordroom/InnerTubeXAudioProvider.kt` completely

```kotlin
package com.afterglow.recordroom

import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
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
import org.json.JSONObject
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

internal fun webRemixMediaHeaders(userAgent: String = YouTubeClient.WEB_REMIX.userAgent): Map<String, String> =
    mapOf(
        "User-Agent" to userAgent,
        "Origin" to "https://music.youtube.com",
        "Referer" to "https://music.youtube.com/"
    )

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
internal fun selectPreferredAudioFormat(formats: List<Format>): Format? {
    val clear = formats.filter { !it.url.isNullOrBlank() && isAllowedMediaUrl(it.url.orEmpty()) }
    val nonDrc = clear.filter { !it.isDrc }.ifEmpty { clear }
    return selectBestAudioFormat(nonDrc, AudioQuality.HIGH, requireUrl = true)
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
    cpn: String = generateClientPlaybackNonce()
): RemoteAudioStream? {
    if (playbackAccessFailure(player) != null) return null
    val data = player.optJSONObject("streamingData") ?: return null
    val ttl = data.optString("expiresInSeconds").toLongOrNull()?.coerceIn(0L, 1800L) ?: 120L
    val chosen = selectPreferredAudioFormat(parseAudioFormats(data.optJSONArray("adaptiveFormats")))
        ?: if (allowMuxed) selectMuxedAudioFormat(parseAudioFormats(data.optJSONArray("formats"))) else null
        ?: return null
    val isMuxed = chosen.mimeType.startsWith("video/", ignoreCase = true)
    return RemoteAudioStream(
        url = appendClientPlaybackNonce(requireNotNull(chosen.url), cpn),
        ttlSeconds = ttl,
        headers = nativeMediaHeaders(spec),
        transport = AudioTransport.DIRECT,
        contentLength = chosen.contentLength,
        itag = chosen.itag.takeIf { it > 0 },
        mimeType = if (isMuxed) chosen.mimeType else null
    ).takeIf(::isSupportedStream)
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

    override fun resolveAudio(videoId: String): RemoteAudioStream = runBlocking(Dispatchers.IO) {
        debugPlayback("resolve_start")
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw RemoteAudioUnavailable("Invalid track ID.")
        if (catalog.hasConnectedAccount) {
            debugPlayback("access_check_connected_account")
            return@runBlocking resolveConnectedAudio(videoId, catalog.sessionRevision)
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
                nativeAudioStreamFromPlayer(ios, NativePlayerSpecs.IOS, cpn = cpn)?.let { stream ->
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

        // 2. InnerTubeX multi-client extraction (web cipher, native probes, HLS, SABR).
        val extracted = try {
            extractor.extract(
                videoId = videoId,
                hints = ContentHints(wantVideo = false).withStreamCapabilities(
                    allowHls = true, allowSabr = true, allowBoundedRange = true
                ),
                audioQuality = AudioQuality.HIGH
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
            val transport = when {
                extracted.sabrBootstrap != null -> AudioTransport.SABR
                extracted.mimeType.orEmpty().contains("mpegurl", ignoreCase = true) -> AudioTransport.HLS
                extracted.mimeType?.startsWith("audio/", ignoreCase = true) != true -> null
                extracted.requireBoundedRange || extracted.useRangeChunks -> AudioTransport.RANGED
                else -> AudioTransport.DIRECT
            }
            if (transport != null) {
                val ttl = extracted.expiresAt?.let { (it.toEpochMilliseconds() - System.currentTimeMillis()) / 1000L } ?: 120L
                val result = RemoteAudioStream(
                    extracted.audioUrl, ttl, extracted.headers, transport,
                    extracted.contentLengthBytes, extracted.rangeChunkSizeBytes, extracted.sabrBootstrap, extracted.itag
                )
                if (isSupportedStream(result)) {
                    debugPlayback("resolved_" + transport.name.lowercase(Locale.ROOT) + " itag=" + extracted.itag)
                    debugPlayback("stream_url=" + redactedStreamUrl(extracted.sabrBootstrap?.serverAbrStreamingUrl ?: extracted.audioUrl))
                    return@runBlocking result
                }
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
                nativeAudioStreamFromPlayer(producer, NativePlayerSpecs.IOS_PRODUCER, allowMuxed = true, cpn = cpn)?.let { stream ->
                    debugPlayback("resolved_muxed itag=" + stream.itag)
                    return@runBlocking stream
                }
            }
        }
        throw lastFailure ?: RemoteAudioUnavailable("InnerTubeX could not resolve a playable audio stream.")
    }

    private suspend fun resolveConnectedAudio(videoId: String, revision: Long): RemoteAudioStream {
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
                            throw java.io.IOException("Unexpected authenticated playback endpoint")
                        }
                        if (request.header("Authorization").isNullOrBlank() ||
                            request.header("Cookie").isNullOrBlank()) {
                            debugPlayback("account_http_missing_auth")
                            throw java.io.IOException("Authenticated playback headers missing")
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
        val client = InnerTube(httpClient = accountHttp)
        try {
            client.locale = innerTube.locale
            val pageSession = catalog.playbackPageSession(revision)
            client.replaceSession(
                cookie = catalog.playbackAccountCookie(revision),
                visitorData = pageSession.visitorData,
                dataSyncId = pageSession.dataSyncId,
                authUser = pageSession.authUser,
                useLoginForBrowse = false
            )
            if (!client.hasSapCookieAuth()) throw RemoteAudioUnavailable("Reconnect your YouTube Music account.")
            // Player JS URL + signatureTimestamp come from the public watch page (no account cookies).
            val playerConfig = publicPlayerConfig(videoId)
            val httpResponse = client.player(
                YouTubeClient.WEB_REMIX, videoId,
                signatureTimestamp = playerConfig?.signatureTimestamp
            )
            debugPlayback("account_player_http_status=" + httpResponse.status.value)
            if (httpResponse.status.value !in 200..299)
                throw RemoteAudioUnavailable("YouTube Music player returned HTTP " + httpResponse.status.value + ".")
            val response = JSONObject(httpResponse.bodyAsText())
            if (!catalog.hasConnectedAccount || catalog.sessionRevision != revision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            // Any account denial stops here; never fall back to anonymous playback.
            checkPlaybackAccess(response, "account_innertubex")
            debugPlayback(streamFieldSummary(response))
            val data = response.optJSONObject("streamingData")
                ?: throw RemoteAudioUnavailable("No authorized media formats were returned.")
            val cpn = generateClientPlaybackNonce()
            val ttl = data.optString("expiresInSeconds").toLongOrNull()?.coerceIn(0L, 1800L) ?: 120L
            val rawFormats = parseAudioFormats(data.optJSONArray("adaptiveFormats"))
            val processed = if (playerConfig != null) {
                try {
                    cipher.processFormats(playerConfig.playerUrl, rawFormats)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    debugPlayback("account_cipher_failed " + playbackExceptionTypes(e))
                    ErrorReporter.report("playback", "account_cipher", e)
                    rawFormats
                }
            } else rawFormats
            if (!catalog.hasConnectedAccount || catalog.sessionRevision != revision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            val chosen = selectPreferredAudioFormat(processed)
            val result = if (chosen != null) {
                RemoteAudioStream(
                    url = appendClientPlaybackNonce(requireNotNull(chosen.url), cpn),
                    ttlSeconds = ttl,
                    headers = webRemixMediaHeaders(YouTubeClient.WEB_REMIX.userAgent),
                    transport = AudioTransport.DIRECT,
                    contentLength = chosen.contentLength,
                    itag = chosen.itag.takeIf { it > 0 }
                )
            } else {
                // Plain-URL adaptive formats or HLS manifest in the same authorized response.
                authorizedAccountStream(response)
            }
            if (!isSupportedStream(result)) throw RemoteAudioUnavailable("The provider returned an invalid media transport.")
            debugPlayback("resolved_" + result.transport.name.lowercase(Locale.ROOT) + " itag=" + result.itag)
            debugPlayback("stream_url=" + redactedStreamUrl(result.url))
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: RemoteAudioUnavailable) {
            throw e
        } catch (e: Exception) {
            debugPlayback("account_player_exception " + playbackExceptionTypes(e))
            throw RemoteAudioUnavailable("Account playback request failed (" + playbackExceptionTypes(e) + ").")
        } finally {
            client.close()
            accountHttp.close()
        }
    }

    fun sabrChunks(stream: RemoteAudioStream): Flow<SabrChunk> =
        SabrAudioStream(http, requireNotNull(stream.sabr)).chunks()

    override fun close() {
        innerTube.close()
        http.close()
    }
}

/** Debug-only local logging: fixed categories, redacted media endpoints and numeric metadata. */
internal fun debugPlayback(event: String) {
    if (BuildConfig.DEBUG) Log.d("AfterglowPlayback", event)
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
internal fun authorizedAccountStream(response: JSONObject): RemoteAudioStream {
    playbackAccessFailure(response)?.let { throw RemoteAudioUnavailable(it.second) }
    val data = response.optJSONObject("streamingData")
        ?: throw RemoteAudioUnavailable("No authorized media formats were returned.")
    val ttl = data.optLong("expiresInSeconds", 120).coerceIn(0L, 1800L)
    val formats = data.optJSONArray("adaptiveFormats")
    val candidates = (0 until (formats?.length() ?: 0)).mapNotNull { i ->
        val format = formats?.optJSONObject(i) ?: return@mapNotNull null
        val value = DirectAudioFormat(format.optString("url"), format.optString("mimeType"),
            format.optLong("bitrate"), format.optBoolean("isDrc"))
        if (selectDirectAudio(listOf(value)) == null) null else value to format
    }
    val selected = candidates.maxWithOrNull(compareBy<Pair<DirectAudioFormat, JSONObject>> { !it.first.drc }
        .thenBy { it.first.bitrate })
    if (selected != null) {
        val (format, details) = selected
        return RemoteAudioStream(format.url, ttl,
            contentLength = details.optLong("contentLength").takeIf { it > 0 },
            itag = details.optInt("itag").takeIf { it > 0 })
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
```

---

## 2. Edit `RemoteAudio.kt` (6 small edits)

**a) Add import** after `import java.net.URI`:
```kotlin
import java.util.Locale
```

**b) In `RemoteAudioStream`, change:**
```kotlin
    val itag: Int? = null
)
```
**to:**
```kotlin
    val itag: Int? = null,
    val mimeType: String? = null
)
```

**c) Replace `shouldRefreshAudioStream`:**
```kotlin
internal fun shouldRefreshAudioStream(responseCode: Int, errorCount: Int): Boolean =
    errorCount == 1 && (responseCode == 403 || responseCode == 410)
```

**d) Inside `DirectAudioCache`, right after `fun invalidate() { ... }`, add:**
```kotlin
    @Synchronized
    fun invalidate(videoId: String) {
        cache.remove(videoId)
    }
```

**e) Replace the whole `safeMediaHeaders` function (and its comment) with:**
```kotlin
private val trustedMediaOrigins = Regex("^https://(?:music|www)\\.youtube\\.com/?$")

internal fun isTrustedMediaOrigin(value: String): Boolean = trustedMediaOrigins.matches(value.trim())

/** Credentials, visitor IDs and caller ranges never reach media hosts. Only exact first-party
 * YouTube Origin/Referer values are kept for deciphered WEB_REMIX streams. */
internal fun safeMediaHeaders(headers: Map<String, String>): Map<String, String> =
    headers.filter { (name, value) ->
        val clean = value.length <= 1024 && value.none { it.code < 32 || it.code == 127 }
        clean && when (name.lowercase(Locale.ROOT)) {
            "user-agent", "accept", "accept-language" -> true
            "origin", "referer" -> isTrustedMediaOrigin(value)
            else -> false
        }
    }
```

**f) Replace the whole `canReprepareMedia` function with:**
```kotlin
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun canReprepareMedia(error: Throwable): Boolean {
    val causes = generateSequence(error) { it.cause }.take(16).toList()
    if (causes.any { it is RemoteAudioUnavailable }) return false
    val status = causes.filterIsInstance<MediaHttpFailure>().firstOrNull()?.status
        ?: causes.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()?.responseCode
    if (status != null) return status == 403 || status == 410 || status in 500..599
    return causes.any { it is MediaTransientFailure }
}
```

---

## 3. Edit `RemoteMediaSources.kt` (5 small edits)

**a) In `buildChild`, replace the `AudioTransport.RANGED` branch:**
```kotlin
            AudioTransport.RANGED -> DataSource.Factory {
                val id = requireNotNull(item.localConfiguration?.uri?.lastPathSegment)
                RangeAudioSource(http, stream, { cache.resolve(id) }, { cache.invalidate(id) })
            }
```

**b) In the DIRECT `object : DataSource` right below it, replace `override fun open(spec: DataSpec): Long { ... }` with:**
```kotlin
                    private var refreshedOnReject = false
                    override fun open(spec: DataSpec): Long {
                        var current = cache.resolve(id)
                        if (!sameAudioFormat(stream, current)) throw RemoteAudioUnavailable("The audio transport changed. Retry playback.")
                        val source = ValidatedHttpSource(http.createDataSource(), current.headers, false)
                        delegate = source
                        listeners.forEach(source::addTransferListener)
                        return try {
                            source.open(spec.withUri(Uri.parse(current.url)))
                        } catch (e: MediaHttpFailure) {
                            if (refreshedOnReject || (e.status != 403 && e.status != 410)) throw e
                            refreshedOnReject = true
                            debugPlayback("media_inline_refresh_" + e.status)
                            source.close()
                            cache.invalidate(id)
                            current = cache.resolve(id)
                            if (!sameAudioFormat(stream, current)) throw RemoteAudioUnavailable("The audio transport changed. Retry playback.")
                            val retry = ValidatedHttpSource(http.createDataSource(), current.headers, false)
                            delegate = retry
                            listeners.forEach(retry::addTransferListener)
                            retry.open(spec.withUri(Uri.parse(current.url)))
                        }
                    }
```

**c) At the end of `buildChild`, replace:**
```kotlin
        drmProvider?.let { factory.setDrmSessionManagerProvider(it) }
        return factory.createMediaSource(item)
```
**with:**
```kotlin
        drmProvider?.let { factory.setDrmSessionManagerProvider(it) }
        val progressiveItem = stream.mimeType?.takeIf { it.isNotBlank() }?.let { mime ->
            item.buildUpon().setMimeType(mime.substringBefore(';').trim()).build()
        } ?: item
        return factory.createMediaSource(progressiveItem)
```

**d) Change `RangeAudioSource`'s header:**
```kotlin
private class RangeAudioSource(
    private val factory: DataSource.Factory,
    private val stream: RemoteAudioStream,
    private val refresh: () -> RemoteAudioStream,
    private val invalidate: () -> Unit = {}
) : BaseDataSource(true) {
    private var refreshedOnReject = false
```

**e) In `RangeAudioSource.read()`, replace the `if (chunkRemaining == 0L) { ... }` block with one line, and add `openChunk` before `override fun getUri()`:**
```kotlin
        if (chunkRemaining == 0L) openChunk(allowRefresh = true)
        val count = upstream!!.read(buffer, offset, min(length.toLong(), chunkRemaining).toInt())
        if (count == C.RESULT_END_OF_INPUT) throw IOException("Media range ended early.")
        position += count
        remaining -= count
        chunkRemaining -= count
        if (count > 0) bytesTransferred(count)
        return count
    }
    private fun openChunk(allowRefresh: Boolean) {
        upstream?.close()
        val current = refresh()
        if (!sameAudioFormat(stream, current)) throw RemoteAudioUnavailable("The audio transport changed. Retry playback.")
        val source = ValidatedHttpSource(factory.createDataSource(), current.headers, false)
        upstream = source
        val chunk = min(remaining, current.rangeChunkSize.coerceIn(1L, 1_048_576L))
        val range = requireNotNull(spec).buildUpon().setUri(current.url)
            .setPosition(position).setLength(chunk).build()
        try {
            source.open(range)
            chunkRemaining = chunk
        } catch (e: MediaHttpFailure) {
            if (!allowRefresh || refreshedOnReject || (e.status != 403 && e.status != 410)) throw e
            refreshedOnReject = true
            debugPlayback("range_inline_refresh_" + e.status)
            source.close()
            invalidate()
            openChunk(allowRefresh = false)
        }
    }
    override fun getUri(): Uri? = spec?.uri
```

---

## 4. Edit `InnerTubeClient.kt` (8 edits)

**a) In `postInternal`, replace the `val ctx = ...` block:**
```kotlin
        val ctx = JSONObject().put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", client.version)
            put("userAgent", agent)
            put("hl", language)
            put("gl", country)
            visitor?.let { put("visitorData", it) }
        })
        accountContext?.dataSyncId?.takeIf { it.isNotBlank() }?.let {
            ctx.put("user", JSONObject().put("onBehalfOfUser", it))
        }
```

**b) A few lines below in `postInternal`, replace `val headers = mutableMapOf(...)`:**
```kotlin
        val overrideClient = contextOverride?.optJSONObject("client")
        val requestVersion = overrideClient?.optString("clientVersion")?.takeIf { it.isNotBlank() } ?: client.version
        val requestClientId = if (overrideClient?.optString("clientName") == "WEB") "1" else "67"
        val headers = mutableMapOf(
            "X-YouTube-Client-Name" to requestClientId, "X-YouTube-Client-Version" to requestVersion,
            "X-Goog-Api-Format-Version" to "1", "Origin" to origin, "Referer" to "$origin/"
        )
```

**c) Replace `home()` and the `explore()` first line:**
```kotlin
    suspend fun home(): YouTubePage = withContext(Dispatchers.IO) {
        // Render page 0 immediately (~0.25s) instead of draining the infinite feed before first paint.
        val doc = browseDocument("FEmusic_home")
        YouTubePage(parseRecords(doc).distinctBy { it.id }, continuationOf(doc), parseSections(doc))
    }
    suspend fun homeContinuation(continuation: String): YouTubePage = withContext(Dispatchers.IO) {
        val doc = browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc).distinctBy { it.id }, continuationOf(doc), parseSections(doc))
    }
    suspend fun explore(kind: YouTubeKind?, continuation: String? = null): YouTubePage = withContext(Dispatchers.IO) {
        val doc = if (continuation == null) browseDocument(if (kind == YouTubeKind.ALBUM) "FEmusic_new_releases_albums" else "FEmusic_explore")
                  else browseDocument(continuation = continuation)
        YouTubePage(parseRecords(doc).filter { kind == null || it.remoteKind == kind }, continuationOf(doc))
    }
```

**d) In `transcript(videoId)`, change `clientVersion` under `"WEB"`:**
```kotlin
        val context = JSONObject().put("client", JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", com.metrolist.innertubex.models.YouTubeClient.WEB.clientVersion)
            put("hl", language)
            put("gl", country)
            client.visitor?.let { put("visitorData", it) }
        })
```

**e) Delete everything from `private data class PlayerClient(` down to just before `/** Verify the signed-in account before enabling it for playback. */`, and put this in its place:**
```kotlin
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
```

**f) Delete everything from `internal fun resolveAudio(videoId: String): RemoteAudioStream {` down to just before `suspend fun details(record: Record): Record`, and put this in its place:**
```kotlin
    internal fun resolveAudio(videoId: String): RemoteAudioStream {
        val cpn = generateClientPlaybackNonce()
        if (session.enabled) {
            val revision = session.revision
            val doc = playerDocument(videoId)
            if (!session.enabled || session.revision != revision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            return authorizedAccountStream(doc)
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
                doc, spec, allowMuxed = spec == NativePlayerSpecs.IOS_PRODUCER, cpn = cpn
            )
            if (stream != null) return stream
            lastFailure = RemoteAudioUnavailable(AudioFailure.MISSING_URL.explanation)
        }
        throw lastFailure ?: RemoteAudioUnavailable("Native playback is unavailable for this track.")
    }
```

**g) In `loadTrackPages`, replace the `while` loop + `return tracks`:**
```kotlin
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
```

**h) In `companion object`:**
1. **Delete** the three old `PlayerClient` vals: `androidMusicPlayer`, `iosPlayer`, `tvPlayer` (they reference the removed `PlayerClient` class and `IOS 19.29.1` returns HTTP 400).
2. In `record(node: JSONObject)`, change `nav`, `watch`, and the `PLAYLIST` line to:
```kotlin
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
```

---

## 5. Edit `RoomModel.kt` (Home "Load more")

**a) Next to `remoteHomeError`, add:**
```kotlin
    var remoteHomeError by mutableStateOf<String?>(null); private set
    var homeContinuation by mutableStateOf<String?>(null); private set
    var homeMoreLoading by mutableStateOf(false); private set
```

**b) In `invalidateRemoteCatalog()`, under `remoteHomeError = null`, add:**
```kotlin
        homeContinuation = null
        homeMoreLoading = false
```

**c) In `loadRemoteHome(force: Boolean = false)`, set `homeContinuation` in both places:**
```kotlin
        if (cached != null) {
            remoteHome = cached.value.records
            homeContinuation = cached.value.continuation
            rememberRemote(cached.value.records)
```
and:
```kotlin
            if (generation == homeGeneration) {
                remoteHome = result.records
                homeContinuation = result.continuation
                rememberRemote(result.records)
                prefetchHome(result.records)
            }
```

**d) Add `loadMoreHome()` right before `suspend fun loadRemoteExplore`:**
```kotlin
    fun loadMoreHome() {
        val token = homeContinuation ?: return
        if (homeMoreLoading || remoteHomeLoading || !includesYouTube) return
        val generation = homeGeneration
        val revision = youtubeAccountRevision
        homeMoreLoading = true
        remoteHomeError = null
        viewModelScope.launch {
            try {
                val page = youtube.homeContinuation(token)
                if (generation == homeGeneration && revision == youtubeAccountRevision) {
                    val merged = (remoteHome + page.records).distinctBy { it.id }
                    remoteHome = merged
                    homeContinuation = page.continuation?.takeUnless { it == token }
                    val cachedSections = homeCache.peek(Unit)?.value?.sections.orEmpty()
                    homeCache.put(Unit, YouTubePage(merged, homeContinuation, cachedSections + page.sections))
                    rememberRemote(page.records)
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                ErrorReporter.report("catalog", "home_pagination", error)
                if (generation == homeGeneration) remoteHomeError = error.message ?: "Could not load more from YouTube Music."
            } finally { if (generation == homeGeneration) homeMoreLoading = false }
        }
    }
```

---

## 6. Edit `HomeShowcase.kt` (1 edit)

Inside `HomeScreen`'s `LazyColumn`, right **above** `if(demos.isNotEmpty()) item { ArtworkRail("Record room previews",...`, insert:
```kotlin
        if(m.includesYouTube && m.homeContinuation != null) item {
            Box(Modifier.fillMaxWidth().padding(horizontal=gutter),contentAlignment=Alignment.Center) {
                TextButton(onClick=m::loadMoreHome, enabled=!m.homeMoreLoading, modifier=Modifier.fillMaxWidth().glass(18)) {
                    Text(if(m.homeMoreLoading) "Loading more…" else "Load more from YouTube Music", color=Ink, fontSize=13.sp)
                }
            }
        }
```

---

## 7. Edit `YouTubeLoginScreen.kt` (2 edits)

**a) Change:**
```kotlin
CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
```
**to:**
```kotlin
CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
```

**b) In `onPageFinished`, change:**
```kotlin
                                if (allowedLoginPage(address)) {
                                    host = uri.host.orEmpty()
                                    onMusicPage = host == "music.youtube.com"
                                } else {
```
**to:**
```kotlin
                                if (allowedLoginPage(address)) {
                                    host = uri.host.orEmpty()
                                    onMusicPage = host == "music.youtube.com"
                                    if (onMusicPage) CookieManager.getInstance().flush()
                                } else {
```

---

## 8. Tests

**`app/src/test/java/com/afterglow/recordroom/PlaybackTransportTest.kt`** — in `recoverOnlyTransientTransportFailures`, replace `assertFalse(canReprepareMedia(MediaHttpFailure(403)))` with:
```kotlin
        assertTrue(canReprepareMedia(MediaHttpFailure(403)))
        assertFalse(canReprepareMedia(MediaHttpFailure(401)))
        assertFalse(canReprepareMedia(MediaHttpFailure(404)))
```

**`app/src/test/java/com/afterglow/recordroom/RemoteAudioFormatTest.kt`** — in `refreshesRejectedStreamsOnlyOnce`, change:
```kotlin
        assertTrue(shouldRefreshAudioStream(403, 1))
```

**Create new file `app/src/test/java/com/afterglow/recordroom/AfterglowPlaybackFixTest.kt`:**
```kotlin
package com.afterglow.recordroom

import com.metrolist.innertubex.models.response.PlayerResponse.StreamingData.Format
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class AfterglowPlaybackFixTest {
    private val gvs = "https://rr1---sn-example.googlevideo.com/videoplayback"

    @Test fun iosDirectBodyAndHeadersMatchDecoderReference() {
        val body = buildNativePlayerBody(NativePlayerSpecs.IOS, "abcdefghijk", "en", "IN", params = "2AMB")
        val client = body.getJSONObject("context").getJSONObject("client")
        assertEquals("IOS", client.getString("clientName"))
        assertEquals("21.26.4", client.getString("clientVersion"))
        assertEquals("iPhone", client.getString("osName"))
        assertEquals("18.3.2.22D82", client.getString("osVersion"))
        assertEquals("2AMB", body.getString("params"))
        assertTrue(body.getBoolean("contentCheckOk"))
        assertTrue(body.getBoolean("racyCheckOk"))
        assertTrue(body.getBoolean("videoCheckOk"))
        assertEquals("HTML5_PREF_WANTS",
            body.getJSONObject("playbackContext").getJSONObject("contentPlaybackContext").getString("html5Preference"))

        val headers = nativePlayerHeaders(NativePlayerSpecs.IOS)
        assertEquals("5", headers["X-YouTube-Client-Name"])
        assertEquals("21.26.4", headers["X-YouTube-Client-Version"])
        assertTrue(headers.getValue("User-Agent").startsWith("com.google.ios.youtube/21.26.4"))
        assertFalse(headers.containsKey("Cookie"))
        assertFalse(headers.containsKey("Authorization"))
    }

    @Test fun cpnIsUrlSafeAndAppendedOnceBeforeFragment() {
        val cpn = generateClientPlaybackNonce()
        assertTrue(cpn.matches(Regex("[A-Za-z0-9_-]{16}")))
        val withFragment = appendClientPlaybackNonce("$gvs?itag=251&ratebypass=yes#frag", "abc_DEF-0123456789")
        assertEquals("$gvs?itag=251&ratebypass=yes&cpn=abc_DEF-0123456789#frag", withFragment)
        val existing = "$gvs?itag=251&cpn=already"
        assertEquals(existing, appendClientPlaybackNonce(existing, cpn))
        val unsafe = "https://evil.example.org/videoplayback?itag=251"
        assertEquals(unsafe, appendClientPlaybackNonce(unsafe, cpn))
    }

    private fun originalXtags(): String {
        val entry = byteArrayOf(0x0A, 0x05) + "acont".toByteArray(Charsets.UTF_8) +
            byteArrayOf(0x12, 0x08) + "original".toByteArray(Charsets.UTF_8)
        val proto = byteArrayOf(0x0A, entry.size.toByte()) + entry
        return Base64.getUrlEncoder().withoutPadding().encodeToString(proto)
    }

    @Test fun prefersOriginalNonDrcOpusAudio() {
        val original = originalXtags()
        val dubbed = Format(
            itag = 251, url = "$gvs?itag=251&dub=1", mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 500_000, audioChannels = 2,
            audioTrack = Format.AudioTrack(id = "fr", displayName = "French", audioIsDefault = false)
        )
        val drc = Format(
            itag = 250, url = "$gvs?itag=250", mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 200_000, audioChannels = 2, xtags = original, isDrc = true
        )
        val m4a = Format(
            itag = 140, url = "$gvs?itag=140", mimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
            bitrate = 128_000, audioChannels = 2, xtags = original
        )
        val opus = Format(
            itag = 251, url = "$gvs?itag=251", mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 160_000, audioChannels = 2, xtags = original
        )
        assertEquals(251, selectPreferredAudioFormat(listOf(dubbed, drc, m4a, opus))?.itag)
        assertEquals(140, selectPreferredAudioFormat(listOf(dubbed, drc, m4a, opus.copy(isDrc = true)))?.itag)
    }

    @Test fun muxedItag18IsAcceptedOnlyForExplicitMuxedFallback() {
        val player = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put("streamingData", JSONObject()
                .put("expiresInSeconds", "21600")
                .put("formats", JSONArray().put(JSONObject()
                    .put("itag", 18).put("url", "$gvs?itag=18")
                    .put("mimeType", "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"")
                    .put("width", 640).put("height", 360).put("bitrate", 256000)
                    .put("contentLength", "5000000"))))
        assertNull(nativeAudioStreamFromPlayer(player, NativePlayerSpecs.IOS, allowMuxed = false))
        val muxed = nativeAudioStreamFromPlayer(player, NativePlayerSpecs.IOS_PRODUCER, allowMuxed = true)
        assertNotNull(muxed)
        assertEquals(18, muxed?.itag)
        assertTrue(muxed?.mimeType?.startsWith("video/mp4") == true)
        assertEquals(AudioTransport.DIRECT, muxed?.transport)
    }

    @Test fun mediaHeadersKeepOnlyExactFirstPartyOriginsAndDropSecrets() {
        val kept = safeMediaHeaders(mapOf(
            "User-Agent" to "TestAgent",
            "Origin" to "https://music.youtube.com",
            "Referer" to "https://www.youtube.com/",
            "Cookie" to "SAPISID=secret",
            "Authorization" to "SAPISIDHASH secret",
            "X-Goog-Visitor-Id" to "Cgtsecret",
            "Range" to "bytes=0-100"
        ))
        assertEquals(setOf("User-Agent", "Origin", "Referer"), kept.keys)
        assertEquals(emptyMap<String, String>(), safeMediaHeaders(mapOf(
            "Origin" to "https://music.youtube.com.evil.org",
            "Referer" to "https://m.youtube.com/"
        )))
    }

    @Test fun hardContentDenialsAreNeverTreatedAsSoftClientFallbacks() {
        for (code in listOf("age_restricted", "region_unavailable", "entitlement_required",
            "account_restricted", "content_unavailable", "protected")) {
            assertTrue(code, code in hardPlaybackDenials)
        }
        for (code in listOf("login_required", "client_unsupported", "reload_required", "unknown_status")) {
            assertFalse(code, code in hardPlaybackDenials)
        }
    }

    @Test fun continuationTopLevelContentsAndPlaylistIdsWithoutPageTypeAreParsed() {
        val doc = JSONObject("""{"contents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Playlist","navigationEndpoint":{"browseEndpoint":{"browseId":"MPSPPL_example"}}}]}}}]}}]}}]}},"continuationContents":null,"trackingParams":"x","onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next-token"}}}}]}}]}""")
        val records = InnerTubeClient.parseRecords(doc)
        assertEquals(1, records.size)
        assertEquals(YouTubeKind.PLAYLIST, records.single().remoteKind)
        assertEquals("next-token", InnerTubeClient.continuationOf(doc))

        val card = JSONObject("""{"musicCardShelfRenderer":{"title":{"runs":[{"text":"Card Song"}]},"onTap":{"watchEndpoint":{"videoId":"abcdefghijk"}}}}""")
        val cardRecord = InnerTubeClient.parseRecords(card).single()
        assertEquals(YouTubeKind.SONG, cardRecord.remoteKind)
        assertEquals("abcdefghijk", cardRecord.remoteId)
    }
}
```

---

## 9. Build (JDK 21 + Android SDK 37.0, run separately so Gradle doesn't OOM)

```bash
# 1. Unit tests
./gradlew :app:testDebugUnitTest --max-workers=2

# 2. APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug --max-workers=2
```

If Android Studio shows any red error or a test fails, paste the exact error line here and I'll give you the fix for that spot.