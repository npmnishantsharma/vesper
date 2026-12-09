package `in`.nishantapps.vesper.ui.player.share

import android.content.Context
import android.net.Uri
import `in`.nishantapps.vesper.playback.audio.decodeAudioEnvelope
import kotlin.math.*

internal suspend fun clipAudioEnergy(context:Context,uri:Uri,startMs:Long,lengthMs:Long):List<Float> =
    normalizeClipEnergy(decodeAudioEnvelope(context,uri,startMs,lengthMs))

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
