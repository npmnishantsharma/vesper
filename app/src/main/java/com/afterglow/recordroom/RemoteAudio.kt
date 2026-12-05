package com.afterglow.recordroom

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import java.io.IOException
import java.net.URI

internal class RemoteAudioUnavailable(message: String) : IOException(message)

internal data class DirectAudioFormat(val url: String, val mimeType: String, val bitrate: Long, val drc: Boolean = false)
internal data class RemoteAudioStream(val url: String, val ttlSeconds: Long)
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
    errorCount == 1 && responseCode in setOf(403, 410)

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

private fun DirectAudioFormat.hasAllowedDirectUrl(): Boolean {
    val address = runCatching { URI(url) }.getOrNull() ?: return false
    val host = address.host?.lowercase().orEmpty()
    return address.scheme.equals("https", ignoreCase = true) &&
        address.rawUserInfo == null && address.port in listOf(-1, 443) &&
        (host == "googlevideo.com" || host.endsWith(".googlevideo.com"))
}

internal fun selectDirectAudio(formats: List<DirectAudioFormat>): DirectAudioFormat? =
    formats.filter { it.audioMime() in supportedAudioMimeTypes && it.hasAllowedDirectUrl() }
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
    return Uri.parse("afterglow-yt://track/$id")
}

@UnstableApi
internal class RemoteAudioResolver(private val client: InnerTubeClient) : ResolvingDataSource.Resolver {
    private data class Entry(val uri: Uri, val deadline: Long)
    private val cache = LinkedHashMap<String, Entry>(16, .75f, true)
    private var accountRevision = Long.MIN_VALUE

    @Synchronized
    private fun resolve(videoId: String): Uri {
        val revision = client.sessionRevision
        if (revision != accountRevision) {
            cache.clear()
            accountRevision = revision
        }
        val now = SystemClock.elapsedRealtime()
        cache[videoId]?.takeIf { it.deadline > now }?.let { return it.uri }
        cache.remove(videoId)
        val stream = client.resolveAudio(videoId)
        if (revision != client.sessionRevision) throw RemoteAudioUnavailable("Account changed. Retry playback.")
        val uri = Uri.parse(stream.url)
        // Keep the signed URL only in memory and refresh before its reported expiry.
        val ttl = (stream.ttlSeconds - 30L).coerceAtLeast(0L)
        if (ttl > 0) {
            cache[videoId] = Entry(uri, SystemClock.elapsedRealtime() + ttl * 1000L)
            while (cache.size > 32) cache.remove(cache.keys.first())
        }
        return uri
    }

    @Synchronized
    fun invalidate() {
        cache.clear()
        accountRevision = client.sessionRevision
    }

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        if (dataSpec.uri.scheme != "afterglow-yt") return dataSpec
        val videoId = dataSpec.uri.lastPathSegment ?: throw RemoteAudioUnavailable("Invalid track ID.")
        return dataSpec.withUri(resolve(videoId))
    }
}
