package `in`.nishantapps.vesper.ui.player.share

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder
import kotlin.math.*

/** Decode only the selected local clip. Energy never changes the pigment colors;
 * it drives the existing fluid solver, just as it does in the live player. */
internal suspend fun clipAudioEnergy(context:Context,uri:Uri,startMs:Long,lengthMs:Long):List<Float> {
    require(lengthMs in 1..30000)
    val bins=((lengthMs+49)/50).toInt()
    val sum=DoubleArray(bins)
    val count=IntArray(bins)
    val extractor=MediaExtractor()
    var decoder:MediaCodec?=null
    try {
        extractor.setDataSource(context,uri,null)
        val index=(0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
        } ?: error("No audio track")
        val format=extractor.getTrackFormat(index)
        val mime=format.getString(MediaFormat.KEY_MIME) ?: error("No audio format")
        extractor.selectTrack(index)
        extractor.seekTo(startMs*1000,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val codec=MediaCodec.createDecoderByType(mime)
        decoder=codec;codec.configure(format,null,null,0);codec.start()
        var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding=AudioFormat.ENCODING_PCM_16BIT
        var inputDone=false
        var outputDone=false
        var low=0f
        val info=MediaCodec.BufferInfo()
        val started=SystemClock.elapsedRealtime()
        val endUs=(startMs+lengthMs)*1000
        while(!outputDone && SystemClock.elapsedRealtime()-started<15000) {
            currentCoroutineContext().ensureActive()
            if(!inputDone) {
                val input=codec.dequeueInputBuffer(5000)
                if(input>=0) {
                    val buffer=codec.getInputBuffer(input) ?: error("Decoder input unavailable")
                    buffer.clear()
                    val pts=extractor.sampleTime
                    val n=if(pts<0 || pts>=endUs+100000) -1 else extractor.readSampleData(buffer,0)
                    if(n<0) {
                        codec.queueInputBuffer(input,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true
                    } else { codec.queueInputBuffer(input,0,n,pts,0);extractor.advance() }
                }
            }
            when(val output=codec.dequeueOutputBuffer(info,5000)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f=codec.outputFormat
                    rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    encoding=if(f.containsKey(MediaFormat.KEY_PCM_ENCODING))f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                    require(rate>0 && channels in 1..16)
                    require(encoding==AudioFormat.ENCODING_PCM_16BIT || encoding==AudioFormat.ENCODING_PCM_FLOAT)
                }
                else -> if(output>=0) {
                    try {
                        val buffer=codec.getOutputBuffer(output)
                        if(buffer!=null && info.size>0) {
                            val pcm=buffer.duplicate().apply {
                                position(info.offset)
                                limit(info.offset+info.size)
                            }.slice().order(ByteOrder.nativeOrder())
                            val bytes=if(encoding==AudioFormat.ENCODING_PCM_FLOAT)4 else 2
                            val frames=info.size/(bytes*channels)
                            val stride=4
                            val alpha=(1-exp(-2*PI*150*stride/rate)).toFloat()
                            for(i in 0 until frames step stride) {
                                val relative=info.presentationTimeUs+i*1000000L/rate-startMs*1000
                                if(relative>=lengthMs*1000)break
                                var mono=0f
                                for(c in 0 until channels) {
                                    val offset=(i*channels+c)*bytes
                                    val sample=if(bytes==4)pcm.getFloat(offset) else pcm.getShort(offset)/32768f
                                    mono+=sample.takeIf { it.isFinite() } ?: 0f
                                }
                                mono/=channels
                                low+=alpha*(mono-low)
                                if(relative>=0) {
                                    val b=(relative/50000).toInt()
                                    if(b in sum.indices) {
                                        sum[b]+=(.75f*low*low+.25f*mono*mono).toDouble();count[b]++
                                    }
                                }
                            }
                        }
                        outputDone=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                    } finally { codec.releaseOutputBuffer(output,false) }
                }
            }
        }
        require(count.any { it>0 }) { "No PCM samples decoded" }
        require(outputDone || count.last()>0) { "Audio analysis timed out" }
        val rms=sum.indices.map { i -> if(count[i]>0)sqrt(sum[i]/count[i]).toFloat() else 0f }
        return normalizeClipEnergy(rms)
    } finally {
        decoder?.let { runCatching{it.stop()};runCatching{it.release()} }
        extractor.release()
    }
}

/** Keep silent clips still; normalize bass-weighted RMS and its positive changes. */
internal fun normalizeClipEnergy(rms:List<Float>):List<Float> {
    if(rms.isEmpty())return emptyList()
    val clean=rms.map { if(it.isFinite())it.coerceAtLeast(0f) else 0f }
    val sorted=clean.sorted()
    val reference=sorted[(sorted.lastIndex*.9).toInt()].coerceAtLeast(.015f)
    var previous=0f
    return clean.map { energy ->
        val level=(energy/reference).coerceIn(0f,1f)
        val attack=((energy-previous)/reference*2.5f).coerceIn(0f,1f)
        previous=energy
        max(level*.45f,attack)
    }
}
