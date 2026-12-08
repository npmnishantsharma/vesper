package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

internal enum class LyricsSource(val label:String,val detail:String,val enabledByDefault:Boolean=true) {
    UNISON("Unison","Community TTML / LRC"),
    BETTER("Better Lyrics","TTML · public cached results"),
    PAXSENIX("Paxsenix","Apple Music TTML via iTunes metadata lookup"),
    SIMPMUSIC("SimpMusic","Community enhanced LRC"),
    LYRICSPLUS("LyricsPlus","Legacy mirrors · availability varies",false),
    QQ("QQ Music","Word timing via Better Lyrics"),
    KUGOU("KuGou","Line timing via Better Lyrics");
    companion object {
        val defaults get()=entries.filter { it.enabledByDefault }.toSet()
    }
}

internal data class LyricQuery(val videoId:String?,val title:String,val artist:String,val album:String,val seconds:Int)

internal fun RichLyrics.granularity():Int {
    if(!hasWordTiming)return if(lines.isNotEmpty())1 else 0
    // A contiguous timed boundary inside a word indicates sub-word timing.
    return if(lines.any { line -> line.words.zipWithNext().any { (a,b) ->
        a.to==b.from && b.from in 1 until line.cue.text.length &&
            line.cue.text[b.from-1].isLetterOrDigit() && line.cue.text[b.from].isLetterOrDigit()
    } })3 else 2
}

internal fun bestLyrics(results:List<RichLyrics>,order:List<LyricsSource>):RichLyrics? =
    results.filter { it.lines.isNotEmpty() }.sortedWith(
        compareByDescending<RichLyrics>{it.granularity()}
            .thenBy { order.indexOf(it.provider).let { i -> if(i<0) Int.MAX_VALUE else i } }
    ).firstOrNull()

private fun JSONObject.string(key:String)=optString(key).takeIf { it.isNotBlank() && it!="null" }
private fun rich(lines:List<WordLyricLine>,q:LyricQuery,source:LyricsSource,upstream:String?=null):RichLyrics? =
    lines.takeIf{it.isNotEmpty()}?.let { RichLyrics(it,q.videoId.orEmpty(),"","",source,upstream) }

internal fun parseEnhancedLrc(raw:String,durationMs:Long):List<WordLyricLine> {
    if(raw.length>512*1024)return emptyList()
    val lineTag=Regex("""^\[(\d{1,3}:\d{2}(?:\.\d{1,3})?)]""")
    val wordTag=Regex("""<(\d{1,3}:\d{2}(?:\.\d{1,3})?)>""")
    val offset=Regex("""(?im)^\[offset:([+-]?\d+)]""").find(raw)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-10000,10000) ?: 0L
    val lines=raw.lineSequence().take(2000).mapNotNull { row ->
        val tag=lineTag.find(row) ?: return@mapNotNull null
        val start=(parseLyricTime(tag.groupValues[1]) ?: return@mapNotNull null)+offset
        if(start !in 0..durationMs)return@mapNotNull null
        val body=row.substring(tag.range.last+1)
        val tags=wordTag.findAll(body).take(501).toList()
        val text=StringBuilder()
        val words=mutableListOf<TimedWord>()
        if(tags.isEmpty())text.append(body)
        else {
            text.append(body.substring(0,tags.first().range.first))
            tags.forEachIndexed { i,t ->
                val next=tags.getOrNull(i+1)
                val from=text.length
                text.append(body.substring(t.range.last+1,next?.range?.first ?: body.length))
                val a=parseLyricTime(t.groupValues[1])?.plus(offset)
                val b=next?.let { parseLyricTime(it.groupValues[1]) }?.plus(offset)
                if(a!=null && a in start..durationMs && text.substring(from).isNotBlank()) {
                    // No invented end time. A last word without a boundary lights at its start.
                    val end=b?.takeIf { it>=a && it<=durationMs+2000 } ?: a
                    words+=TimedWord(from,text.length,a,end)
                }
            }
        }
        val full=text.toString()
        if(full.isBlank() || full.length>4000)return@mapNotNull null
        val trim=full.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val clean=full.trim()
        val valid=words.mapNotNull {
            val a=(it.from-trim).coerceIn(0,clean.length)
            val b=(it.to-trim).coerceIn(0,clean.length)
            if(b>a)it.copy(from=a,to=b) else null
        }
        WordLyricLine(YouTubeTranscriptCue(start,0,clean),valid.takeIf { it.size>=2 }.orEmpty())
    }.toList().sortedBy { it.cue.startOffsetMs }.distinctBy { it.cue.startOffsetMs to it.cue.text }
    if(lines.none { it.words.size>=2 })return parseLrc(raw.replace(wordTag,""),durationMs).map { WordLyricLine(it,emptyList()) }
    // Timestamp-only rows mark instrumental boundaries, even when enhanced
    // LRC contains a mixture of word-timed and line-timed verses.
    val boundaries=(lines.map { it.cue.startOffsetMs }+raw.lineSequence().take(2000).mapNotNull { row ->
        lineTag.find(row)?.groupValues?.get(1)?.let(::parseLyricTime)?.plus(offset)
            ?.takeIf { it in 0..durationMs }
    }.toList()).distinct().sorted()
    return lines.filterNot { isInstrumentalLyric(it.cue.text) }.map { l ->
        val next=boundaries.getOrNull(boundaries.binarySearch(l.cue.startOffsetMs)+1) ?: durationMs
        l.copy(cue=l.cue.copy(durationMs=(next-l.cue.startOffsetMs).coerceAtLeast(0)))
    }
}

