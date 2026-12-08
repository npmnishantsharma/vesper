package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PlayerLayoutOptions(m:RoomModel,onDone:()->Unit) {
    val record=m.currentRecord?.let { r->r.tracks.getOrNull(m.trackIndex)?.let{r.forQueueTrack(it)} }
    var draft by remember{mutableStateOf(m.playerLayout)}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Headline("Player layout",28)
        Text("Choose how your now-playing screen looks. Immersive focuses on the current lyric; playback controls stay the same.",color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            PlayerLayout.entries.forEach { layout->
                val selectedLayout=layout==draft
                Column(Modifier.weight(1f).glass(16,if(selectedLayout)1.4f else .7f)
                    .clickable(role=Role.RadioButton){draft=layout}
                    .semantics{selected=selectedLayout}.padding(8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    PlayerLayoutPreview(layout,record,Modifier.fillMaxWidth().aspectRatio(.60f))
                    Text(layout.label,color=if(selectedLayout)Accent else Ink,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
                    if(selectedLayout)Icon(RecordIcons.Done,"Selected",Modifier.size(16.dp),tint=Accent)
                    else Spacer(Modifier.height(16.dp))
                }
            }
        }
        Text(draft.description,color=Muted,fontSize=13.sp)
        TextButton(onClick={m.updatePlayerLayout(draft);onDone()},modifier=Modifier.fillMaxWidth().glass(24,1.3f)) {
            Icon(RecordIcons.Done,null,Modifier.size(20.dp),tint=Accent)
            Spacer(Modifier.width(8.dp))
            Text("Apply layout",color=Accent,fontWeight=FontWeight.Medium)
        }
    }
}

@Composable
private fun PreviewCover(record:Record?,modifier:Modifier) {
    if(record!=null)Cover(record,modifier)
    else Box(modifier.background(Brush.linearGradient(listOf(Color(0xff77738f),Color(0xffc39c85),Color(0xff31384e))))) {
        Box(Modifier.align(Alignment.Center).fillMaxSize(.55f).clip(CircleShape)
            .background(Color.White.copy(alpha=.14f)))
    }
}
@Composable
private fun PlayerLayoutPreview(layout:PlayerLayout,record:Record?,modifier:Modifier) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xff4a4055),Color(0xff141219)))).padding(6.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Icon(RecordIcons.Down,null,Modifier.size(9.dp),tint=Ink)
            Icon(RecordIcons.More,null,Modifier.size(9.dp),tint=Ink)
        }
        Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            when(layout) {
                PlayerLayout.VINYL->{
                    if(record!=null)Vinyl(record,false,Modifier.fillMaxWidth().aspectRatio(1f))
                    else Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape)
                        .background(Color(0xff19171d)).border(1.dp,Muted.copy(alpha=.4f),CircleShape),
                        contentAlignment=Alignment.Center) {
                        PreviewCover(null,Modifier.fillMaxSize(.46f).clip(CircleShape))
                    }
                }
                PlayerLayout.CLASSIC->PreviewCover(record,Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)))
                PlayerLayout.IMMERSIVE->Box(Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp))) {
                    PreviewCover(record,Modifier.fillMaxSize())
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha=.50f)))
                    Column(Modifier.align(Alignment.Center).padding(5.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.fillMaxWidth(.80f).height(5.dp).background(Ink,RoundedCornerShape(2.dp)))
                        Box(Modifier.fillMaxWidth(.55f).height(5.dp).background(Ink,RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            if(layout==PlayerLayout.IMMERSIVE)PreviewCover(record,Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Box(Modifier.fillMaxWidth(.72f).height(4.dp).background(Ink,RoundedCornerShape(2.dp)))
                Box(Modifier.fillMaxWidth(.45f).height(3.dp).background(Muted,RoundedCornerShape(2.dp)))
            }
        }
        if(layout!=PlayerLayout.VINYL)Box(Modifier.fillMaxWidth().height(2.dp).background(Ink.copy(alpha=.22f),RoundedCornerShape(1.dp))) {
            Box(Modifier.fillMaxWidth(.4f).fillMaxHeight().background(Accent))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
            Icon(RecordIcons.Previous,null,Modifier.size(10.dp),tint=Ink)
            Box(Modifier.size(20.dp).clip(CircleShape).background(Ink.copy(alpha=.17f)),contentAlignment=Alignment.Center) {
                Icon(RecordIcons.Play,null,Modifier.size(13.dp),tint=Ink)
            }
            Icon(RecordIcons.Next,null,Modifier.size(10.dp),tint=Ink)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            Icon(RecordIcons.Lyrics,null,Modifier.size(10.dp),tint=Muted)
            Icon(RecordIcons.Album,null,Modifier.size(10.dp),tint=Muted)
            Icon(RecordIcons.Queue,null,Modifier.size(10.dp),tint=Muted)
        }
    }
}
