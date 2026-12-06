package com.afterglow.recordroom

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeLocale
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrChunk
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.Locale

/** Uses the upstream extraction engine; the existing Media3 service owns decoding. */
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
    private val extractor = InnerTubeExtractor(
        configParser = YtConfigParserImpl(http, innerTube, config, cipherService = cipher),
        cipherService = cipher,
        innerTube = innerTube
    )

    override val sessionRevision: Long get() = catalog.sessionRevision

    override fun resolveAudio(videoId: String): RemoteAudioStream = runBlocking(Dispatchers.IO) {
        debugPlayback("resolve_start")
        // Connected playback is resolved through a single authenticated player
        // response. A denial never falls back to another identity.
        if (catalog.hasConnectedAccount) {
            debugPlayback("access_check_connected_account")
            return@runBlocking resolveConnectedAudio(videoId, catalog.sessionRevision)
        }
        // Use the current library's Music player API instead of the legacy catalog transport
        // for the anonymous authorization check. Never retry access-denied content as another user.
        val player = try {
            JSONObject(innerTube.player(YouTubeClient.WEB_REMIX, videoId).bodyAsText())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugPlayback("player_request_failed")
            ErrorReporter.report("playback", "innertubex_player_request", e)
            throw RemoteAudioUnavailable("YouTube Music player request failed. Check your connection and retry.")
        }
        checkPlaybackAccess(player, "public")
        debugPlayback("player_status_OK")
        val stream = try {
            extractor.extract(
                videoId = videoId,
                hints = ContentHints(wantVideo = false).withStreamCapabilities(
                    allowHls = true, allowSabr = true, allowBoundedRange = true
                ),
                audioQuality = AudioQuality.HIGH
            )
        } catch (e: StreamResolveException) {
            debugPlayback("extract_" + e.reason.name.lowercase(Locale.ROOT))
            ErrorReporter.report("playback", "innertubex_" + e.reason.name.lowercase(Locale.ROOT), e)
            throw RemoteAudioUnavailable(when (e.reason) {
                StreamResolveException.Reason.AGE_RESTRICTED -> "This track is age-restricted."
                StreamResolveException.Reason.UNAVAILABLE -> "This track is unavailable."
                StreamResolveException.Reason.NETWORK -> "Could not connect to the media provider."
                else -> "InnerTubeX could not resolve a playable audio stream."
            })
        } ?: throw RemoteAudioUnavailable("InnerTubeX did not return a supported audio stream.")
        val transport = when {
            stream.sabrBootstrap != null -> AudioTransport.SABR
            stream.mimeType.orEmpty().contains("mpegurl", ignoreCase = true) -> AudioTransport.HLS
            stream.mimeType?.startsWith("audio/", ignoreCase = true) != true ->
                throw RemoteAudioUnavailable("The provider did not return an audio stream.")
            stream.requireBoundedRange || stream.useRangeChunks -> AudioTransport.RANGED
            else -> AudioTransport.DIRECT
        }
        val ttl = stream.expiresAt?.let { (it.toEpochMilliseconds() - System.currentTimeMillis()) / 1000L } ?: 120L
        val result = RemoteAudioStream(
            stream.audioUrl, ttl, stream.headers, transport,
            stream.contentLengthBytes, stream.rangeChunkSizeBytes, stream.sabrBootstrap, stream.itag
        )
        if (!isSupportedStream(result)) throw RemoteAudioUnavailable("The provider returned an invalid media transport.")
        debugPlayback("resolved_" + transport.name.lowercase(Locale.ROOT) + " itag=" + stream.itag)
        debugPlayback("stream_url=" + redactedStreamUrl(stream.sabrBootstrap?.serverAbrStreamingUrl ?: stream.audioUrl))
        debugPlayback("stream_metadata mime=" + stream.mimeType.orEmpty().substringBefore(';').takeIf {
            it.matches(Regex("[A-Za-z0-9/+.-]{1,80}"))
        }.orEmpty() + " bytes=" + stream.contentLengthBytes + " ttl_seconds=" + ttl)
        result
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
                            if (BuildConfig.DEBUG && !it.isSuccessful) {
                                runCatching {
                                    val doc = JSONObject(it.peekBody(16384L).string())
                                    val error = doc.optJSONObject("error")
                                    val category = error?.optString("status").orEmpty()
                                        .takeIf { value -> value in setOf("INTERNAL", "UNAVAILABLE", "INVALID_ARGUMENT",
                                            "UNAUTHENTICATED", "PERMISSION_DENIED", "RESOURCE_EXHAUSTED", "FAILED_PRECONDITION") }
                                        ?: "unknown"
                                    debugPlayback("account_server_error_category=" + category)
                                    debugPlayback(streamFieldSummary(doc))
                                }.onFailure { _ -> debugPlayback("account_error_body_not_json") }
                            }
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
            debugPlayback("account_session_metadata_present")
            debugPlayback("account_resolver_innertubex")
            val httpResponse = client.player(YouTubeClient.WEB_REMIX, videoId)
            debugPlayback("account_player_http_status=" + httpResponse.status.value)
            if (httpResponse.status.value !in 200..299)
                throw RemoteAudioUnavailable("YouTube Music player returned HTTP " + httpResponse.status.value + ".")
            val response = JSONObject(httpResponse.bodyAsText())
            debugPlayback("account_player_json_parsed")
            if (!catalog.hasConnectedAccount || catalog.sessionRevision != revision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            checkPlaybackAccess(response, "account_innertubex")
            debugPlayback(streamFieldSummary(response))
            val result = authorizedAccountStream(response)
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