/** LyricsPlus v2 timestamps are absolute milliseconds. Match text rather than guessing offsets. */
internal fun parseLyricsPlus(doc:JSONObject,q:LyricQuery):RichLyrics? {
    val items=doc.optJSONArray("lyrics") ?: return null
    val max=q.seconds*1000L
    val metadata=doc.optJSONObject("metadata")
    val reported=metadata?.string("totalDuration")?.let(::parseLyricTime)
    if(reported!=null && abs(reported-max)>5000)return null
    val lines=(0 until minOf(items.length(),2000)).mapNotNull { i ->
        val item=items.optJSONObject(i) ?: return@mapNotNull null
        val text=item.string("text") ?: return@mapNotNull null
        val start=item.optLong("time",-1)
        val duration=item.optLong("duration",-1)
        if(text.length>4000 || start !in 0..max || duration !in 0..max || start+duration>max+5000)return@mapNotNull null
        val words=mutableListOf<TimedWord>()
        val parts=item.optJSONArray("syllabus")
        var cursor=0
        if(parts!=null)for(j in 0 until minOf(parts.length(),500)) {
            val part=parts.optJSONObject(j) ?: continue
            val t=part.string("text") ?: continue
            val from=text.indexOf(t,cursor)
            val at=part.optLong("time",-1)
            val d=part.optLong("duration",-1)
            if(from<0 || at !in start..(start+duration) || d !in 0..max || at+d>start+duration+100)continue
            words+=TimedWord(from,from+t.length,at,at+d)
            cursor=from+t.length
        }
        WordLyricLine(YouTubeTranscriptCue(start,duration,text),words.takeIf { it.size>=2 }.orEmpty(),
            item.optJSONObject("translation")?.string("text"),item.optJSONObject("transliteration")?.string("text"))
    }.sortedBy { it.cue.startOffsetMs }.distinctBy { it.cue.startOffsetMs to it.cue.text }
    return rich(lines,q,LyricsSource.LYRICSPLUS,metadata?.string("source"))
}

