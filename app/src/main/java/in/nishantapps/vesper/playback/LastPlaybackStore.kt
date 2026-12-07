package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.theme.*

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject

internal data class LastPlayback(val record: Record, val index: Int, val position: Long,
    val shuffled: Boolean, val repeatMode: Int, val scope: String)

internal fun playbackScope(context: Context): String {
    val session = YouTubeSession(context)
    return "${session.enabled}:${session.revision}"
}

/** Persist catalog identity and position, not resolved media URLs or authorization. */
internal class LastPlaybackStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("last_playback", Context.MODE_PRIVATE)

    fun read(): LastPlayback? = runCatching {
        val raw = prefs.getString("queue", null) ?: return null
        if (raw.length > 512 * 1024) return null
        LastPlaybackCodec.decode(JSONObject(raw), playbackScope(context))
    }.getOrNull()

    fun save(player: Player) {
        val index = player.currentMediaItemIndex
        if (player.mediaItemCount == 0 || index !in 0 until player.mediaItemCount) return
        val active = player.currentMediaItem ?: return
        val scope = playbackScope(context)
        val snapshot = playbackFromItems(
            (maxOf(0, index - 60) until minOf(player.mediaItemCount, index + 90)).map(player::getMediaItemAt),
            active.mediaId, player.currentPosition, player.shuffleModeEnabled, player.repeatMode, scope
        ) ?: return
        val duration = player.duration
        val enriched = if (duration > 0 && duration / 1000L <= Int.MAX_VALUE) {
            val tracks = snapshot.record.tracks.toMutableList()
            tracks[snapshot.index] = tracks[snapshot.index].copy(seconds = (duration / 1000L).toInt())
            snapshot.copy(record = snapshot.record.copy(tracks = tracks))
        } else snapshot
        val encoded = LastPlaybackCodec.encode(enriched).toString()
        if (encoded.length <= 512 * 1024 && prefs.getString("queue", null) != encoded)
            prefs.edit().putString("queue", encoded).apply()
    }

    fun clearRemote() {
        val kind = runCatching { JSONObject(prefs.getString("queue", "{}") ?: "{}").optBoolean("remote") }.getOrDefault(true)
        val edit = prefs.edit().remove("pigment")
        if (kind) edit.remove("queue")
        edit.apply()
    }

    fun readPigment(key: String): FluidPigment? = runCatching {
        val obj = JSONObject(prefs.getString("pigment", null) ?: return null)
        if (obj.optString("key") != key) return null
        val colors = obj.getJSONArray("colors")
        val map = obj.getJSONArray("map")
        if (colors.length() !in 1..18 || map.length() != 144) return null
        FluidPigment(IntArray(colors.length()) { colors.getInt(it) }, IntArray(144) { map.getInt(it) })
    }.getOrNull()

    fun savePigment(key: String, pigment: FluidPigment) {
        prefs.edit().putString("pigment", JSONObject().put("key", key)
            .put("colors", JSONArray(pigment.colors.toList()))
            .put("map", JSONArray(pigment.map.toList())).toString()).apply()
    }
}

internal fun playbackItem(context: Context, record: Record, track: Track): MediaItem? {
    val uri = if (record.remoteKind != null) track.remoteMediaUri() ?: return null else Uri.parse(track.uri)
    val extras = Bundle().apply {
        putString("vesper.record", record.id)
        putString("vesper.kind", record.remoteKind?.name)
        putString("vesper.remoteId", record.remoteId)
        putString("vesper.remoteParams", record.remoteParams)
        putString("vesper.scope", playbackScope(context))
        putInt("vesper.seconds", track.seconds)
        putString("vesper.albumArt", record.artworkUri(context)?.toString())
        putString("vesper.albumArtist", record.artist)
    }
    return MediaItem.Builder().setMediaId(track.id).setUri(uri).setMediaMetadata(
        MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist ?: record.artist)
            .setAlbumTitle(record.title).setArtworkUri(track.artUri?.let(Uri::parse) ?: record.artworkUri(context))
            .setExtras(extras).build()
    ).build()
}

