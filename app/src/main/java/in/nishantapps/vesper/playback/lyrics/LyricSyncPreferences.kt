package `in`.nishantapps.vesper.playback.lyrics

import android.content.Context
import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.roundToLong

internal enum class LyricSyncMode(val label:String,val description:String) {
    AUTO("Automatic","Use original timing, then lightweight timing. Try AI only with an installed model on capable devices."),
    LIGHT("Lightweight","Estimate missing word timings. No speech recognition or model needed."),
    AI("AI-assisted · experimental","Refine line-level English lyrics using on-device speech recognition when safe."),
    ORIGINAL("Original only","Use provider-supplied timing without estimating words.")
}
internal fun lyricSyncMode(context:Context)=runCatching {
    LyricSyncMode.valueOf(context.getSharedPreferences("lyric_sync",0).getString("mode","AUTO")!!)
}.getOrDefault(LyricSyncMode.AUTO)
internal fun saveLyricSyncMode(context:Context,mode:LyricSyncMode) {
    context.getSharedPreferences("lyric_sync",0).edit().putString("mode",mode.name).apply()
}

/** Preserve UTF-16 offsets including combining marks and scripts without spaces. */
internal fun lyricWordRanges(text:String):List<IntRange> {
    if(text.length>4000)return emptyList()
    val iterator=BreakIterator.getWordInstance(Locale.ROOT)
    iterator.setText(text)
    val result=mutableListOf<IntRange>()
    var from=iterator.first()
    var to=iterator.next()
    while(to!=BreakIterator.DONE && result.size<500) {
        if(text.substring(from,to).any{it.isLetterOrDigit()})result+=from until to
        from=to;to=iterator.next()
    }
    return result
}

/** Approximate only within provider time bounds. Long lines/gaps are not
 * stretched to fill an entire instrumental section. No invented plain-line timing. */
internal fun estimateWordTiming(cue:YouTubeTranscriptCue):List<TimedWord> {
    if(cue.durationMs !in 1..7200000L || cue.startOffsetMs !in 0..7200000L || isInstrumentalLyric(cue.text))return emptyList()
    val ranges=lyricWordRanges(cue.text)
    if(ranges.size<2 || cue.durationMs<ranges.size*40L)return emptyList()
    val duration=minOf(cue.durationMs, ranges.size*1200L+500L)
    val weights=ranges.map { r ->
        val word=cue.text.substring(r.first,r.last+1)
        val letters=word.codePointCount(0,word.length)
        val next=cue.text.getOrNull(r.last+1)
        (1.0+kotlin.math.sqrt(letters.toDouble())+if(next in listOf(',',';','!','?','.',':')) .65 else 0.0)
    }
    val total=weights.sum()
    var used=0.0
    var previous=cue.startOffsetMs
    return ranges.mapIndexed { i,r ->
        used+=weights[i]
        val end=if(i==ranges.lastIndex)cue.startOffsetMs+duration
            else (cue.startOffsetMs+ (duration*used/total).roundToLong())
                .coerceIn(previous+1,cue.startOffsetMs+duration-(ranges.lastIndex-i))
        TimedWord(r.first,r.last+1,previous,end).also { previous=end }
    }
}
internal fun estimatedLyrics(original:RichLyrics?,fallback:List<YouTubeTranscriptCue>,credit:String):RichLyrics? {
    val base=original?.lines ?: fallback.map { WordLyricLine(it,emptyList()) }
    if(base.isEmpty())return null
    if(original?.hasWordTiming==true)return original
    val lines=base.take(2000).map { it.copy(words=estimateWordTiming(it.cue)) }
    if(lines.none{it.words.size>=2})return original
    return if(original!=null)original.copy(lines=lines,timingNote="Estimated word timing")
    else RichLyrics(lines,"","","",creditOverride=credit,timingNote="Estimated word timing")
}
