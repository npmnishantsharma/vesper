package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.TrackQualityProfile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    QualityBadges(profile,modifier)
}

@Composable
internal fun QualityBadges(profile:TrackQualityProfile,modifier:Modifier=Modifier) {
    val top=profile.highest?.kbps
    Row(modifier.semantics { contentDescription=profile.contentDescription() },
        horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically) {
        if(profile.verified && profile.bitrates.isNotEmpty()) {
            profile.bitrates.take(3).forEach { kbps ->
                QualityPill(kbps.toString()+"k",kbps==top)
            }
            profile.highest?.codec?.takeIf{it.isNotBlank()}?.let { codec ->
                Text(codec,color=Muted,fontSize=8.sp,fontWeight=FontWeight.Medium,
                    modifier=Modifier.padding(start=1.dp))
            }
        } else {
            QualityPill("LQ",false);QualityPill("MQ",false);QualityPill("HQ",false)
        }
    }
}

@Composable
private fun QualityPill(text:String,highlighted:Boolean) {
    Box(Modifier.clip(RoundedCornerShape(4.dp))
        .background(if(highlighted)Accent.copy(alpha=.20f) else Ink.copy(alpha=.08f))
        .padding(horizontal=4.dp,vertical=1.dp)) {
        Text(text,color=if(highlighted)Accent else Muted,fontSize=8.sp,fontWeight=FontWeight.Medium,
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
