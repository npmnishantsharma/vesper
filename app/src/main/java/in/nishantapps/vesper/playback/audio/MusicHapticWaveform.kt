package `in`.nishantapps.vesper.playback.audio

import kotlin.math.*

/** One short audio window, not just a detected beat. */
internal data class TactileFrame(val rms:Double,val bass:Double,val mid:Double,val treble:Double,val onset:Double)
internal data class TactileSlot(val onMs:Long,val amplitude:Int) {
    companion object { const val WINDOW_MS=20L }
}

/** Three-band envelope analysis with independent channel filters. No PCM is retained. */
internal class TactileAnalyzer(rate:Int,private val channels:Int,private val emit:(TactileFrame)->Unit) {
    private val window=(rate/50).coerceAtLeast(1)*channels
    private val low=DoubleArray(channels)
    private val upper=DoubleArray(channels)
    private val lowAlpha=1-exp(-2*PI*180/rate)
    private val upperAlpha=1-exp(-2*PI*2000/rate)
    private var index=0
    private var n=0
    private var power=0.0
    private var bass=0.0
    private var mid=0.0
    private var treble=0.0
    private var previous=0.0
    fun sample(input:Short) {
        val x=input/32768.0
        low[index]+=lowAlpha*(x-low[index])
        upper[index]+=upperAlpha*(x-upper[index])
        val l=low[index]
        val m=upper[index]-l
        val h=x-upper[index]
        power+=x*x; bass+=l*l; mid+=m*m; treble+=h*h
        index=(index+1)%channels
        if(++n<window)return
        val rms=sqrt(power/n)
        val onset=(rms-previous).coerceAtLeast(0.0)
        previous=previous*.65+rms*.35
        emit(TactileFrame(rms,sqrt(bass/n),sqrt(mid/n),sqrt(treble/n),onset))
        n=0;power=0.0;bass=0.0;mid=0.0;treble=0.0
    }
}

/** Map every audible window to tactile amplitude and texture. Long bass
 *  vibrations, shorter bright textures, and extra emphasis on sudden changes.
 *  Bounded duty cycle and amplitude; silence always becomes zero output. */
internal fun tactileSlot(frame:TactileFrame):TactileSlot {
    if(!frame.rms.isFinite() || frame.rms<.003)return TactileSlot(0,0)
    val total=(frame.bass+frame.mid+frame.treble).coerceAtLeast(1e-9)
    val low=(frame.bass/total).coerceIn(0.0,1.0)
    val bright=(frame.treble/total).coerceIn(0.0,1.0)
    val level=(frame.rms/.28).coerceIn(0.0,1.0).pow(.65)
    val attack=(frame.onset/.15).coerceIn(0.0,1.0)
    val strength=(12+57*level+12*attack+8*low).roundToInt().coerceIn(1,89)
    val duration=(8+8*low-3*bright+2*attack).roundToInt().coerceIn(5,16)
    return TactileSlot(duration.toLong(),strength)
}

/** Bounded mailbox between audio rendering and the main-thread vibrator.
 *  Old decoder bursts are discarded, never replayed long after the sound. */
internal class TactileMailbox(private val capacity:Int=20) {
    private data class Entry(val time:Long,val slot:TactileSlot)
    private val frames=ArrayDeque<Entry>()
    @Volatile var enabled=false
        private set
    @Synchronized fun setEnabled(value:Boolean) {
        if(enabled!=value){enabled=value;frames.clear()}
    }
    @Synchronized fun offer(frame:TactileFrame,time:Long) {
        if(!enabled)return
        if(frames.size>=capacity)frames.removeFirst()
        frames.addLast(Entry(time,tactileSlot(frame)))
    }
    @Synchronized fun take(now:Long,count:Int=4):List<TactileSlot> {
        while(frames.isNotEmpty() && now-frames.first().time>350L)frames.removeFirst()
        return List(minOf(count,frames.size)){frames.removeFirst().slot}
    }
    @Synchronized fun clear(){frames.clear()}
}

internal data class TactileWaveform(val timings:LongArray,val amplitudes:IntArray)
internal fun tactileWaveform(slots:List<TactileSlot>,amplitudeControl:Boolean):TactileWaveform {
    val times=LongArray(slots.size*2)
    val amplitudes=IntArray(times.size)
    slots.forEachIndexed { i,slot ->
        val on=if(amplitudeControl)slot.onMs else minOf(slot.onMs,6L)
        times[i*2]=on
        times[i*2+1]=TactileSlot.WINDOW_MS-on
        amplitudes[i*2]=if(on==0L)0 else if(amplitudeControl)slot.amplitude else -1
    }
    return TactileWaveform(times,amplitudes)
}
