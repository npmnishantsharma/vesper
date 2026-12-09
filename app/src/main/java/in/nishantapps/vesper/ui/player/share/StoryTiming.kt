package `in`.nishantapps.vesper.ui.player.share

import kotlin.math.min

/** LRC provides starts, not ends. Bound the final and unusually sparse lines. */
internal fun activeStoryCue(cues:List<ClipCue>,position:Long):Int {
    val index=cues.indexOfLast { it.ms<=position }
    if(index<0)return -1
    val end=min(cues.getOrNull(index+1)?.ms ?: Long.MAX_VALUE,cues[index].ms+12_000)
    return if(position<end)index else -1
}

internal fun storyLyricOpacity(elapsed:Long,duration:Long,position:Long,start:Long,next:Long?,mode:ClipMode):Float {
    if(mode==ClipMode.PLAYER || position<start)return 0f
    val end=min(next ?: Long.MAX_VALUE,start+12_000)
    if(position>=end)return 0f
    val line=min((position-start)/220f,(end-position)/220f).coerceIn(0f,1f)
    if(mode!=ClipMode.BOTH)return line
    val hold=min(1500L,duration/5)
    val edge=min((elapsed-hold)/350f,(duration-hold-elapsed)/350f).coerceIn(0f,1f)
    return line*edge
}
