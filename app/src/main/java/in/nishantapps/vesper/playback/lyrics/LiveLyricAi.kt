package `in`.nishantapps.vesper.playback.lyrics

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import `in`.nishantapps.vesper.playback.audio.HapticsVisibility
import `in`.nishantapps.vesper.playback.playbackScope
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

internal class LyricAiRequest(
    val trackId:String,val scope:String,val mode:LyricSyncMode,val lyrics:RichLyrics
) {
    val refined=MutableStateFlow<Map<Int,List<TimedWord>>>(emptyMap())
    val status=MutableStateFlow("Estimated timing · waiting for AI")
    @Volatile var cacheReady=false
    private val timedCount=lyrics.lines.count{it.words.size>=2}
    fun fullyCached()=refined.value.size>=timedCount
}
private data class PcmPacket(val epoch:Long,val startMs:Long,val rate:Int,val channels:Int,val bytes:ByteArray) {
    val durationMs get()=bytes.size*1000L/(2L*rate*channels)
}
private class AiRun(val request:LyricAiRequest) {
    val queue=ArrayBlockingQueue<PcmPacket>(8)
    @Volatile var active=true
    @Volatile var ready=false
    @Volatile var authorizedEpoch=-1L
    @Volatile var overloaded=false
    @Volatile var position=0L
    @Volatile var positionAt=0L
}
internal object LiveLyricsBridge {
    private val requested=AtomicReference<LyricAiRequest?>(null)
    private val running=AtomicReference<AiRun?>(null)
    private val epoch=AtomicLong()
    fun request(value:LyricAiRequest) { requested.set(value) }
    fun release(value:LyricAiRequest) {
        if(requested.compareAndSet(value,null))stopCapture()
    }
    fun current()=requested.get()
    fun validEpoch(value:Long)=epoch.get()==value
    private fun stopCapture() {
        running.getAndSet(null)?.let{it.active=false;it.queue.clear()}
        epoch.incrementAndGet()
    }
    private fun run(value:AiRun?) {
        stopCapture()
        running.set(value)
    }
    fun invalidate() {
        epoch.incrementAndGet()
        running.get()?.queue?.clear()
    }
    /** Bounded, best-effort PCM copy. No model calls or resampling on audio thread. */
    fun offer(buffer:ByteBuffer,startMs:Long,rate:Int,channels:Int) {
        val run=running.get() ?: return
        if(!run.active || !run.ready || run.request!==requested.get() || rate !in 8000..96000 || channels !in 1..2)return
        val now=SystemClock.elapsedRealtime()
        if(now-run.positionAt>1500 || startMs<run.position-1200 || startMs>run.position+6000)return
        val size=buffer.remaining()
        if(size !in 2..196608 || size%(channels*2)!=0)return
        if(run.queue.remainingCapacity()==0){run.overloaded=true;return}
        val e=epoch.get()
        if(run.authorizedEpoch!=e)return
        val bytes=ByteArray(size)
        buffer.duplicate().get(bytes)
        if(run.active && epoch.get()==e && !run.queue.offer(PcmPacket(e,startMs,rate,channels,bytes)))run.overloaded=true
    }

