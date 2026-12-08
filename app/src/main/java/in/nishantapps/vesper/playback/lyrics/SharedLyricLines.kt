package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue

/** A small process-local cache of successful timed results. Scope the data to
 * the account revision and track identity; never persist lyrics or credentials. */
internal data class LyricLineKey(val scope:String,val trackId:String,val seconds:Int)
internal data class LyricLines(val cues:List<YouTubeTranscriptCue>,val source:String,val priority:Int)
internal object SharedLyricLines {
    private data class Entry(val result:LyricLines,val saved:Long)
    private val cache=object:LinkedHashMap<LyricLineKey,Entry>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<LyricLineKey,Entry>?)=size>12
    }
    @Synchronized fun get(key:LyricLineKey):LyricLines? {
        val found=cache[key] ?: return null
        if(System.currentTimeMillis()-found.saved>=15*60_000L){cache.remove(key);return null}
        return found.result
    }
    @Synchronized fun put(key:LyricLineKey,result:LyricLines) {
        if(result.cues.isEmpty())return
        val previous=get(key)
        if(previous!=null && previous.priority>result.priority)return
        cache[key]=Entry(result,System.currentTimeMillis())
    }
}

internal fun richLyricLines(result:RichLyrics):LyricLines =
    LyricLines(result.cues,result.provider.label+(result.upstream?.let{" · "+it} ?: ""),
        if(result.hasWordTiming)40+result.granularity() else 20)

internal fun lyricDurationSeconds(duration:Long,metadataSeconds:Int=0):Int =
    if(duration in 1000L..3600000L)((duration+500L)/1000L).toInt() else metadataSeconds
