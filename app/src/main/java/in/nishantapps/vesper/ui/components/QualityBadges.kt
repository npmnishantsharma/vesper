package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The available qualities of one track, shown in album, playlist, queue and search rows.
 * Verified bitrates come from the formats the provider actually returned; until a track has
 * been resolved the three tiers are shown without inventing numbers.
 */
@Composable
internal fun QualityBadges(m:RoomModel,track:Track,modifier:Modifier=Modifier) {
    val profile=m.qualityProfileFor(track) ?: return
    QualityBadges(profile,modifier,onClick={m.openQualityDetails(track,profile)})
}

@Composable
internal fun QualityBadges(profile:TrackQualityProfile,modifier:Modifier=Modifier,onClick:(()->Unit)?=null) {
    val labels=profile.detailBadgeLabels()
    Row(modifier.then(if(onClick!=null)Modifier.clickable(role=Role.Button,onClickLabel="Audio quality details",onClick=onClick) else Modifier)
        .semantics { contentDescription=if(profile.verified)"Observed audio quality: "+profile.bitrateLabel()
            else "Estimated low, medium and high quality. Tap for details." },
        horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically) {
        labels.forEachIndexed { index,label ->
            QualityPill(label,profile.verified && index==labels.lastIndex)
        }
        if(profile.verified && labels.size==1)profile.highest?.codec?.takeIf{it.isNotBlank()}?.let{codec->
            Text(codec,color=Muted,fontSize=9.sp,fontWeight=FontWeight.Medium,maxLines=1)
        }
    }
}

@Composable
internal fun QualityDetailsContent(track:Track,profile:TrackQualityProfile,onClose:()->Unit) {
    val observed=profile.verified
    val single=observed && profile.bitrates.distinct().size<=1
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal=22.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Audio quality",color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium)
        Text(track.title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
        track.artist?.takeIf{it.isNotBlank()}?.let{Text(it,color=Muted,fontSize=13.sp)}
        Text(if(!observed)"Estimated quality tiers · not yet resolved"
            else if(single)"Observed audio format · other tiers unconfirmed" else "Previously observed audio formats",
            color=Accent,fontSize=12.sp,fontWeight=FontWeight.Medium)
        val tiers=if(single)listOfNotNull(profile.highest) else DownloadQuality.ladder.mapNotNull(profile::tier)
        tiers.forEach{tier->
            Row(Modifier.fillMaxWidth().glass(18,.7f).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(if(single)"Observed format" else tier.quality.label+" quality ("+tier.quality.short+")",
                        color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
                    Text(if(!observed)when(tier.quality) {
                        DownloadQuality.LOW->"Smaller files and less data"
                        DownloadQuality.MEDIUM->"Balance of audio quality and file size"
                        DownloadQuality.HIGH->"Higher bitrate, more data"
                    } else tier.codec.takeIf{it.isNotBlank()}?.let{"Reported format: "+it} ?: "Format not reported",
                        color=Muted,fontSize=12.sp)
                    estimatedAudioBytes(tier.kbps,track.seconds)?.let{Text("Approx. "+formatBytes(it),color=Muted,fontSize=12.sp)}
                }
                Text((if(observed)"" else "~")+tier.kbps+" kbps",color=Accent,fontSize=16.sp,fontWeight=FontWeight.Medium)
            }
        }
        if(observed && profile.bitrates.isNotEmpty())Text("Observed bitrates: "+profile.bitrateLabel(),color=Muted,fontSize=12.sp)
        Text(if(!observed)"These are target bitrates, not confirmed formats for this song. Actual formats can vary by source and account."
            else "Bitrates reflect formats observed previously, not a guarantee of current availability. File sizes are estimates; codec, encoding and source also affect sound quality.",
            color=Muted,fontSize=12.sp,lineHeight=18.sp)
        GlassActionButton(onClick=onClose,modifier=Modifier.fillMaxWidth()){Text("Done")}
    }
}

@Composable
private fun QualityPill(text:String,highlighted:Boolean) {
    Box(Modifier.clip(RoundedCornerShape(4.dp))
        .background(if(highlighted)Accent.copy(alpha=.20f) else Ink.copy(alpha=.08f))
        .padding(horizontal=3.dp,vertical=2.dp)) {
        Text(text,color=if(highlighted)Accent else Muted,fontSize=9.sp,fontWeight=FontWeight.Medium,
            maxLines=1)
    }
}

/** A single pill used where a full ladder would not fit, such as a downloaded copy. */
@Composable
internal fun QualityTag(text:String,modifier:Modifier=Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(Accent.copy(alpha=.16f))
        .padding(horizontal=5.dp,vertical=1.dp)) {
        Text(text,color=Accent,fontSize=8.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}
