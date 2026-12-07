package `in`.nishantapps.vesper.playback.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.VibrationAttributes
import android.provider.Settings
import kotlin.math.roundToInt

/** The PCM observer emits one event per bass transient. These are approximate
 *  decoded-audio events, not timestamps from the Bluetooth speaker. */
internal data class MusicBeat(val atMs:Long,val strength:Float)
internal data class HapticPulse(val durationMs:Long,val amplitude:Int)

internal class BeatHapticGate {
    private var lastSeen:MusicBeat?=null
    private var lastPulse:Long?=null
    fun reset(current:MusicBeat?) { lastSeen=current;lastPulse=null }
    fun accept(beat:MusicBeat?,now:Long):HapticPulse? {
        if(beat==null || beat==lastSeen)return null
        lastSeen=beat
        if(now-beat.atMs !in 0L..100L || !beat.strength.isFinite() || beat.strength<.42f)return null
        if(lastPulse?.let { now-it<220L }==true)return null
        lastPulse=now
        val s=beat.strength.coerceIn(0f,1f)
        return HapticPulse((10+8*s).roundToInt().toLong(),(28+58*s).roundToInt())
    }
}

/** Main-thread visibility signal. No vibration while Vesper is in the background. */
internal object HapticsVisibility {
    var foreground=false
        private set
    var changed:(()->Unit)?=null
    fun setForeground(value:Boolean) {
        if(foreground==value)return
        foreground=value
        changed?.invoke()
    }
}

internal fun musicVibrator(context:Context):Vibrator?=runCatching {
    if(Build.VERSION.SDK_INT>=31)context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
}.getOrNull()?.takeIf { it.hasVibrator() }

/** No microphone, recording, or additional audio stream. The handler runs only
 *  during enabled foreground playback and never invokes vibrator APIs on the decoder thread. */
internal class MusicHapticsController(
    private val context:Context,private val beat:()->MusicBeat?,private val isPlaying:()->Boolean
):AutoCloseable {
    private val vibrator=musicVibrator(context)
    private val handler=Handler(Looper.getMainLooper())
    private val gate=BeatHapticGate()
    private var enabled=false
    private var running=false
    private var vibrating=false
    private val tick=object:Runnable {
        override fun run() {
            if(!eligible()) { stop();return }
            gate.accept(beat(),SystemClock.elapsedRealtime())?.let { pulse ->
                if(systemHapticsEnabled()) {
                    runCatching {
                        val v=checkNotNull(vibrator)
                        val effect=VibrationEffect.createOneShot(pulse.durationMs,
                            if(v.hasAmplitudeControl())pulse.amplitude else VibrationEffect.DEFAULT_AMPLITUDE)
                        if(Build.VERSION.SDK_INT>=33) {
                            v.vibrate(effect,VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build())
                        } else {
                            @Suppress("DEPRECATION")
                            v.vibrate(effect,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                        }
                        vibrating=true
                    }
                }
            }
            handler.postDelayed(this,32L)
        }
    }
    init { HapticsVisibility.changed={refresh()} }
    private fun systemHapticsEnabled()=runCatching {
        Settings.System.getInt(context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,1)!=0
    }.getOrDefault(false)
    private fun eligible()=enabled && vibrator!=null && HapticsVisibility.foreground && isPlaying()
    fun setEnabled(value:Boolean) { enabled=value;refresh() }
    fun refresh() {
        if(!eligible()) { stop();return }
        if(running)return
        gate.reset(beat())
        running=true
        handler.post(tick)
    }
    fun reset() { stop();refresh() }
    private fun stop() {
        handler.removeCallbacks(tick)
        running=false
        gate.reset(beat())
        if(vibrating)runCatching { vibrator?.cancel() }
        vibrating=false
    }
    override fun close() { enabled=false;stop();HapticsVisibility.changed=null }
}
