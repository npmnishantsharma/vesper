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

internal fun selectDirectAudio(formats: List<DirectAudioFormat>): DirectAudioFormat? =
    formats.filter { format ->
        val address = runCatching { URI(format.url) }.getOrNull()
        val host = address?.host?.lowercase().orEmpty()
        format.mimeType.substringBefore(';').trim().lowercase() in setOf("audio/mp4", "audio/webm", "audio/aac", "audio/mpeg") &&
            address?.scheme.equals("https", ignoreCase = true) &&
            address?.rawUserInfo == null &&
            (host == "googlevideo.com" || host.endsWith(".googlevideo.com"))
    }.maxWithOrNull(compareBy<DirectAudioFormat> { !it.drc }.thenBy { it.bitrate })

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

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        if (dataSpec.uri.scheme != "afterglow-yt") return dataSpec
        val videoId = dataSpec.uri.lastPathSegment ?: throw RemoteAudioUnavailable("Invalid track ID.")
        return dataSpec.withUri(resolve(videoId))
    }
}
