package `in`.nishantapps.vesper.playback.audio

import kotlin.math.*

/** Relative, gated RMS leveling. This is not an ITU-R BS.1770 LUFS meter.
 * No look-ahead, microphone, external service or positive gain. */
internal enum class LevelingTarget(val label:String,val dbfs:Double) {
    GENTLE("Gentle",-14.0), BALANCED("Balanced",-18.0), QUIET("Quiet",-22.0)
}
internal class LoudnessLeveler(sampleRate:Int,private val channels:Int,target:LevelingTarget) {
    private val rate=sampleRate.coerceAtLeast(1)
    private val targetPower=10.0.pow(target.dbfs/10)
    private val blockSamples=(rate.toLong()*channels/5).coerceAtLeast(channels.toLong())
    private var samples=0L
    private var blockPower=0.0
    private var reference=0.0
    private var accepted=0
    private var desired=1.0
    private var applied=1.0
    private var channel=0
    private val attack=1-exp(-1.0/(rate*.45))
    private val release=1-exp(-1.0/(rate*4.0))
    /** A new item may be much quieter than the last. Reset the measurement, not
     * the audible gain, so gapless boundaries do not inherit the previous reference. */
    fun resetMeasurement() {
        samples=0;blockPower=0.0;reference=0.0;accepted=0
        desired=1.0
    }
    /** One gain shared by all channels, updated only after a full frame. */
    fun gainForSample(x:Double):Double {
        val current=applied
        blockPower+=x*x;samples++
        channel++
        if(channel==channels) {
            channel=0
            if(samples>=blockSamples) {
                val power=blockPower/samples
                // Ignore silence and substantially quieter passages rather than turning them up.
                if(power>=1e-5 && (accepted==0 || power>=reference*.0630957)) {
                    reference=if(accepted==0)power else reference+(power-reference)*
                        (if(accepted<5).35 else if(power>reference).10 else .025)
                    accepted++
                    desired=sqrt(targetPower/reference.coerceAtLeast(1e-12)).coerceIn(.12589254,1.0)
                }
                samples=0;blockPower=0.0
            }
            applied+=(desired-applied)*(if(desired<applied)attack else release)
        }
        return current
    }
}

/** Linked sample-peak protection after EQ and pan; no buffering or true-peak claim.
 * Instant reduction for a peak, gentle release across subsequent frames. */
internal class LinkedPeakGuard(sampleRate:Int) {
    private val ceiling=10.0.pow(-1.0/20)
    private val release=1-exp(-1.0/(sampleRate.coerceAtLeast(1)*.08))
    private var gain=1.0
    fun gainForPeak(peak:Double):Double {
        val required=if(peak>ceiling)ceiling/peak else 1.0
        gain=if(required<gain)required else min(required,gain+(1-gain)*release)
        return gain
    }
}
