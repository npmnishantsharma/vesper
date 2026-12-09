package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.data.catalog.*

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color

enum class Source(val label: String) { SPOTIFY("Spotify"), YOUTUBE("YouTube Music"), LOCAL("Local audio"), BOTH("Both services") }
enum class Screen { HOME, SEARCH, LIBRARY, BROWSE, LOADING, ALBUM, PLAYER, SETTINGS }
data class Track(val title: String, val seconds: Int, val uri: String, val id: String, val artUri: String? = null, val artist: String? = null, val origin: QueueTrackOrigin? = null, val destinations: SongDestinations = SongDestinations())
data class Record(
    val id: String, val title: String, val artist: String, val source: Source, val genre: String,
    val art: Int = 0, val artUri: String? = null, val tracks: List<Track>,
    val colors: List<Color> = listOf(Color(0xffadacba), Color(0xff574c57), Color(0xff252126)),
    val isDemo: Boolean = false, val remoteKind: YouTubeKind? = null,
    val remoteId: String? = null, val remoteParams: String? = null,
    val remoteSections: List<YouTubeSection> = emptyList(),
    val remoteShuffleEndpoint: YouTubeWatchEndpoint? = null,
    val remoteRadioEndpoint: YouTubeWatchEndpoint? = null
) {
    fun artworkUri(context: Context): Uri? = when {
        artUri != null -> Uri.parse(artUri)
        art != 0 -> Uri.parse("android.resource://${context.packageName}/$art")
        else -> null
    }
}

internal val Record.isNativePlaylist get()=id.startsWith("vesper-playlist-")
internal val Record.isGeneratedMix get()=id.startsWith("vesper-mix-")
internal val Record.isCuratedQueue get()=isNativePlaylist || isGeneratedMix

/** A single song starts playback; collections and artists remain browse destinations. */
internal fun Record.playsDirectlyOnTap(): Boolean =
    !isDemo && !isNativePlaylist && (remoteKind == YouTubeKind.SONG || (source == Source.LOCAL && tracks.size == 1))
