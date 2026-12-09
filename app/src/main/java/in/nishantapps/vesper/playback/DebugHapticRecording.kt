package `in`.nishantapps.vesper.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal data class HapticCommand(
    val elapsedMs: Long, val positionMs: Long, val speed: Float,
    val action: String, val durations: List<Long> = emptyList(),
    val amplitudes: List<Int> = emptyList(), val result: String? = null,
    val amplitudeControl: Boolean? = null,
    val renderMode: String? = null, val scheduleReason: String? = null
)

internal data class HapticRecordingSnapshot(
    val mediaId: String, val title: String, val durationMs: Long,
    val elapsedMs: Long, val active: Boolean, val truncated: Boolean,
    val commands: List<HapticCommand>
) {
    fun toJson(): String = JSONObject().apply {
        put("schemaVersion",1)
        put("format","haptictune-playback-trace")
        put("mediaId",mediaId)
        put("title",title)
        put("trackDurationMs",durationMs)
        put("recordedElapsedMs",elapsedMs)
        put("recordingActive",active)
        put("truncated",truncated)
        put("amplitudeScale",255)
        put("strengthMultiplier",HAPTIC_STRENGTH.toDouble())
        put("rendererVersion",2)
        put("sharpnessApproximation","binary pulse spacing only; no native sharpness control")
        put("physicalMotorMeasured",false)
        put("sharpnessRendered",false)
        put("commands",JSONArray().apply {
            commands.forEach { command ->
                put(JSONObject().apply {
                    put("elapsedMs",command.elapsedMs)
                    put("positionMs",command.positionMs)
                    put("playbackSpeed",command.speed.toDouble())
                    put("action",command.action)
                    if(command.durations.isNotEmpty())put("timingsMs",JSONArray(command.durations))
                    if(command.amplitudes.isNotEmpty())put("amplitudes",JSONArray(command.amplitudes))
                    command.result?.let { put("result",it) }
                    command.amplitudeControl?.let { put("hasAmplitudeControl",it) }
                    command.renderMode?.let { put("renderMode",it) }
                    command.scheduleReason?.let { put("scheduleReason",it) }
                })
            }
        })
    }.toString(2)
}

/** All mutations occur on the main/player looper. Snapshots are immutable for IO export. */
internal object DebugHapticRecording {
    private const val MAX_COMMANDS = 50_000
    private val mutableActive = MutableStateFlow(false)
    val active = mutableActive.asStateFlow()
    private val mutableAvailable = MutableStateFlow(false)
    val available = mutableAvailable.asStateFlow()
    private var track: ImportedHapticTrack? = null
    private var started = 0L
    private var stopped = 0L
    private var truncated = false
    private val commands = ArrayList<HapticCommand>()

    fun start(value: ImportedHapticTrack,position:Long,speed:Float) {
        track=value
        commands.clear()
        truncated=false
        started=SystemClock.elapsedRealtime()
        stopped=started
        mutableActive.value=true
        mutableAvailable.value=true
        record(value.mediaId,position,speed,"recording_started")
    }

    fun record(mediaId:String, position:Long, speed:Float, action:String,
               durations:LongArray?=null, amplitudes:IntArray?=null,
               result:String?=null, amplitudeControl:Boolean?=null,
               dispatchedAt:Long=SystemClock.elapsedRealtime(),
               renderMode:String?=null,scheduleReason:String?=null) {
        if(!active.value || track?.mediaId!=mediaId)return
        if(commands.size>=MAX_COMMANDS) {
            truncated=true
            stopped=SystemClock.elapsedRealtime()
            mutableActive.value=false
            return
        }
        commands.add(HapticCommand((dispatchedAt-started).coerceAtLeast(0),position,speed,action,
            durations?.toList().orEmpty(),amplitudes?.toList().orEmpty(),result,amplitudeControl,renderMode,scheduleReason))
    }

    fun stop(reason:String,position:Long,speed:Float) {
        val current=track ?: return
        if(!active.value)return
        record(current.mediaId,position,speed,"recording_stopped",result=reason)
        stopped=SystemClock.elapsedRealtime()
        mutableActive.value=false
    }

    fun stopIfDifferent(mediaId:String?,position:Long,speed:Float) {
        if(track?.mediaId!=mediaId)stop("track_changed_or_cleared",position,speed)
    }

    fun snapshot(): HapticRecordingSnapshot? = track?.let {
        HapticRecordingSnapshot(it.mediaId,it.title,it.durationMs,
            ((if(active.value)SystemClock.elapsedRealtime() else stopped)-started).coerceAtLeast(0),
            active.value,truncated,commands.toList())
    }
}