    /** Main-looper control; native objects live exclusively on a low-priority worker. */
    internal class Controller(private val app:Context,private val player:Player):AutoCloseable {
        private val handler=Handler(Looper.getMainLooper())
        private val executor=Executors.newSingleThreadExecutor()
        private var active:AiRun?=null
        private var starting:LyricAiRequest?=null
        private var readyAt=0L
        private var cooldownUntil=0L
        private var failed:LyricAiRequest?=null
        private var cacheLoaded:LyricAiRequest?=null
        private var closed=false
        private val power=app.getSystemService(PowerManager::class.java)
        private val am=app.getSystemService(ActivityManager::class.java)
        private val battery=app.getSystemService(BatteryManager::class.java)
        private val tick=object:Runnable {
            override fun run() {
                refresh()
                if(!closed)handler.postDelayed(this,if(current()==null)2500L else 750L)
            }
        }
        init { handler.post(tick) }
        private fun deviceSafe(req:LyricAiRequest):Boolean {
            if(Build.VERSION.SDK_INT<29 || !Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a") ||
                Runtime.getRuntime().availableProcessors()<4 || power==null || am==null ||
                power.isPowerSaveMode || power.currentThermalStatus>=PowerManager.THERMAL_STATUS_LIGHT || am.isLowRamDevice)return false
            val info=ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val minAvailable=if(req.mode==LyricSyncMode.AUTO)900L else 600L
            val minTotal=if(req.mode==LyricSyncMode.AUTO)4500L else 2800L
            val percent=battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?:-1
            return !info.lowMemory && info.availMem>=minAvailable*1024*1024 &&
                info.totalMem>=minTotal*1024*1024 && (percent<0 || percent>=20)
        }
        fun refresh(reset:Boolean=false) {
            if(closed)return
            if(reset)invalidate()
            val req=current()
            val now=SystemClock.elapsedRealtime()
            if(req!=null && cacheLoaded!==req) {
                cacheLoaded=req
                executor.execute {
                    val cached=AiLyricCache.read(app,req)
                    if(current()===req && cached.isNotEmpty())req.refined.value=cached
                    req.cacheReady=true
                }
            }
            val eligible=req!=null && req.mode in setOf(LyricSyncMode.AUTO,LyricSyncMode.AI) &&
                req.cacheReady && !req.fullyCached() && req!==failed && HapticsVisibility.foreground && player.isPlaying &&
                player.currentMediaItem?.mediaId==req.trackId && req.scope==playbackScope(app) &&
                player.playbackParameters.speed==1f && player.playbackParameters.pitch==1f &&
                LyricModelPack.installed(app) && deviceSafe(req) && now>=cooldownUntil
            if(!eligible || active?.request!==req || active?.overloaded==true || active?.active==false) {
                val previous=active
                if(previous!=null) {
                    if(previous.overloaded) {
                        cooldownUntil=now+30000
                        previous.request.status.value="Estimated timing · AI could not keep up"
                    }
                    previous.active=false;previous.queue.clear();active=null;run(null)
                }
            }
            if(!eligible || now<cooldownUntil) {
                starting=null
                if(req!=null && req!==failed && now>=cooldownUntil)
                    req.status.value=when {
                        req.cacheReady && req.fullyCached() -> "AI-enhanced timing · cached"
                        !LyricModelPack.installed(app) -> "Estimated timing · optional AI model not installed"
                        req.refined.value.isEmpty() -> "Estimated timing · AI unavailable or paused"
                        else -> "AI-enhanced timing · AI paused"
                    }
                return
            }
            req ?: return
            val existing=active
            if(existing!=null) {
                existing.position=player.currentPosition
                existing.positionAt=now
                existing.authorizedEpoch=epoch.get()
                return
            }
            if(starting!==req){starting=req;readyAt=now+2000;return}
            if(now<readyAt)return
            val next=AiRun(req).apply {position=player.currentPosition;positionAt=now}
            active=next;run(next);next.authorizedEpoch=epoch.get()
            req.status.value="Estimated timing · preparing AI"
            executor.execute {
                try {
                    if(next.active)recognize(app,next)
                } catch(t:Throwable) {
                    if(t is ThreadDeath)throw t
                    handler.post {
                        if(current()===req){failed=req;req.status.value="Estimated timing · AI engine unavailable"}
                    }
                } finally {
                    next.active=false
                    next.queue.clear()
                }
            }
        }
        override fun close() {
            closed=true;handler.removeCallbacks(tick)
            active?.active=false;active?.queue?.clear()
            active=null;run(null)
            executor.shutdown()
        }
    }
}

@UnstableApi
internal class LyricsAudioSink(delegate:AudioSink):ForwardingAudioSink(delegate) {
    private var format:Format?=null
    private var streamOffsetUs=0L
    private var lastBuffer:ByteBuffer?=null
    override fun configure(inputFormat:Format,specifiedBufferSize:Int,outputChannels:IntArray?) {
        super.configure(inputFormat,specifiedBufferSize,outputChannels)
        format=inputFormat
        lastBuffer=null
        LiveLyricsBridge.invalidate()
    }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs:Long) {
        if(streamOffsetUs!=outputStreamOffsetUs) {
            streamOffsetUs=outputStreamOffsetUs
            lastBuffer=null
            LiveLyricsBridge.invalidate()
        }
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }
    override fun handleBuffer(buffer:ByteBuffer,presentationTimeUs:Long,encodedAccessUnitCount:Int):Boolean {
        val f=format
        if(buffer!==lastBuffer && f?.pcmEncoding==C.ENCODING_PCM_16BIT && presentationTimeUs>=streamOffsetUs) {
            lastBuffer=buffer
            LiveLyricsBridge.offer(buffer,(presentationTimeUs-streamOffsetUs)/1000,f.sampleRate,f.channelCount)
        }
        return super.handleBuffer(buffer,presentationTimeUs,encodedAccessUnitCount).also { if(it)lastBuffer=null }
    }
    override fun flush() {
        lastBuffer=null
        LiveLyricsBridge.invalidate()
        super.flush()
    }
    override fun handleDiscontinuity() {
        lastBuffer=null
        LiveLyricsBridge.invalidate()
        super.handleDiscontinuity()
    }
    override fun reset() {
        lastBuffer=null;format=null
        LiveLyricsBridge.invalidate()
        super.reset()
    }
}