internal fun playbackFromItems(items: List<MediaItem>, activeId: String, position: Long,
    shuffled: Boolean, repeatMode: Int, scope: String): LastPlayback? {
    val active = items.firstOrNull { it.mediaId == activeId } ?: return null
    val metadata = active.mediaMetadata
    val extra = metadata.extras
    val remote = activeId.startsWith("yt-track-")
    if (remote && extra?.getString("vesper.scope") != scope) return null
    val recordId = extra?.getString("vesper.record") ?: activeId
    val tracks = items.mapNotNull { item ->
        val id = item.mediaId
        val md = item.mediaMetadata
        val videoId = id.removePrefix("yt-track-")
        val uri = if (remote) {
            if (!id.startsWith("yt-track-") || !videoId.matches(Regex("[A-Za-z0-9_-]{11}")) ||
                md.extras?.getString("vesper.scope") != scope) return@mapNotNull null
            "https://music.youtube.com/watch?v=$videoId"
        } else {
            item.localConfiguration?.uri?.takeIf { it.scheme == "content" || it.scheme == "file" }
                ?.toString() ?: return@mapNotNull null
        }
        Track(md.title?.toString() ?: "Track", md.extras?.getInt("vesper.seconds") ?: 0,
            uri, id, md.artworkUri?.toString(), md.artist?.toString())
    }
    val index = tracks.indexOfFirst { it.id == activeId }
    if (index < 0) return null
    val kind = if (remote) runCatching { YouTubeKind.valueOf(extra?.getString("vesper.kind").orEmpty()) }
        .getOrDefault(YouTubeKind.SONG) else null
    val record = Record(recordId, metadata.albumTitle?.toString() ?: tracks[index].title,
        extra?.getString("vesper.albumArtist") ?: tracks[index].artist.orEmpty(),
        if (remote) Source.YOUTUBE else Source.LOCAL, "Last played",
        artUri = extra?.getString("vesper.albumArt") ?: tracks[index].artUri, tracks = tracks,
        remoteKind = kind, remoteId = extra?.getString("vesper.remoteId") ?: if (remote) activeId.removePrefix("yt-track-") else null,
        remoteParams=extra?.getString("vesper.remoteParams"))
    return LastPlayback(record, index, position.coerceAtLeast(0), shuffled, repeatMode, scope)
}

internal object LastPlaybackCodec {
    fun encode(value: LastPlayback): JSONObject {
        val r = value.record
        return JSONObject().put("scope", value.scope).put("remote", r.remoteKind != null)
            .put("id", r.id).put("title", r.title).put("artist", r.artist).put("art", r.artUri)
            .put("kind", r.remoteKind?.name).put("remoteId", r.remoteId).put("params",r.remoteParams)
            .put("index", value.index).put("position", value.position).put("shuffle", value.shuffled)
            .put("repeat", value.repeatMode).put("tracks", JSONArray().apply {
                r.tracks.forEach { t ->
                    put(JSONObject().put("id", t.id).put("title", t.title).put("seconds", t.seconds)
                        .put("uri", if (r.remoteKind == null) t.uri else null).put("art", t.artUri).put("artist", t.artist))
                }
            })
    }

    fun decode(obj: JSONObject, scope: String): LastPlayback? {
        val remote = obj.optBoolean("remote")
        if (remote && obj.optString("scope") != scope) return null
        val array = obj.optJSONArray("tracks") ?: return null
        if (array.length() !in 1..150) return null
        fun JSONObject.optional(key: String) = optString(key).takeIf { it.isNotBlank() && it != "null" }
        val tracks = (0 until array.length()).map { i ->
            val t = array.getJSONObject(i)
            val id = t.getString("id")
            val uri = if (remote) {
                val video = id.removePrefix("yt-track-")
                if (!id.startsWith("yt-track-") || !video.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
                "https://music.youtube.com/watch?v=$video"
            } else t.optString("uri").takeIf { it.startsWith("content://") || it.startsWith("file://") } ?: return null
            Track(t.getString("title"), t.optInt("seconds").coerceAtLeast(0), uri, id, t.optional("art"), t.optional("artist"))
        }
        val index = obj.optInt("index", -1)
        if (index !in tracks.indices) return null
        val kind = if (remote) runCatching { YouTubeKind.valueOf(obj.optString("kind")) }.getOrDefault(YouTubeKind.SONG) else null
        return LastPlayback(Record(obj.getString("id"), obj.getString("title"), obj.getString("artist"),
            if (remote) Source.YOUTUBE else Source.LOCAL, "Last played", artUri = obj.optional("art"),
            tracks = tracks, remoteKind = kind, remoteId = obj.optional("remoteId"),remoteParams=obj.optional("params")), index,
            obj.optLong("position").coerceAtLeast(0), obj.optBoolean("shuffle"), obj.optInt("repeat").coerceIn(0,2), scope)
    }
}
