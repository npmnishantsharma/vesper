package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest

/** Explicitly saved, authorized lyrics only. Account-scoped, private and bounded. */
internal object OfflineLyricsCodec {
    private fun line(l:WordLyricLine,depth:Int):JSONObject=JSONObject()
        .put("start",l.cue.startOffsetMs).put("duration",l.cue.durationMs).put("text",l.cue.text)
        .put("translation",l.translation).put("romanization",l.romanization)
        .put("words",JSONArray().apply { l.words.take(500).forEach{w->put(JSONArray(listOf(w.from,w.to,w.startMs,w.endMs))) } })
        .put("background",JSONArray().apply { if(depth==0)l.background.take(12).forEach{put(line(it,1))} })
    fun encode(l:RichLyrics):String=JSONObject().put("provider",l.provider.name).put("video",l.videoId)
        .put("contributor",l.contributor).put("contributorId",l.contributorId).put("upstream",l.upstream)
        .put("lines",JSONArray().apply{l.lines.take(2000).forEach{put(line(it,0))}}).toString()
    fun decode(raw:String,seconds:Int):RichLyrics?=runCatching {
        if(raw.length>1024*1024 || seconds !in 1..3600)return null
        val doc=JSONObject(raw)
        fun JSONObject.optional(k:String)=optString(k).takeIf{it.isNotBlank() && it!="null"}?.take(2000)
        fun decodeLine(o:JSONObject,depth:Int):WordLyricLine? {
            val start=o.optLong("start",-1);val d=o.optLong("duration",-1)
            val text=o.optString("text")
            if(start<0 || d<0 || start>seconds*1000L+5000 || d>seconds*1000L+5000-start ||
                text.isBlank() || text.length>4000)return null
            val a=o.optJSONArray("words")
            val words=(0 until minOf(a?.length() ?: 0,500)).mapNotNull{i->
                val w=a?.optJSONArray(i) ?: return@mapNotNull null
                val f=w.optInt(0,-1);val t=w.optInt(1,-1)
                val b=w.optLong(2,-1);val e=w.optLong(3,-1)
                if(f<0 || t<=f || t>text.length || b<0 || e<=b || b<start-50 || e>start+d+50)null
                else TimedWord(f,t,b,e)
            }
            val bg=o.optJSONArray("background")
            val background=if(depth==0)(0 until minOf(bg?.length() ?: 0,12)).mapNotNull{bg?.optJSONObject(it)?.let{v->decodeLine(v,1)}} else emptyList()
            return WordLyricLine(YouTubeTranscriptCue(start,d,text),words,o.optional("translation"),o.optional("romanization"),background)
        }
        val a=doc.getJSONArray("lines")
        val lines=(0 until minOf(a.length(),2000)).mapNotNull{a.optJSONObject(it)?.let{v->decodeLine(v,0)}}.sortedBy{it.cue.startOffsetMs}
        if(lines.isEmpty())return null
        RichLyrics(lines,doc.optString("video"),doc.optString("contributor"),doc.optString("contributorId"),
            LyricsSource.valueOf(doc.getString("provider")),doc.optional("upstream"))
    }.getOrNull()
}
internal class OfflineLyrics(private val directory:File) {
    private fun file(key:LyricLineKey):File {
        val hash=MessageDigest.getInstance("SHA-256").digest("${key.scope}|${key.trackId}|${key.seconds}".toByteArray())
            .joinToString(""){"%02x".format(it)}
        return File(directory,"$hash.json")
    }
    @Synchronized fun read(key:LyricLineKey):RichLyrics?=runCatching{
        val f=file(key)
        if(!f.isFile || f.length()>1024*1024)return null
        OfflineLyricsCodec.decode(f.readText(),key.seconds)?.also{f.setLastModified(System.currentTimeMillis())}
    }.getOrNull()
    @Synchronized fun save(key:LyricLineKey,value:RichLyrics):Boolean=runCatching{
        val text=OfflineLyricsCodec.encode(value)
        if(text.toByteArray().size>1024*1024 || OfflineLyricsCodec.decode(text,key.seconds)==null)return false
        if(!directory.isDirectory && !directory.mkdirs())return false
        val f=android.util.AtomicFile(file(key));val out=f.startWrite()
        try {out.write(text.toByteArray());f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}
        directory.listFiles()?.filter{it.name.endsWith(".json")}?.sortedByDescending{it.lastModified()}?.drop(32)?.forEach{it.delete()}
        true
    }.getOrDefault(false)
    @Synchronized fun remove(key:LyricLineKey){file(key).delete()}
}
