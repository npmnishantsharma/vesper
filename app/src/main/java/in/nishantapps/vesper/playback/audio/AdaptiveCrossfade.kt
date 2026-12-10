package `in`.nishantapps.vesper.playback.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import `in`.nishantapps.vesper.data.downloads.healthyOfflineFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.*

internal data class EdgeProfile(val quietMs:Long,val rms:Double,val tempoBpm:Double?,val silent:Boolean)
internal data class AdaptiveFadePlan(val overlapMs:Long,val linearBlend:Float,val reason:String)

/** Estimate periodicity from energy onsets. No beat phase or vocal detection is claimed.
 * Weak or ambiguous periodicity is intentionally discarded. */
internal fun edgeTempo(rms:List<Float>):Double? {
    if(rms.size<100)return null
    val onset=rms.zipWithNext{a,b->max(0.0,(b-a).toDouble())}
    val mean=onset.average()
    val centered=onset.map{it-mean}
    val energy=centered.sumOf{it*it}
    if(energy<1e-5)return null
    val scores=(7..20).map{lag->
        val n=centered.size-lag
        val x=(0 until n).sumOf{i->centered[i]*centered[i+lag]}
        val norm=sqrt((0 until n).sumOf{i->centered[i]*centered[i]}*
            (0 until n).sumOf{i->centered[i+lag]*centered[i+lag]})
        lag to if(norm>1e-9)x/norm else 0.0
    }
    val peak=scores.maxByOrNull{it.second} ?: return null
    if(peak.second<.62)return null
    // Prefer a shorter harmonic only when almost equally strong.
    val lag=scores.firstOrNull{it.second>=peak.second*.94 && it.second>=.62}?.first ?: peak.first
    return 1200.0/lag
}
internal fun edgeProfile(rms:List<Float>,outgoing:Boolean):EdgeProfile? {
    if(rms.size<20 || rms.any{!it.isFinite() || it<0f})return null
    val sorted=rms.sorted()
    val ref=sorted[(sorted.lastIndex*.80).toInt()].toDouble()
    val threshold=max(.003,ref*.23)
    val edge=if(outgoing)rms.asReversed() else rms
    val quiet=edge.takeWhile{it<=threshold}.size*50L
    val level=sqrt(rms.sumOf{it.toDouble()*it}/rms.size)
    return EdgeProfile(quiet,level,edgeTempo(rms),ref<.004)
}
internal fun adaptiveFadeGains(progress:Float,linearBlend:Float):Pair<Float,Float> {
    val p=progress.coerceIn(0f,1f);val mix=linearBlend.coerceIn(0f,1f)
    return (FadeMath.fadeOut(p)*(1-mix)+(1-p)*mix) to
        (FadeMath.fadeIn(p)*(1-mix)+p*mix)
}
internal object AdaptiveFadePlanner {
    const val FALLBACK_MS=1500L
    fun plan(maxMs:Long,outgoing:EdgeProfile?,incoming:EdgeProfile?):AdaptiveFadePlan {
        val cap=maxMs.coerceIn(0L,MAX_CROSSFADE_SECONDS*1000L)
        if(cap<CrossfadePlanner.MIN_OVERLAP_MS)return AdaptiveFadePlan(0,1f,"disabled")
        if(outgoing==null || incoming==null)
            return AdaptiveFadePlan(minOf(cap,FALLBACK_MS),1f,"unknown_edges")
        if(outgoing.silent && incoming.silent)return AdaptiveFadePlan(0,1f,"silent_edges")
        val quiet=outgoing.quietMs+incoming.quietMs
        val a=outgoing.tempoBpm;val b=incoming.tempoBpm
        val mismatch=if(a!=null && b!=null) {
            minOf(abs(a-b)/max(a,b),abs(a-2*b)/max(a,2*b),abs(2*a-b)/max(2*a,b))>.15
        } else false
        // Hard, energetic boundaries are better left intact. Quiet boundaries permit longer overlaps.
        if(quiet<250 && outgoing.rms>.10 && incoming.rms>.10)
            return AdaptiveFadePlan(0,1f,"hard_boundary")
        val preferred=when {
            quiet>=4000 -> quiet+1000
            quiet>=1000 -> quiet+1250
            mismatch -> 1000
            else -> 2000
        }
        val limit=if(mismatch && quiet<1000)minOf(preferred,1250) else preferred
        // Linear blending is peak-conservative for loud or substantially mismatched edges.
        val ratio=max(outgoing.rms,incoming.rms)/min(outgoing.rms,incoming.rms).coerceAtLeast(.001)
        val linear=if(max(outgoing.rms,incoming.rms)>.12 || ratio>3 || mismatch)1f else .35f
        return AdaptiveFadePlan(minOf(cap,limit),linear,if(mismatch)"tempo_mismatch" else if(quiet>=1000)"quiet_boundary" else "short_boundary")
    }
}
/** True when both edges decode from saved copies, which is what makes adaptive fades precise. */
internal fun adaptiveCrossfadeReady(context:Context,from:MediaItem,to:MediaItem):Boolean {
    fun local(item:MediaItem):Boolean {
        val uri=item.localConfiguration?.uri ?: return false
        if(uri.scheme=="file" || uri.scheme=="content")return true
        val video=item.mediaId.removePrefix("yt-track-")
        return item.mediaId.startsWith("yt-track-") && healthyOfflineFile(context,"yt-song-"+video)!=null
    }
    return local(from) && local(to)
}
internal fun adaptiveAlbumBoundary(from:MediaItem,to:MediaItem,sequential:Boolean):Boolean {
    if(!sequential)return false
    val a=from.mediaMetadata.extras;val b=to.mediaMetadata.extras
    return a?.getString("vesper.kind")=="ALBUM" && b?.getString("vesper.kind")=="ALBUM" &&
        !a.getString("vesper.record").isNullOrBlank() && a.getString("vesper.record")==b.getString("vesper.record")
}
internal class AdaptiveAudioAnalysis(private val context:Context) {
    private fun localUri(item:MediaItem):Uri? {
        val uri=item.localConfiguration?.uri ?: return null
        if(uri.scheme=="file" || uri.scheme=="content")return uri
        if(item.mediaId.startsWith("yt-track-")) {
            val video=item.mediaId.removePrefix("yt-track-")
            return healthyOfflineFile(context,"yt-song-$video")?.let(Uri::fromFile)
        }
        return null
    }
    private suspend fun analyze(uri:Uri,start:Long,length:Long,outgoing:Boolean):EdgeProfile? {
        if(length<1000)return null
        return try { edgeProfile(decodeAudioEnvelope(context,uri,start,length,rawRms=true),outgoing) }
        catch(e:CancellationException){throw e}
        catch(_:Exception){null}
    }
    suspend fun plan(from:MediaItem,to:MediaItem,outgoingDuration:Long,maxMs:Long):AdaptiveFadePlan {
        val fromUri=localUri(from) ?: return AdaptiveFadePlanner.plan(maxMs,null,null)
        val toUri=localUri(to) ?: return AdaptiveFadePlanner.plan(maxMs,null,null)
        val span=minOf(12000L,outgoingDuration)
        val incomingDuration=(to.mediaMetadata.extras?.getInt("vesper.seconds") ?: 0)*1000L
        val introLength=if(incomingDuration>0)minOf(12000L,incomingDuration) else 8000L
        return withTimeoutOrNull(8000L) {
            val outgoing=analyze(fromUri,(outgoingDuration-span).coerceAtLeast(0),span,true)
            val incoming=analyze(toUri,0,introLength,false)
            AdaptiveFadePlanner.plan(maxMs,outgoing,incoming)
        } ?: AdaptiveFadePlanner.plan(maxMs,null,null)
    }
}
