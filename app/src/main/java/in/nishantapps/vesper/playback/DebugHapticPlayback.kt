package `in`.nishantapps.vesper.playback

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Temporary debug-only test track. No network, persistence or lyric text required. */
internal object DebugHapticTracks {
    private val mutable = MutableStateFlow<ImportedHapticTrack?>(null)
    val track = mutable.asStateFlow()
    fun set(value: ImportedHapticTrack?) { mutable.value = value }
}

internal data class ImportedHapticTrack(val mediaId: String, val title: String,
    val durationMs: Long, val eventCount: Int, val intensity: FloatArray, val sharpness: FloatArray) {
    // Calculated once, off the playback thread during JSON import.
    val binary = HapticWaveforms.binary(intensity,sharpness)
    fun index(position: Long): Int = (position.coerceIn(0L, durationMs) / 10L).toInt()
    fun amplitudeAt(position: Long): Float = if (position < 0 || position >= durationMs) 0f else intensity[index(position)]
    fun sharpnessAt(position: Long): Float = if (position < 0 || position >= durationMs) 0f else sharpness[index(position)]
}

internal object HapticJson {
    private data class Point(val offset: Long, val intensity: Float, val sharpness: Float)
    private fun JSONObject.unit(key: String): Float {
        val n = getDouble(key)
        require(n.isFinite() && n in 0.0..1.0) { "$key must be between 0 and 1" }
        return n.toFloat()
    }
    fun parse(raw: String, mediaId: String): ImportedHapticTrack {
        val root = JSONObject(raw)
        require(root.getInt("schemaVersion") == 1) { "Unsupported HapticTune schema" }
        val duration = root.getLong("durationMs")
        require(duration in 1L..3_600_000L) { "Invalid track duration (maximum 60 minutes)" }
        val events = root.getJSONArray("events")
        require(events.length() in 1..50_000) { "Invalid event count" }
        val intensity = FloatArray((duration / 10 + 1).toInt())
        val sharpness = FloatArray(intensity.size)
        val ids = HashSet<Int>()
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            require(ids.add(event.getInt("id"))) { "Duplicate event ID" }
            val start = event.getLong("startMs")
            val length = event.getLong("durationMs")
            require(start >= 0 && start < duration && length in 1L..(duration-start)) { "Event outside track" }
            val points = when (event.getString("type")) {
                "transient" -> listOf(Point(0,event.unit("intensity"),event.unit("sharpness")),
                    Point(length,event.unit("intensity"),event.unit("sharpness")))
                "continuous" -> {
                    val envelope = event.getJSONArray("envelope")
                    require(envelope.length() in 2..10_000) { "Invalid envelope" }
                    List(envelope.length()) { j ->
                        val p = envelope.getJSONObject(j)
                        Point(p.getLong("offsetMs"),p.unit("intensity"),p.unit("sharpness"))
                    }.also { p ->
                        require(p.first().offset == 0L && p.last().offset == length &&
                            p.zipWithNext().all { (a,b) -> b.offset > a.offset }) { "Invalid envelope timing" }
                    }
                }
                else -> error("Unknown event type")
            }
            var segment = 0
            // Sample the center of each 10 ms interval, preserving even sub-frame transients.
            for (frame in (start/10).toInt()..((start+length-1)/10).toInt()) {
                val offset = (frame*10L+5-start).coerceIn(0,length)
                while (segment+1 < points.lastIndex && offset > points[segment+1].offset) segment++
                val a = points[segment]; val b = points[segment+1]
                val fraction = ((offset-a.offset).toFloat()/(b.offset-a.offset)).coerceIn(0f,1f)
                val v = a.intensity+(b.intensity-a.intensity)*fraction
                if (v > intensity[frame]) {
                    intensity[frame] = v
                    sharpness[frame] = a.sharpness+(b.sharpness-a.sharpness)*fraction
                }
            }
        }
        return ImportedHapticTrack(mediaId,root.optString("title","HapticTune track").take(100),
            duration,events.length(),intensity,sharpness)
    }
}

internal const val HAPTIC_STRENGTH = 0.65f

/** Pure waveform planning, shared with unit tests. The binary fallback is anchored
 * to the song's sample grid so changing scheduling windows cannot reset its rhythm. */