internal fun parseSimpLyrics(doc:JSONObject,q:LyricQuery):RichLyrics? {
    if(!doc.optBoolean("success"))return null
    val array=doc.optJSONArray("data") ?: return null
    val choices=(0 until minOf(array.length(),20)).mapNotNull { i ->
        val item=array.optJSONObject(i) ?: return@mapNotNull null
        val id=item.string("videoId")
        if(q.videoId!=null && id!=q.videoId)return@mapNotNull null
        if(q.videoId==null && (!item.optString("songTitle").trim().equals(q.title.trim(),true) ||
            !item.optString("artistName").trim().equals(q.artist.trim(),true)))return@mapNotNull null
        val d=item.optDouble("duration",Double.NaN)
        if(d.isFinite() && d>0 && abs(d-q.seconds)>3)return@mapNotNull null
        val raw=item.string("syncedLyrics") ?: return@mapNotNull null
        rich(parseEnhancedLrc(raw,q.seconds*1000L),q,LyricsSource.SIMPMUSIC)
    }
    return bestLyrics(choices,listOf(LyricsSource.SIMPMUSIC))
}

/** QRC uses [lineStart,lineDuration] text(wordStart,wordDuration), all in ms. */
internal fun parseQrc(raw:String,durationMs:Long):List<WordLyricLine> {
    if(raw.length>512*1024)return emptyList()
    // QRC may be wrapped in XML with an escaped LyricContent attribute.
    val content=if(raw.contains("LyricContent=")) {
        Regex("""LyricContent="([^"]*)"""").find(raw)?.groupValues?.get(1)
            ?.replace("&#10;","\n")?.replace("&#13;","")?.replace("&quot;","\"")
            ?.replace("&lt;","<")?.replace("&gt;",">")?.replace("&amp;","&") ?: return emptyList()
    } else raw
    val head=Regex("""^\[(\d+),(\d+)]""")
    val part=Regex("""([^()]*)\((\d+),(\d+)\)""")
    return content.lineSequence().take(2000).mapNotNull { row ->
        val h=head.find(row) ?: return@mapNotNull null
        val start=h.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val d=h.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        if(start !in 0..durationMs || d !in 0..durationMs || start+d>durationMs+5000)return@mapNotNull null
        val text=StringBuilder()
        val words=mutableListOf<TimedWord>()
        for(m in part.findAll(row.substring(h.range.last+1)).take(500)) {
            val a=m.groupValues[2].toLongOrNull() ?: continue
            val b=m.groupValues[3].toLongOrNull() ?: continue
            val from=text.length
            text.append(m.groupValues[1])
            if(a in start..(start+d) && b in 0..durationMs && a+b<=start+d+100 && text.substring(from).isNotBlank())
                words+=TimedWord(from,text.length,a,a+b)
        }
        if(text.isBlank() || text.length>4000)return@mapNotNull null
        WordLyricLine(YouTubeTranscriptCue(start,d,text.toString()),words.takeIf{it.size>=2}.orEmpty())
    }.toList().sortedBy{it.cue.startOffsetMs}
}

/** Public API reads only: no account cookies, private keys, or access-control workarounds. */
internal class LyricsAggregator {
    private val unison=UnisonLyrics()
    private val permits=Semaphore(3)
    private data class CacheKey(val query:LyricQuery,val source:LyricsSource)
    private data class CacheValue(val at:Long,val result:RichLyrics?)
    private val cache=object:LinkedHashMap<CacheKey,CacheValue>(24,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<CacheKey,CacheValue>?)=size>24
    }
    private fun enc(s:String)=URLEncoder.encode(s.take(512),"UTF-8")
    private val mirrors=listOf("https://lyricsplus.binimum.org","https://lyricsplus.atomix.one",
        "https://lyricsplus-seven.vercel.app","https://lyricsplus.prjktla.workers.dev","https://lyrics-plus-backend.vercel.app")

    suspend fun lookup(q:LyricQuery,enabled:Set<LyricsSource>,force:Boolean=false,
        onResult:(LyricsSource,RichLyrics?)->Unit) = supervisorScope {
        enabled.forEach { source ->
            launch {
                val key=CacheKey(q,source)
                val cached=synchronized(cache){cache[key]}
                val now=System.currentTimeMillis()
                val result=if(!force && cached!=null && now-cached.at < if(cached.result!=null) 15*60_000L else 60_000L)cached.result
                else {
                    val value=try {
                        permits.withPermit { fetch(source,q) }
                    } catch(cancel:CancellationException){throw cancel}
                    catch(_:Exception){null}
                    synchronized(cache){cache[key]=CacheValue(System.currentTimeMillis(),value)}
                    value
                }
                onResult(source,result)
            }
        }
    }

    private suspend fun fetch(source:LyricsSource,q:LyricQuery):RichLyrics? {
        val better="s=${enc(q.title)}&a=${enc(q.artist)}&al=${enc(q.album)}&d=${q.seconds}"
        return when(source) {
            LyricsSource.UNISON -> unison.lookup(q.videoId,q.title,q.artist,q.seconds)
            LyricsSource.PAXSENIX -> {
                val metadata=readJson("https://itunes.apple.com/search?term=${enc(q.artist+" "+q.title)}&media=music&entity=song&limit=5")
                val id=metadata?.let { resolveAppleLyricsId(it,q) } ?: return null
                readBody("https://lyrics.paxsenix.org/apple-music/lyrics?id=$id&ttml=true&v=2",
                    "application/ttml+xml, application/xml, text/xml, text/plain, application/json")
                    ?.let { parsePaxsenixLyrics(it,q) }
            }
            LyricsSource.BETTER -> readJson("https://api.betterlyrics.org/getLyrics?$better")?.takeIf { it.optDouble("score",1.0)>=.8 }?.string("ttml")
                ?.let{rich(parseWordTtml(it,q.seconds*1000L),q,source)}
            LyricsSource.QQ -> readJson("https://api.betterlyrics.org/qq/getLyrics?$better")?.string("lyrics")
                ?.let{rich(parseQrc(it,q.seconds*1000L),q,source)}
            LyricsSource.KUGOU -> readJson("https://api.betterlyrics.org/kugou/getLyrics?$better")?.string("lyrics")
                ?.let{rich(parseEnhancedLrc(it,q.seconds*1000L),q,source)}
            LyricsSource.SIMPMUSIC -> {
                val path=q.videoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
                    ?: "search?q="+enc(q.title+" "+q.artist)+"&limit=5"
                readJson("https://api-lyrics.simpmusic.org/v1/$path")?.let { parseSimpLyrics(it,q) }
            }
            LyricsSource.LYRICSPLUS -> {
                val query="title=${enc(q.title)}&artist=${enc(q.artist)}&album=${enc(q.album)}&duration=${q.seconds}"
                // Mirrors are failover only. Respect authentication and rate-limit responses.
                for(host in mirrors) {
                    val doc=try { readJson("$host/v2/lyrics/get?$query") }
                        catch(cancel:CancellationException){throw cancel}
                        catch(_:AccessRestricted){return null}
                        catch(_:Exception){null}
                    if(doc!=null)return parseLyricsPlus(doc,q)
                }
                null
            }
        }
    }
    private class AccessRestricted:Exception()
    private suspend fun readJson(url:String):JSONObject?=
        readBody(url,"application/json")?.let(::JSONObject)

    private suspend fun readBody(url:String,accept:String):String?=withContext(Dispatchers.IO) {
        val c=URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=3500;c.readTimeout=4000
            c.setRequestProperty("Accept",accept)
            c.setRequestProperty("User-Agent","Vesper/0.1.0 (Android music player)")
            val status=c.responseCode
            if(status==401 || status==403 || status==429)throw AccessRestricted()
            if(status!=200)return@withContext null
            val raw=c.inputStream.bufferedReader().use{r->
                val b=CharArray(4096);val out=StringBuilder()
                while(true){coroutineContext.ensureActive();val n=r.read(b);if(n<0)break
                    if(out.length+n>768*1024)return@withContext null
                    out.append(b,0,n)
                };out.toString()
            }
            raw
        } finally { c.disconnect() }
    }
}
