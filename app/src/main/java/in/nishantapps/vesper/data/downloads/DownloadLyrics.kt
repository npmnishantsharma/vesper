package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import `in`.nishantapps.vesper.playback.lyrics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Lyrics that ship with a download. The player already prefers [OfflineLyrics], so saving the
 * same keys here makes a downloaded song show its synced lyrics with no network at all.
 * Best effort: a provider failure never fails the audio download.
 */
internal object DownloadLyrics {
    private const val TIMEOUT_MS=20000L

    private fun keys(scope:String,trackId:String,seconds:Int):List<LyricLineKey> =
        listOf(seconds,seconds+1,seconds-1).filter{it in 1..3600}.distinct()
            .map{LyricLineKey(scope,trackId,it)}

    suspend fun capture(context:Context,scope:String,trackId:String,videoId:String?,title:String,
        artist:String,album:String,seconds:Int):Boolean {
        if(seconds !in 1..3600 || title.isBlank())return false
        val secondsKey=lyricDurationSeconds(0L,seconds)
        if(secondsKey !in 1..3600)return false
        return try {
            withTimeoutOrNull(TIMEOUT_MS) {
                val aggregator=LyricsAggregator()
                val query=LyricQuery(videoId?.takeIf{REMOTE_TRACK_ID.matches(it)},title.take(200),artist.take(200),
                    album.take(200),secondsKey)
                val results=mutableMapOf<LyricsSource,RichLyrics>()
                aggregator.lookup(query,LyricsSource.defaults) { source,result->
                    if(result!=null)results[source]=result
                }
                var best=bestLyrics(results.values.toList(),LyricsSource.entries)
                if(best?.hasWordTiming!=true) {
                    aggregator.lookup(query,setOf(LyricsSource.LYRICSPLUS)) { source,result->
                        if(result!=null)results[source]=result
                    }
                    best=bestLyrics(results.values.toList(),LyricsSource.entries) ?: best
                }
                val found=best ?: return@withTimeoutOrNull false
                val store=OfflineLyrics(lyricsDirectory(context))
                keys(scope,trackId,secondsKey).any{store.save(it,found)}
            } ?: false
        } catch(cancel:CancellationException) {
            throw cancel
        } catch(_:Exception) {
            false
        }
    }

    /** Remove the per-track lyric copies together with the audio file. */
    fun forget(context:Context,scope:String,trackId:String,seconds:Int) {
        if(seconds !in 1..3600)return
        runCatching {
            val store=OfflineLyrics(lyricsDirectory(context))
            keys(scope,trackId,lyricDurationSeconds(0L,seconds)).forEach{store.remove(it)}
        }
    }

    fun directory(context:Context):File=lyricsDirectory(context)
}