/** Convert interleaved PCM on the worker; sherpa resamples to its configured
 * 16kHz feature rate. No extra decoding or microphone capture. */
private fun mono(packet:PcmPacket):FloatArray {
    val b=ByteBuffer.wrap(packet.bytes).order(ByteOrder.nativeOrder())
    return FloatArray(packet.bytes.size/(packet.channels*2)) {
        var sum=0
        repeat(packet.channels){sum+=b.short.toInt()}
        sum/(32768f*packet.channels)
    }
}
private fun recognize(context:Context,run:AiRun) {
    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
    val req=run.request
    val dir=LyricModelPack.directory(context)
    val config=OnlineRecognizerConfig(featConfig=FeatureConfig(sampleRate=16000,featureDim=80),
        modelConfig=OnlineModelConfig(transducer=OnlineTransducerModelConfig(
            encoder=File(dir,"encoder.onnx").absolutePath,decoder=File(dir,"decoder.onnx").absolutePath,
            joiner=File(dir,"joiner.onnx").absolutePath),tokens=File(dir,"tokens.txt").absolutePath,
            numThreads=1,modelType="zipformer",provider="cpu",debug=false),enableEndpoint=false,decodingMethod="greedy_search")
    val recognizer=OnlineRecognizer(assetManager=null,config=config)
    var stream:OnlineStream?=null
    var generation=-1L
    var origin=0L
    var expected=0L
    var lastQuery=0L
    var slow=0
    var lastSaved=0L
    var lastPcm=SystemClock.elapsedRealtime()
    val merged=req.refined.value.toMutableMap()
    try {
        if(!run.active)return
        run.ready=true
        req.status.value=if(merged.isEmpty())"Estimated timing · AI listening" else "AI-enhanced timing"
        while(run.active && LiveLyricsBridge.current()===req) {
            val packet=run.queue.poll(250,java.util.concurrent.TimeUnit.MILLISECONDS)
            if(packet==null) {
                if(SystemClock.elapsedRealtime()-lastPcm>8000)error("No compatible timestamped PCM")
                continue
            }
            if(!run.active || run.overloaded)break
            if(!LiveLyricsBridge.validEpoch(packet.epoch))continue
            lastPcm=SystemClock.elapsedRealtime()
            if(stream==null || packet.epoch!=generation || abs(packet.startMs-expected)>120 ||
                packet.startMs-origin>30000) {
                stream?.release()
                stream=recognizer.createStream()
                origin=packet.startMs;generation=packet.epoch;lastQuery=origin
            }
            val s=checkNotNull(stream)
            val before=SystemClock.elapsedRealtime()
            s.acceptWaveform(mono(packet),packet.rate)
            var steps=0
            while(run.active && recognizer.isReady(s) && steps++<20)recognizer.decode(s)
            if(!run.active)break
            if(!LiveLyricsBridge.validEpoch(packet.epoch))continue
            expected=packet.startMs+packet.durationMs
            val compute=SystemClock.elapsedRealtime()-before
            slow=if(compute>maxOf(packet.durationMs*2,180L))slow+1 else (slow-1).coerceAtLeast(0)
            if(slow>=4 || steps>=20){run.overloaded=true;break}
            if(expected-lastQuery<250)continue
            lastQuery=expected
            val result=recognizer.getResult(s)
            val heard=completeHeardWords(result.tokens,result.timestamps,origin)
            if(heard.size<2)continue
            var changed=false
            req.lyrics.lines.forEachIndexed { index,line ->
                if(index in merged || line.cue.startOffsetMs>heard.last().start ||
                    line.cue.startOffsetMs+line.cue.durationMs<heard.first().start) return@forEachIndexed
                // Wait until the line is decoded, to avoid committing incomplete results.
                if(expected<line.cue.startOffsetMs+minOf(line.cue.durationMs,6000L))return@forEachIndexed
                refineLyricLine(line,heard)?.let{merged[index]=it;changed=true}
            }
            if(changed && run.active && LiveLyricsBridge.current()===req && LiveLyricsBridge.validEpoch(packet.epoch)) {
                req.refined.value=merged.toMap()
                req.status.value="AI-enhanced timing · estimated elsewhere"
                if(SystemClock.elapsedRealtime()-lastSaved>5000){
                    AiLyricCache.write(context,req,merged);lastSaved=SystemClock.elapsedRealtime()
                }
            }
        }
    } finally {
        stream?.release()
        recognizer.release()
        if(merged.isNotEmpty())AiLyricCache.write(context,req,merged)
    }
}
