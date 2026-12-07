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
    private val context:Context,private val mailbox:TactileMailbox,private val isPlaying:()->Boolean
):AutoCloseable {
    private val vibrator=musicVibrator(context)
    private val handler=Handler(Looper.getMainLooper())
    private var enabled=false
    private var running=false
    private var vibrating=false
    private val tick=object:Runnable {
        override fun run() {
            if(!eligible()) { stop();return }
            val slots=mailbox.take(SystemClock.elapsedRealtime())
            if(slots.any { it.amplitude>0 } && systemHapticsEnabled()) {
                runCatching {
                    val v=checkNotNull(vibrator)
                    val waveform=tactileWaveform(slots,v.hasAmplitudeControl())
                    val effect=VibrationEffect.createWaveform(waveform.timings,waveform.amplitudes,-1)
                    if(Build.VERSION.SDK_INT>=33) {
                        v.vibrate(effect,VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build())
                    } else {
                        @Suppress("DEPRECATION")
                        v.vibrate(effect,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    }
                    vibrating=true
                }
            } else if(vibrating) {
                runCatching { vibrator?.cancel() }
                vibrating=false
            }
            handler.postDelayed(this,80L)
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
        mailbox.setEnabled(true)
        running=true
        handler.post(tick)
    }
    fun reset() { stop();refresh() }
    private fun stop() {
        handler.removeCallbacks(tick)
        running=false
        mailbox.setEnabled(false)
        mailbox.clear()
        if(vibrating)runCatching { vibrator?.cancel() }
        vibrating=false
    }
    override fun close() { enabled=false;stop();HapticsVisibility.changed=null }
}