internal object HapticWaveforms {
    private const val BINARY_ON = 255
    data class Waveform(val times:LongArray,val amplitudes:IntArray) {
        val duration:Long get()=times.sum()
    }

    fun binary(intensity:FloatArray,sharpness:FloatArray): BooleanArray {
        val output=BooleanArray(intensity.size)
        var start=0
        while(start<intensity.size) {
            if(intensity[start]<=0f) { start++; continue }
            var end=start+1
            while(end<intensity.size && intensity[end]>0f)end++
            var at=start
            var carry=0f
            while(at<end) {
                // 80–120 ms texture cycles; stronger notes have a higher duty cycle.
                val texture=sharpness[at].coerceIn(0f,1f)
                val period=(12f-4f*texture).roundToInt().coerceIn(8,12)
                val count=minOf(period,end-at)
                var budget=carry
                var peak=0f
                for(i in at until at+count) {
                    budget+=intensity[i].coerceIn(0f,1f)*HAPTIC_STRENGTH
                    peak=maxOf(peak,intensity[i])
                }
                var on=budget.roundToInt().coerceIn(0,count)
                // Keep audible-sized short accents; don't turn every tiny sample into a buzz.
                if(at==start && end-start<=6 && peak>=.15f)
                    on=maxOf(on,minOf(2,count))
                if(on==1 && count>=2)on=0
                if(count>=4)on=minOf(on,count-2)
                for(i in at until at+on)output[i]=true
                carry=(budget-on).coerceIn(-2f,2f)
                at+=count
            }
            start=end
        }
        return output
    }

    fun plan(track:ImportedHapticTrack,position:Long,speed:Float,amplitudeControl:Boolean,
             windowMs:Long=2000):Waveform {
        val remaining=ceil((track.durationMs-position).coerceAtLeast(0L)/speed.toDouble()).toLong()
        val length=minOf(windowMs,remaining)
        val times=ArrayList<Long>()
        val amplitudes=ArrayList<Int>()
        var offset=0L
        while(offset<length) {
            val step=minOf(10L,length-offset)
            val sample=position+((offset+step/2.0)*speed).toLong()
            val amp=if(amplitudeControl) {
                (track.amplitudeAt(sample)*HAPTIC_STRENGTH*255).roundToInt().coerceIn(0,255)
            } else if(sample>=0 && sample<track.durationMs && track.binary[track.index(sample)]) BINARY_ON else 0
            if(amplitudes.lastOrNull()==amp)times[times.lastIndex]=times.last()+step
            else { times.add(step); amplitudes.add(amp) }
            offset+=step
        }
        return Waveform(times.toLongArray(),amplitudes.toIntArray())
    }
}

/** Runs on the player looper. Bounded, non-repeating waveforms use a lookahead
 * window; a separate watchdog compares the media clock and corrects jumps. */
internal class DebugHapticPlayback(context: Context, private val player: Player) : Player.Listener {
    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private val handler = Handler(player.applicationLooper)
    private var active = false
    private var activeMediaId: String? = null
    private var anchorPosition = 0L
    private var anchorElapsed = 0L
    private var anchorSpeed = 1f
    private var deadline = 0L
    private var anchored = false
    private var finalWindow = false
    private val tick = Runnable { monitor() }

    init { player.addListener(this) }

    fun refresh() {
        handler.removeCallbacks(tick)
        cancelOutput()
        anchored=false
        val loaded=DebugHapticTracks.track.value
        DebugHapticRecording.stopIfDifferent(loaded?.mediaId?.takeIf { it==player.currentMediaItem?.mediaId },
            player.currentPosition,player.playbackParameters.speed)
        if(player.playbackState==Player.STATE_ENDED)
            DebugHapticRecording.stop("playback_ended",player.currentPosition,player.playbackParameters.speed)
        render("player_refresh")
    }

    private fun monitor() {
        val track=DebugHapticTracks.track.value ?: return
        if(!player.isPlaying || player.currentMediaItem?.mediaId!=track.mediaId) {
            cancelOutput(); anchored=false; return
        }
        val now=SystemClock.elapsedRealtime()
        val position=player.currentPosition
        if(position>=track.durationMs) {
            cancelOutput(); anchored=false; return
        }
        if(!anchored) { render("initial"); return }
        val expected=anchorPosition+((now-anchorElapsed)*anchorSpeed).toLong()
        val drift=position-expected
        if(abs(drift)>80L) {
            DebugHapticRecording.record(track.mediaId,position,player.playbackParameters.speed,
                "clock_resync",result="drift_ms=$drift")
            cancelOutput()
            anchored=false
            render("clock_resync")
        } else if(now>=deadline-(if(finalWindow)0L else 50L)) {
            render("window_renewal")
        } else {
            scheduleCheck(now)
        }
    }

