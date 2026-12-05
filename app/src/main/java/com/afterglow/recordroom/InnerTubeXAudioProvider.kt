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
        // If a user connected an account, honor that account's explicit access verdict
        // before attempting public playback. Do not reuse its cookies in a new origin.
        if (catalog.hasConnectedAccount) {
            debugPlayback("access_check_connected_account")
            checkPlaybackAccess(catalog.playerInfo(videoId), "account")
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
        result
    }

    fun sabrChunks(stream: RemoteAudioStream): Flow<SabrChunk> =
        SabrAudioStream(http, requireNotNull(stream.sabr)).chunks()

    override fun close() {
        innerTube.close()
        http.close()
    }
}

/** Log fixed categories only; no media URLs, account identifiers, tokens or raw responses. */
internal fun debugPlayback(event: String) {
    if (BuildConfig.DEBUG) Log.d("AfterglowPlayback", event)
}

internal fun playbackAccessFailure(player: JSONObject): Pair<String, String>? {
    val status = player.optJSONObject("playabilityStatus")
    val code = status?.optString("status").orEmpty()
    if (status?.optBoolean("ageGated", false) == true) return "age_restricted" to "This track is age-restricted."
    if (code != "OK") {
        val reason = status?.optString("reason").orEmpty().lowercase(Locale.ROOT)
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

private fun checkPlaybackAccess(player: JSONObject, stage: String) {
    playbackAccessFailure(player)?.let { (code, message) ->
        debugPlayback("player_status_" + stage + "_" + code)
        ErrorReporter.report("playback", "innertubex_" + code)
        throw RemoteAudioUnavailable(message)
    }
}
