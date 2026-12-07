package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.player.*

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

internal data class ProviderLyrics(val plain:String?,val cues:List<YouTubeTranscriptCue>)

/** Explicit non-vocal markers used by LRC and caption providers. */
internal fun isInstrumentalLyric(text:String):Boolean {
    val value=text.trim()
    if(value.isEmpty() || value.all { it.isWhitespace() || it in "♪♫♬♩…" })return true
    return Regex("""(?i)^(?:\[|\()(?:instrumental(?: break)?|music|interlude|intro|outro)(?:\]|\))$""").matches(value)
}

/** Parse only real timestamp tags; do not estimate timestamps from lyric length. */
internal fun parseLrc(raw:String,durationMs:Long):List<YouTubeTranscriptCue> {
    val stamp=Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    val offset=Regex("""(?im)^\[offset:([+-]?\d+)]""").find(raw)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-10000,10000) ?: 0L
    val parsed=mutableListOf<YouTubeTranscriptCue>()
    for(line in raw.lineSequence().take(2000)) {
        val matches=stamp.findAll(line).toList()
        if(matches.isEmpty()) continue
        val text=line.substring(matches.last().range.last+1).trim()
        for(match in matches) {
            val seconds=match.groupValues[2].toInt()
            if(seconds>=60) continue
            val ms=(match.groupValues[1].toLong()*60+seconds)*1000+
                match.groupValues[3].padEnd(3,'0').toLong()+offset
            if(ms in 0..durationMs) parsed+=YouTubeTranscriptCue(ms,0,text)
        }
    }
    val sorted=parsed.sortedBy { it.startOffsetMs }.distinctBy { it.startOffsetMs to it.text }
    if(sorted.count { !isInstrumentalLyric(it.text) }<2) return emptyList()
    val boundaries=sorted.map { it.startOffsetMs }.distinct()
    return sorted.filterNot { isInstrumentalLyric(it.text) }.map { cue ->
        val index=boundaries.binarySearch(cue.startOffsetMs)
        cue.copy(durationMs=((boundaries.getOrNull(index+1) ?: durationMs)-cue.startOffsetMs).coerceAtLeast(0))
    }
}

/** Public lyrics lookup, independent of the YouTube account and media transport.
 *  Only title, artist and duration are sent; no cookies, identifiers or playback credentials.
 */
internal suspend fun lookupSyncedLyrics(title:String,artist:String,seconds:Int):List<YouTubeTranscriptCue> =
    withContext(Dispatchers.IO) {
        if(title.isBlank() || artist.isBlank() || seconds !in 1..3600) return@withContext emptyList()
        fun encode(value:String)=URLEncoder.encode(value.take(512),"UTF-8")
        val url=URL("https://lrclib.net/api/get?track_name="+encode(title)+"&artist_name="+encode(artist)+"&duration="+seconds)
        val connection=url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.connectTimeout=5000
            connection.readTimeout=5000
            connection.setRequestProperty("User-Agent","Vesper/0.1.0 (Android music player)")
            connection.setRequestProperty("Accept","application/json")
            if(connection.responseCode!=200) return@withContext emptyList()
            val raw=connection.inputStream.bufferedReader().use { reader ->
                val output=StringBuilder()
                val buffer=CharArray(4096)
                while(true) {
                    val n=reader.read(buffer)
                    if(n<0) break
                    if(output.length+n>512*1024) return@withContext emptyList()
                    output.append(buffer,0,n)
                }
                output.toString()
            }
            val doc=JSONObject(raw)
            if(doc.optBoolean("instrumental") || abs(doc.optDouble("duration",-100.0)-seconds)>2.0)
                return@withContext emptyList()
            if(doc.optString("trackName").trim().equals(title.trim(),ignoreCase=true).not() ||
                doc.optString("artistName").trim().equals(artist.trim(),ignoreCase=true).not())
                return@withContext emptyList()
            val lrc=doc.optString("syncedLyrics").takeUnless { it=="null" }.orEmpty()
            parseLrc(lrc,seconds*1000L)
        } finally { connection.disconnect() }
    }

internal fun parseProviderTimedLyrics(data:JSONObject?):ProviderLyrics? {
    val array=data?.optJSONArray("timedLyricsData") ?: return null
    val lines=mutableListOf<String>()
    val cues=mutableListOf<YouTubeTranscriptCue>()
    for(i in 0 until minOf(array.length(),2000)) {
        val line=array.optJSONObject(i) ?: continue
        val text=line.optString("lyricLine").trim()
        if(text.isBlank()) continue
        lines+=text
        val range=line.optJSONObject("cueRange") ?: continue
        val start=range.optLong("startTimeMilliseconds",-1)
        val end=range.optLong("endTimeMilliseconds",-1)
        if(start>=0 && end>=start) cues+=YouTubeTranscriptCue(start,end-start,text)
    }
    return ProviderLyrics(lines.joinToString("\n").ifBlank { null },
        if(cues.size>=2 && cues.size==lines.size) orderedPlaybackCues(cues) else emptyList())
}
