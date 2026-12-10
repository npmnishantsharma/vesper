package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.playback.DebugHapticTracks
import `in`.nishantapps.vesper.playback.DebugHapticRecording
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A single glass action group, using Vesper's own material and press feedback
 * instead of the Material text-button appearance. */
@Composable
internal fun PlayerOptionsMenu(m:RoomModel,record:Record?,onOpen:(String)->Unit,onCover:(Record)->Unit) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        if(record!=null) {
            Row(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
                Cover(record,Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(record.title,color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(record.artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        Column(Modifier.fillMaxWidth().glass(24,1.15f)) {
            PlayerOptionRow(RecordIcons.Equalizer,"Playback settings","Audio quality & equalizer"){onOpen("Playback settings")}
            PlayerOptionDivider()
            PlayerOptionRow(RecordIcons.Album,"Player layout",m.playerLayout.label){onOpen("Player layout")}
            PlayerOptionDivider()
            PlayerOptionRow(RecordIcons.Lyrics,"Lyrics appearance","Font, size & highlight"){onOpen("Lyrics appearance")}
            if (BuildConfig.DEBUG) {
                val imported by DebugHapticTracks.track.collectAsState()
                val recording by DebugHapticRecording.active.collectAsState()
                val recordingAvailable by DebugHapticRecording.available.collectAsState()
                val exportRecording = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    uri?.let(m::exportDebugHapticRecording)
                }
                val currentId = m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id
                var requestedId by rememberSaveable { mutableStateOf<String?>(null) }
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    val id = requestedId
                    requestedId = null
                    if (uri != null && id != null) m.importDebugHaptics(uri,id)
                }
                if (currentId != null) {
                    PlayerOptionDivider()
                    PlayerOptionRow(RecordIcons.Equalizer,"Import haptic JSON",
                        if (imported?.mediaId == currentId) "${imported?.eventCount} events loaded · replace"
                        else "Debug · play haptics for this song") {
                        requestedId = currentId
                        picker.launch(arrayOf("application/json","text/plain","application/octet-stream"))
                    }
                }
                if(recording || (imported!=null && imported?.mediaId==currentId)) {
                    PlayerOptionDivider()
                    PlayerOptionRow(RecordIcons.Equalizer,
                        if(recording)"Stop haptic recording" else "Start haptic recording",
                        if(recording)"Recording vibrator commands · tap to stop" else "Capture a new playback trace") {
                        if(recording)m.stopDebugHapticRecording() else m.startDebugHapticRecording()
                    }
                }
                if(recordingAvailable) {
                    PlayerOptionDivider()
                    PlayerOptionRow(RecordIcons.Equalizer,"Export haptic recording","Save captured commands as JSON") {
                        exportRecording.launch("haptictune-playback-${System.currentTimeMillis()}.json")
                    }
                }
                if (imported != null) {
                    PlayerOptionDivider()
                    PlayerOptionRow(RecordIcons.Equalizer,"Stop imported haptics","Clear temporary haptic track") {
                        m.clearDebugHaptics()
                    }
                }
            }
            if(record?.remoteKind!=null) {
                PlayerOptionDivider()
                PlayerOptionRow(RecordIcons.YouTube,"YouTube Music account",if(m.youtubeAccountConnected)"Connected" else "Manage account"){
                    onOpen("YouTube Music account")
                }
                if(m.remoteRelatedRecords.isNotEmpty()) {
                    PlayerOptionDivider()
                    PlayerOptionRow(RecordIcons.Radio,"Related music","Explore similar music"){onOpen("Related music")}
                }
            }
            if(record?.isNativePlaylist==true) {
                PlayerOptionDivider()
                PlayerOptionRow(RecordIcons.Image,"Change cover artwork","Choose an image"){onCover(record)}
            }
        }
    }
}

@Composable
private fun PlayerOptionDivider() {
    Box(Modifier.fillMaxWidth().padding(start=58.dp,end=16.dp).height(1.dp).background(Ink.copy(alpha=.085f)))
}

@Composable
private fun PlayerOptionRow(icon:ImageVector,title:String,subtitle:String,onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val glow by animateFloatAsState(if(pressed)1f else 0f,
        spring(dampingRatio=.8f,stiffness=Spring.StiffnessMedium),label="option glass press")
    val accent=Accent
    Row(Modifier.fillMaxWidth().heightIn(min=66.dp)
        .background(Brush.horizontalGradient(listOf(accent.copy(alpha=.10f*glow),Ink.copy(alpha=.08f*glow))))
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick)
        .padding(horizontal=15.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(24.dp).graphicsLayer {
            scaleX=1f-.07f*glow;scaleY=1f-.07f*glow
        },tint=accent)
        Column(Modifier.weight(1f).padding(horizontal=13.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(subtitle,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Icon(RecordIcons.Chevron,null,Modifier.size(18.dp),tint=Ink.copy(alpha=.45f+.35f*glow))
    }
}