    private fun scheduleCheck(now:Long) {
        handler.removeCallbacks(tick)
        // Check rapidly during startup, then monitor at most every 100 ms.
        val interval=if(now-anchorElapsed<300L)40L else 100L
        val renewalLead=if(finalWindow)0L else 50L
        handler.postDelayed(tick,minOf(interval,(deadline-now-renewalLead).coerceAtLeast(1L)))
    }

    private fun render(reason:String) {
        val track = DebugHapticTracks.track.value ?: return
        if (!player.isPlaying || player.currentMediaItem?.mediaId != track.mediaId) return
        val position = player.currentPosition
        val speed=player.playbackParameters.speed
        val motor = vibrator?.takeIf { it.hasVibrator() } ?: run {
            DebugHapticRecording.record(track.mediaId,position,speed,"unavailable",result="no_vibrator")
            return
        }
        if(position>=track.durationMs) {
            // A rounded JSON duration can end before the audio itself.
            cancelOutput(); anchored=false; return
        }
        val amplitudeControl=motor.hasAmplitudeControl()
        val mode=if(amplitudeControl)"amplitude" else "binary_pulse"
        val waveform=HapticWaveforms.plan(track,position,speed,amplitudeControl)
        if(waveform.duration<=0L)return
        val dispatchTime=SystemClock.elapsedRealtime()
        if(waveform.amplitudes.any { it>0 }) {
            val result=runCatching {
                // Zero/nonzero amplitudes explicitly encode on/off on binary motors.
                motor.vibrate(VibrationEffect.createWaveform(waveform.times,waveform.amplitudes,-1))
            }
            if(!result.isSuccess)cancelOutput()
            active=result.isSuccess
            activeMediaId=track.mediaId.takeIf { active }
            DebugHapticRecording.record(track.mediaId,position,speed,"vibrate",waveform.times,waveform.amplitudes,
                if(active)"submitted" else result.exceptionOrNull()?.javaClass?.simpleName,
                amplitudeControl,dispatchTime,mode,reason)
        } else {
            cancelOutput()
            DebugHapticRecording.record(track.mediaId,position,speed,"silence",waveform.times,waveform.amplitudes,
                "no_vibration_requested",amplitudeControl,renderMode=mode,scheduleReason=reason)
        }
        anchorPosition=position
        anchorElapsed=dispatchTime
        anchorSpeed=speed
        deadline=dispatchTime+waveform.duration
        anchored=true
        finalWindow=position+(waveform.duration*speed).toLong()>=track.durationMs
        scheduleCheck(SystemClock.elapsedRealtime())
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) ||
            events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
            events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
            events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) ||
            events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) {
            DebugHapticTracks.track.value?.takeIf { it.mediaId==player.currentMediaItem?.mediaId }?.let { track ->
                val reason=when {
                    events.contains(Player.EVENT_POSITION_DISCONTINUITY) -> "position_discontinuity"
                    events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) -> "speed_changed"
                    else -> "player_state"
                }
                DebugHapticRecording.record(track.mediaId,player.currentPosition,player.playbackParameters.speed,
                    reason,result=if(player.isPlaying)"playing" else "not_playing")
            }
            refresh()
        }
    }

    private fun cancelOutput() {
        if(active) {
            val result=runCatching { vibrator?.cancel() }
            activeMediaId?.let {
                DebugHapticRecording.record(it,player.currentPosition,player.playbackParameters.speed,
                    "cancel",result=if(result.isSuccess)"submitted" else result.exceptionOrNull()?.javaClass?.simpleName)
            }
        }
        active=false
        activeMediaId=null
    }

    fun close() {
        handler.removeCallbacks(tick)
        cancelOutput()
        DebugHapticRecording.stop("service_closed",player.currentPosition,player.playbackParameters.speed)
        player.removeListener(this)
    }
}
