package `in`.nishantapps.vesper.playback.lyrics

import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

private fun metadataKey(value:String):String =
    Normalizer.normalize(value,Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+")," ").trim()

/** Match song title, artist, and duration before requesting timed lyrics.
 * Do not assume the first store result is the same recording. */
internal fun resolveAppleLyricsId(doc:JSONObject,q:LyricQuery):Long? {
    if(q.seconds !in 1..3600)return null
    val title=metadataKey(q.title)
    val artist=metadataKey(q.artist)
    if(title.isBlank() || artist.isBlank())return null
    val album=metadataKey(q.album)
    val expected=q.seconds*1000L
    val results=doc.optJSONArray("results") ?: return null
    data class Match(val id:Long,val delta:Long,val sameAlbum:Boolean)
    val matches=(0 until minOf(results.length(),5)).mapNotNull { i ->
        val item=results.optJSONObject(i) ?: return@mapNotNull null
        if(metadataKey(item.optString("trackName"))!=title ||
            metadataKey(item.optString("artistName"))!=artist)return@mapNotNull null
        val ms=item.optLong("trackTimeMillis",-1)
        val id=item.optLong("trackId",-1)
        if(id<=0L || ms !in 1L..7_200_000L)return@mapNotNull null
        val delta=abs(ms-expected)
        if(delta>4000L)return@mapNotNull null
        Match(id,delta,album.isNotBlank() && metadataKey(item.optString("collectionName"))==album)
    }
    return matches.minWithOrNull(compareBy<Match>{it.delta}.thenByDescending{it.sameAlbum})?.id
}

/** Prefer the raw TTML requested by the caller; accept a TTML string envelope
 * without inventing timings for unsupported response formats. */
internal fun parsePaxsenixLyrics(raw:String,q:LyricQuery):RichLyrics? {
    if(raw.length>768*1024 || q.seconds !in 1..3600)return null
    val body=raw.trimStart('\uFEFF',' ','\t','\r','\n')
    val ttml=if(body.startsWith("<"))body else {
        val doc=runCatching{JSONObject(body)}.getOrNull() ?: return null
        sequenceOf(doc.opt("ttml"),doc.opt("lyrics"),doc.opt("data"),
            doc.optJSONObject("data")?.opt("ttml"),doc.optJSONObject("data")?.opt("lyrics"))
            .filterIsInstance<String>().firstOrNull{it.trimStart().startsWith("<")} ?: return null
    }
    val lines=parseWordTtml(ttml,q.seconds*1000L)
        .filterNot{isInstrumentalLyric(it.cue.text)}
    if(lines.isEmpty())return null
    return RichLyrics(lines,q.videoId.orEmpty(),"","",LyricsSource.PAXSENIX,"Apple Music")
}
