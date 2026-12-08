package `in`.nishantapps.vesper.playback.lyrics

import java.util.Locale
import kotlin.math.abs

internal data class HeardWord(val text:String,val start:Long)
internal fun englishLyricText(lines:List<WordLyricLine>):Boolean {
    val letters=lines.take(30).joinToString(" "){it.cue.text}.filter{it.isLetter()}
    return letters.isNotEmpty() && letters.count{it in 'a'..'z'||it in 'A'..'Z'}>=letters.length*.95
}
private fun normalizeWord(s:String)=s.lowercase(Locale.ROOT).filter{it in 'a'..'z'||it in '0'..'9'}

/** Zipformer's sentencepiece tokens have a leading word-boundary marker.
 * Don't commit the final partial word; never surface recognized text. */
internal fun completeHeardWords(tokens:Array<String>,times:FloatArray,originMs:Long):List<HeardWord> {
    val out=mutableListOf<HeardWord>()
    val word=StringBuilder()
    var start=0L
    for(i in 0 until minOf(tokens.size,times.size,4096)) {
        val t=tokens[i]
        val time=times[i]
        if(!time.isFinite() || time<0 || time>90f || t.startsWith("<"))continue
        if(t.startsWith("▁")) {
            if(word.isNotBlank())out+=HeardWord(normalizeWord(word.toString()),start)
            word.clear();start=originMs+(time*1000).toLong()
            word.append(t.removePrefix("▁"))
        } else if(word.isNotEmpty())word.append(t)
    }
    return out.filter{it.text.isNotBlank()}
}

/** Conservative alignment: adjacent matching words within the same known
 * line and nearby estimated position. No fuzzy jumps across repeated choruses. */
internal fun refineLyricLine(line:WordLyricLine,heard:List<HeardWord>):List<TimedWord>? {
    val words=line.words
    if(words.size<2 || words.size>100)return null
    val end=line.cue.startOffsetMs+line.cue.durationMs
    val start=line.cue.startOffsetMs
    val target=words.map { normalizeWord(line.cue.text.substring(it.from,it.to)) }
    val anchors=mutableMapOf<Int,Long>()
    for(i in 0 until heard.lastIndex) {
        val a=heard[i];val b=heard[i+1]
        if(a.start !in start until end || b.start !in start until end || b.start<=a.start)continue
        val matches=(0 until target.lastIndex).filter { j ->
            target[j]==a.text && target[j+1]==b.text &&
                abs(a.start-words[j].startMs)<=1500 && abs(b.start-words[j+1].startMs)<=1500
        }
        if(matches.size==1) {
            val j=matches.single()
            anchors[j]=a.start;anchors[j+1]=b.start
        }
    }
    if(anchors.size<2)return null
    // Interpolate unrecognized words between anchors, retaining all text and
    // the provider's line window. Reject implausible or nonmonotonic results.
    val starts=words.map{it.startMs}.toMutableList()
    for((j,ms) in anchors)starts[j]=ms
    for(j in starts.indices)if(j !in anchors) {
        val before=anchors.keys.filter{it<j}.maxOrNull()
        val after=anchors.keys.filter{it>j}.minOrNull()
        if(before!=null && after!=null)starts[j]=starts[before]+
            (starts[after]-starts[before])*(j-before)/(after-before)
    }
    val lastEnd=maxOf(words.last().endMs,starts.last()+50).coerceAtMost(end)
    if(starts.first()<start || starts.last()>=lastEnd ||
        starts.zipWithNext().any{(a,b)->b-a<40})return null
    return words.mapIndexed { i,w -> w.copy(startMs=starts[i],endMs=starts.getOrNull(i+1)?:lastEnd) }
}
