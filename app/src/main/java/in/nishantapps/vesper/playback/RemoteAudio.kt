package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*

import android.net.Uri
import java.io.IOException
import java.net.URI
import java.util.Locale
import com.metrolist.innertubex.sabr.SabrBootstrap
import com.metrolist.innertubex.extraction.AudioQuality

internal class RemoteAudioUnavailable(message: String) : IOException(message)

internal data class DirectAudioFormat(val url: String, val mimeType: String, val bitrate: Long, val drc: Boolean = false)
internal data class RemoteAudioStream(
    val url: String,
    val ttlSeconds: Long,
    val headers: Map<String, String> = emptyMap(),
    val transport: AudioTransport = AudioTransport.DIRECT,
    val contentLength: Long? = null,
    val rangeChunkSize: Long = 1_048_576L,
    val sabr: SabrBootstrap? = null,
    val itag: Int? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int = 0
) {
    override fun toString(): String = "RemoteAudioStream(ttlSeconds=$ttlSeconds)"
}

internal enum class AudioTransport { DIRECT, HLS, RANGED, SABR }

internal interface DirectAudioProvider : AutoCloseable {
    val sessionRevision: Long
    fun resolveAudio(videoId: String): RemoteAudioStream
    fun resolveAudio(videoId:String,quality:AudioQuality):RemoteAudioStream=resolveAudio(videoId)
    override fun close() = Unit
}

internal class CatalogAudioProvider(private val client: InnerTubeClient) : DirectAudioProvider {
    override val sessionRevision: Long get() = client.sessionRevision
    override fun resolveAudio(videoId: String) = client.resolveAudio(videoId)
}
internal data class AudioCandidateSelection(val stream: RemoteAudioStream?, val failure: AudioFailure?)

internal fun evaluateAudioCandidate(
    formats: List<DirectAudioFormat>, protectedAudioCount: Int, ttlSeconds: Long
): AudioCandidateSelection {
    val chosen = selectDirectAudio(formats)
    if (chosen != null) {
        return AudioCandidateSelection(
            RemoteAudioStream(chosen.url, ttlSeconds.coerceIn(0L, 1800L)), null
        )
    }
    val failure = classifyAudioFailure(formats, protectedAudioCount)
    if (failure == AudioFailure.PROTECTED) throw RemoteAudioUnavailable(failure.explanation)
    return AudioCandidateSelection(null, failure)
}

internal fun shouldRefreshAudioStream(responseCode: Int, errorCount: Int): Boolean =
    errorCount == 1 && (responseCode == 403 || responseCode == 410)
    
internal fun remoteAudioFailureMessage(responseCode: Int?, providerMessage: String? = null): String {
    if (!providerMessage.isNullOrBlank()) return providerMessage
    return when (responseCode) {
        403 -> "YouTube Music rejected the audio stream. Retry playback or try another track."
        404, 410 -> "The audio stream expired or is no longer available. Retry playback."
        else -> "Native playback is unavailable for this track."
    }
}

private val supportedAudioMimeTypes = setOf("audio/mp4", "audio/webm", "audio/aac", "audio/mpeg")

private fun DirectAudioFormat.audioMime(): String = mimeType.substringBefore(';').trim().lowercase()

internal fun isAllowedMediaUrl(url: String): Boolean {
    val address = runCatching { URI(url) }.getOrNull() ?: return false
    val host = address.host?.lowercase().orEmpty()
    return address.scheme.equals("https", ignoreCase = true) &&
        address.rawUserInfo == null && address.port in listOf(-1, 443) &&
        (host == "googlevideo.com" || host.endsWith(".googlevideo.com"))
}

internal fun isAllowedHlsUrl(url: String): Boolean {
    val address = runCatching { URI(url) }.getOrNull() ?: return false
    val host = address.host?.lowercase().orEmpty()
    return address.scheme.equals("https", ignoreCase = true) &&
        address.rawUserInfo == null && address.port in listOf(-1, 443) &&
        (isAllowedMediaUrl(url) || host == "youtube.com" || host.endsWith(".youtube.com")) &&
        (address.path.orEmpty().startsWith("/manifest/") ||
            address.path.orEmpty().startsWith("/api/manifest/"))
}

internal fun isSupportedStream(stream: RemoteAudioStream): Boolean = when (stream.transport) {
    AudioTransport.DIRECT -> isAllowedMediaUrl(stream.url)
    AudioTransport.HLS -> isAllowedHlsUrl(stream.url)
    AudioTransport.RANGED -> isAllowedMediaUrl(stream.url) &&
        (stream.contentLength ?: 0) > 0 && stream.rangeChunkSize > 0
    AudioTransport.SABR -> stream.sabr?.let { isAllowedMediaUrl(it.serverAbrStreamingUrl) } == true
}

/**
 * The plain-file save path needs a single resumable resource. HLS playlists and SABR sessions are
 * saved by their own handlers in `data/downloads` instead, so they are excluded here.
 */
internal fun RemoteAudioStream.canSaveOffline(): Boolean =
    (transport == AudioTransport.DIRECT || transport == AudioTransport.RANGED) && isAllowedMediaUrl(url)

