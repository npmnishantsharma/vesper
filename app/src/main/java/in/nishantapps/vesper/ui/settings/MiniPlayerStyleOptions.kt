package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.navigation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MiniPlayerStyleOptions(m:RoomModel,onDone:()->Unit) {
    val current=m.currentRecord
    val track=current?.tracks?.getOrNull(m.trackIndex)
    val artwork=if(current!=null && track!=null)current.forQueueTrack(track) else null
    val title=track?.title ?: "Now playing"
    val artist=track?.artist ?: artwork?.artist ?: "Artist"
    var draft by remember{mutableStateOf(m.miniPlayerStyle)}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Headline("Mini-player style",28)
        Text("Choose the floating player above navigation. Tap it to open the full player.",color=Muted,fontSize=13.sp)
        MiniPlayerStyle.entries.forEach { style ->
            val chosen=draft==style
            Column(Modifier.fillMaxWidth().glass(20,if(chosen)1.4f else .65f)
                .clickable(role=Role.RadioButton){draft=style}.semantics{selected=chosen}.padding(10.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(style.label,Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Medium,color=if(chosen)Accent else Ink)
                    if(chosen)Icon(RecordIcons.Done,"Selected",Modifier.size(20.dp),tint=Accent)
                }
                MiniPlayerSurface(style,artwork,title,artist,m.playing || m.buffering,
                    if(track!=null)(m.position.toFloat()/m.duration.coerceAtLeast(1L)).coerceIn(0f,1f) else .42f)
                Text(style.description,color=Muted,fontSize=12.sp)
            }
        }
        TextButton(onClick={m.updateMiniPlayerStyle(draft);onDone()},modifier=Modifier.fillMaxWidth().glass(24,1.3f)) {
            Icon(RecordIcons.Done,null,Modifier.size(20.dp),tint=Accent)
            Spacer(Modifier.width(8.dp))
            Text("Apply style",color=Accent,fontWeight=FontWeight.Medium)
        }
    }
}
