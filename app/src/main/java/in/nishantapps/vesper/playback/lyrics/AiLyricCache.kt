package `in`.nishantapps.vesper.playback.lyrics

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Store timings only, keyed by model, account, track and exact source text/times.
 * Never persist PCM or the recognizer's transcript. */
internal object AiLyricCache {
    private fun file(context:Context,request:LyricAiRequest):File {
        val hash=MessageDigest.getInstance("SHA-256")
        fun add(value:String) {hash.update(value.toByteArray(Charsets.UTF_8));hash.update(0.toByte())}
        add("zipformer-en20m-alignment-v1");add(request.scope);add(request.trackId)
        request.lyrics.lines.forEach { add(it.cue.text);add(it.cue.startOffsetMs.toString());add(it.cue.durationMs.toString()) }
        val key=hash.digest().joinToString(""){"%02x".format(it)}
        return File(File(context.noBackupFilesDir,"lyric-ai-cache").apply{mkdirs()},key+".json")
    }
    fun read(context:Context,request:LyricAiRequest):Map<Int,List<TimedWord>> = runCatching {
        val path=file(context,request)
        if(!path.isFile || path.length()>512*1024)return emptyMap()
        val root=JSONObject(path.readText())
        val output=mutableMapOf<Int,List<TimedWord>>()
        root.keys().forEach{key->
            val index=key.toIntOrNull() ?: return@forEach
            val line=request.lyrics.lines.getOrNull(index) ?: return@forEach
            val values=root.optJSONArray(key) ?: return@forEach
            if(values.length()!=line.words.size*2 || line.words.size<2)return@forEach
            val words=line.words.mapIndexed { i,w->w.copy(startMs=values.optLong(i*2,-1),endMs=values.optLong(i*2+1,-1)) }
            val start=line.cue.startOffsetMs;val end=start+line.cue.durationMs
            if(words.all{it.startMs>=start && it.endMs>it.startMs && it.endMs<=end} &&
                words.zipWithNext().all{(a,b)->a.endMs<=b.startMs})output[index]=words
        }
        path.setLastModified(System.currentTimeMillis())
        output
    }.getOrDefault(emptyMap())
    fun write(context:Context,request:LyricAiRequest,lines:Map<Int,List<TimedWord>>) {
        runCatching {
            val path=file(context,request)
            val root=JSONObject()
            lines.entries.take(2000).forEach{(i,words)->root.put(i.toString(),JSONArray().apply {
                words.forEach{put(it.startMs);put(it.endMs)}
            })}
            val bytes=root.toString().toByteArray(Charsets.UTF_8)
            if(bytes.size>512*1024)return
            val atomic=AtomicFile(path)
            val out=atomic.startWrite()
            try {out.write(bytes);atomic.finishWrite(out)}
            catch(e:Exception){atomic.failWrite(out);throw e}
            path.parentFile?.listFiles()?.filter{it.extension=="json"}?.sortedByDescending{it.lastModified()}
                ?.drop(32)?.forEach{it.delete()}
        }
    }
}