internal fun selectDirectAudio(formats: List<DirectAudioFormat>): DirectAudioFormat? =
    formats.filter { it.audioMime() in supportedAudioMimeTypes && isAllowedMediaUrl(it.url) }
        .maxWithOrNull(compareBy<DirectAudioFormat> { !it.drc }.thenBy { it.bitrate })

internal enum class AudioFailure(val operation: String, val explanation: String) {
    NO_FORMATS("no_audio_formats", "YouTube Music returned no audio formats."),
    PROTECTED("protected_audio_formats", "The returned audio formats require protected playback."),
    MISSING_URL("missing_direct_audio_url", "YouTube Music did not provide a direct audio URL for in-app playback."),
    UNSUPPORTED_MIME("unsupported_audio_format", "The returned direct audio formats are not supported by this player."),
    INVALID_URL("rejected_audio_url", "The returned audio URL did not pass the player's safety checks.")
}

internal fun classifyAudioFailure(formats: List<DirectAudioFormat>, protectedAudioCount: Int): AudioFailure {
    val audio = formats.filter { it.audioMime().startsWith("audio/") }
    if (audio.isEmpty()) return if (protectedAudioCount > 0) AudioFailure.PROTECTED else AudioFailure.NO_FORMATS
    val direct = audio.filter { it.url.isNotBlank() }
    if (direct.isEmpty()) return AudioFailure.MISSING_URL
    if (direct.none { it.audioMime() in supportedAudioMimeTypes }) return AudioFailure.UNSUPPORTED_MIME
    return AudioFailure.INVALID_URL
}

/** Stable media IDs let Media3 resolve the next song when needed, including after a seek. */
internal fun Track.remoteMediaUri(): Uri? {
    val id = this.id.removePrefix("yt-track-")
    if (!this.id.startsWith("yt-track-") || !id.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
    return Uri.parse("vesper-yt://track/$id")
}

/**
 * Keep signed URLs in memory only. The provider can be replaced independently of the
 * Media3 session. Never reuse an entry from an earlier account session.
 */
internal class DirectAudioCache(
    private val provider: DirectAudioProvider,
    private val nowMillis: () -> Long,
    private val capacity: Int = 32
) {
    private data class Entry(val stream: RemoteAudioStream, val deadline: Long)
    private val cache = LinkedHashMap<Pair<String,AudioQuality>, Entry>(16, .75f, true)
    private var accountRevision = Long.MIN_VALUE

    init { require(capacity > 0) }

    private val requestLocks=Array(16){Any()}
    private var generation=0L

    fun resolve(videoId: String,quality:AudioQuality=AudioQuality.HIGH): RemoteAudioStream {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) {
            throw RemoteAudioUnavailable("Invalid track ID.")
        }
        val key=videoId to quality
        val lock=requestLocks[(key.hashCode() and Int.MAX_VALUE)%requestLocks.size]
        return synchronized(lock) {
            val revision=provider.sessionRevision
            val epoch=synchronized(this) {
                if(revision!=accountRevision) {
                    cache.clear()
                    accountRevision=revision
                    generation++
                }
                cache[key]?.takeIf { it.deadline>nowMillis() }?.let { return it.stream }
                cache.remove(key)
                generation
            }
            val result=provider.resolveAudio(videoId,quality)
            if(revision!=provider.sessionRevision)
                throw RemoteAudioUnavailable("Account changed. Retry playback.")
            if(!isSupportedStream(result))
                throw RemoteAudioUnavailable("The audio URL did not pass the player's safety checks.")
            val stream=result.copy(headers=safeMediaHeaders(result.headers))
            val ttl=(stream.ttlSeconds.coerceIn(0L,1800L)-30L).coerceAtLeast(0L)
            synchronized(this) {
                if(revision!=provider.sessionRevision)
                    throw RemoteAudioUnavailable("Account changed. Retry playback.")
                if(ttl>0 && generation==epoch && accountRevision==revision) {
                    cache[key]=Entry(stream,nowMillis()+ttl*1000L)
                    while(cache.size>capacity)cache.remove(cache.keys.first())
                }
            }
            stream
        }
    }

    @Synchronized fun invalidate() {
        generation++
        cache.clear()
        accountRevision=provider.sessionRevision
    }

    @Synchronized fun invalidate(videoId:String) {
        generation++
        cache.keys.removeAll { it.first==videoId }
    }

}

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

/** Signed media URLs may carry credentials in both their query and path.
 * Log only the validated origin and a fixed endpoint label. */
internal fun redactedStreamUrl(url: String): String {
    if (!isAllowedMediaUrl(url) && !isAllowedHlsUrl(url)) return "[unavailable]"
    val address = URI(url)
    val path = address.path.orEmpty()
    val endpoint = when {
        path == "/videoplayback" || path.startsWith("/videoplayback/") -> "/videoplayback"
        path.startsWith("/api/manifest/") -> "/api/manifest/[redacted]"
        path.startsWith("/manifest/") -> "/manifest/[redacted]"
        else -> "/[redacted]"
    }
    return "https://" + address.host.lowercase(java.util.Locale.ROOT) + endpoint +
        if (address.rawQuery != null) "?[redacted]" else ""
}


/** Explicitly recoverable media transport failure, not a provider playability denial. */
internal class MediaTransientFailure : IOException("Temporary media transport failure.")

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
