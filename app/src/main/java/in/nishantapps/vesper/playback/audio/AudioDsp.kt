package `in`.nishantapps.vesper.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal val eqFrequencies=listOf(60,250,1000,4000,12000)
private fun dbGain(db:Double)=10.0.pow(db/20.0)

/** -100 is left only, +100 is right only. Center preserves both original levels.
 * Mono and multichannel layouts are left intact rather than assuming speaker mapping. */
internal fun stereoGains(balance:Int):Pair<Double,Double> {
    val pan=balance.coerceIn(-100,100)/100.0
    return (1.0-max(0.0,pan)) to (1.0-max(0.0,-pan))
}

/** Interpolates channel gains over 15 ms, avoiding abrupt jumps while dragging. */
internal class StereoBalance(private val sampleRate:Int,initial:Int) {
    private var target=stereoGains(initial)
    private var left=target.first
    private var right=target.second
    private var leftStep=0.0
    private var rightStep=0.0
    private var remaining=0
    fun set(value:Int) {
        val next=stereoGains(value)
        if(next==target)return
        target=next
        remaining=(sampleRate*.015).toInt().coerceAtLeast(1)
        leftStep=(target.first-left)/remaining
        rightStep=(target.second-right)/remaining
    }
    fun gain(channel:Int):Double {
        if(channel==0 && remaining>0) {
            left+=leftStep;right+=rightStep
            if(--remaining==0) {left=target.first;right=target.second}
        }
        return if(channel==0)left.coerceIn(0.0,1.0) else right.coerceIn(0.0,1.0)
    }
}

/** Stable peaking filters with per-channel state. Positive bands are relative to
 *  compensating headroom; output is limited and never intentionally amplified above full scale. */
internal class PcmToneEngine(private val sampleRate:Int,private val channels:Int,preferences:AudioPreferences) {
    private class Filter(frequency:Int,db:Int,rate:Int) {
        private val a=dbGain(db/2.0)
        private val w=2*PI*frequency.coerceAtMost((rate*.45).toInt())/rate
        private val alpha=sin(w)/(2*1.0)
        private val a0=1+alpha/a
        private val b0=(1+alpha*a)/a0
        private val b1=-2*cos(w)/a0
        private val b2=(1-alpha*a)/a0
        private val a1=b1
        private val a2=(1-alpha/a)/a0
        private var z1=0.0
        private var z2=0.0
        fun next(x:Double):Double {
            val y=b0*x+z1
            z1=b1*x-a1*y+z2
            z2=b2*x-a2*y
            return y
        }
    }
    private val activeBands=preferences.bands.map{it.coerceIn(-6,6)}
    private val enabled=preferences.equalizer && activeBands.any{it!=0}
    private val leveling=preferences.normalization
    private val filters=Array(channels) {
        if(enabled)eqFrequencies.zip(activeBands).filter{it.second!=0}.map { (f,g)->Filter(f,g,sampleRate) }
        else emptyList()
    }
    private val headroom=if(enabled)dbGain(-activeBands.sumOf{max(0,it)}.toDouble()) else 1.0
    private var power=0.0
    private var gain=1.0
    private val rmsAlpha=1-exp(-1.0/(sampleRate*channels*.40))
    private val attack=1-exp(-1.0/(sampleRate*channels*.12))
    private val release=1-exp(-1.0/(sampleRate*channels*2.0))
    private var channel=0
    private val stereo=if(channels==2)StereoBalance(sampleRate,preferences.balance) else null
    fun setBalance(value:Int) { stereo?.set(value) }
    fun sample(input:Short):Short {
        if(!enabled && !leveling && stereo==null)return input
        val balanceGain=stereo?.gain(channel) ?: 1.0
        if(!enabled && !leveling) {
            channel=(channel+1)%channels
            return (input*balanceGain).roundToInt().toShort()
        }
        var x=input.toDouble()/32768.0
        if(leveling) {
            power+=(x*x-power)*rmsAlpha
            // Downward leveling only: no quiet-passage boost, maximum attenuation 12 dB.
            val target=(.18/sqrt(power.coerceAtLeast(1e-12))).coerceIn(.2511886,1.0)
            gain+=(target-gain)*(if(target<gain)attack else release)
            x*=gain
        }
        if(enabled) {
            x*=headroom
            filters[channel].forEach { x=it.next(x) }
        }
        channel=(channel+1)%channels
        return (x*balanceGain*32768.0).roundToInt().coerceIn(-32768,32767).toShort()
    }
}

@UnstableApi
internal class ToneProcessor(initial:AudioPreferences):BaseAudioProcessor() {
    @Volatile var preferences=initial
    private var applied:AudioPreferences?=null
    private var engine:PcmToneEngine?=null
    private var scratch=ByteBuffer.allocate(0)
    override fun onConfigure(inputAudioFormat:AudioProcessor.AudioFormat):AudioProcessor.AudioFormat =
        if(inputAudioFormat.encoding==C.ENCODING_PCM_16BIT)inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    override fun onFlush() { engine=null;applied=null }
    override fun onReset() { onFlush();scratch=ByteBuffer.allocate(0) }
    override fun queueInput(inputBuffer:ByteBuffer) {
        val count=inputBuffer.remaining()
        if(count==0)return
        if(scratch.capacity()<count)scratch=ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder())
        else scratch.clear()
        scratch.put(inputBuffer).flip()
        val output=replaceOutputBuffer(count).order(ByteOrder.nativeOrder())
        val config=preferences
        // Moving the balance slider must not reset the EQ filters or loudness envelope.
        val toneConfig=config.copy(balance=0,quality=QualityPreference.HIGH,skipSilence=false,musicHaptics=false)
        if(applied!=toneConfig || engine==null) {
            engine=PcmToneEngine(inputAudioFormat.sampleRate,inputAudioFormat.channelCount,config)
            applied=toneConfig
        }
        val dsp=checkNotNull(engine)
        dsp.setBalance(config.balance)
        while(scratch.remaining()>=2)output.putShort(dsp.sample(scratch.short))
        if(scratch.hasRemaining())output.put(scratch.get())
        output.flip()
    }
}
