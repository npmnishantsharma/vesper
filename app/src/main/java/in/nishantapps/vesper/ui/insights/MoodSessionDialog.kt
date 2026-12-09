package `in`.nishantapps.vesper.ui.insights

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.playback.insights.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
internal fun MoodSessionDialog(m:RoomModel,mood:SessionMood,onDismiss:()->Unit) {
    var minutes by remember{mutableIntStateOf(30)}
    var online by remember{mutableStateOf(true)}
    var loading by remember{mutableStateOf(false)}
    var result by remember{mutableStateOf<MoodSession?>(null)}
    var error by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun generate() {
        loading=true;error=false;result=null
        scope.launch {
            try {result=m.createMoodSession(mood,minutes,online)}
            catch(cancel:CancellationException){throw cancel}
            catch(_:Exception){error=true}
            finally{loading=false}
        }
    }
    Dialog(onDismissRequest=onDismiss) {
        Surface(shape=RoundedCornerShape(28.dp),color=Night,modifier=Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().heightIn(max=580.dp).padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(mood.label+" session",fontSize=25.sp,fontWeight=FontWeight.SemiBold,color=Color(mood.color))
                        Text(mood.description,color=Muted,fontSize=12.sp)
                    }
                    GlassIcon(RecordIcons.Close,"Close",size=36,onClick=onDismiss)
                }
                Text("Target playlist length",color=Ink,fontSize=14.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    listOf(15,30,60).forEach{length->FilterChip(selected=minutes==length,enabled=!loading,
                        onClick={minutes=length;result=null},label={Text("$length min")})}
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Fetch online mood picks",color=Ink,fontSize=14.sp)
                        Text("Adds tracks from matching provider categories.",color=Muted,fontSize=11.sp)
                    }
                    Switch(checked=online,onCheckedChange={online=it;result=null},enabled=!loading)
                }
                GlassActionButton(onClick={generate()},enabled=!loading,modifier=Modifier.fillMaxWidth()) {
                    Text(if(loading)"Finding matching music…" else if(result!=null)"Regenerate session" else "Build session")
                }
                if(loading)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
                if(error)Text("Couldn't create the session. Try again.",color=Muted,fontSize=13.sp)
                result?.let { session ->
                    val record=session.record
                    if(record.tracks.isEmpty())Text("No matching tracks fit this session yet. Tag songs in their menus, try a longer session, or enable online picks.",color=Muted,fontSize=13.sp)
                    else {
                        Text("${record.tracks.size} songs · "+(if(session.hasUnknownDuration)"~" else "")+
                            "${(session.estimatedSeconds+30)/60} min · ${session.providerTracks} online mood picks",color=Muted,fontSize=12.sp)
                        if(session.hasUnknownDuration)Text("Unknown song lengths are estimated at 3 minutes.",color=Muted,fontSize=11.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            GlassActionButton(onClick={onDismiss();m.play(record)},modifier=Modifier.weight(1f)){Text("Play")}
                            GlassActionButton(onClick={m.saveMix(record)},modifier=Modifier.weight(1f)){Text("Save playlist")}
                        }
                        LazyColumn(Modifier.weight(1f,fill=false)) {
                            itemsIndexed(record.tracks,key={_,t->t.id}) { index,t ->
                                Row(Modifier.fillMaxWidth().clickable{onDismiss();m.play(record,index)}.padding(vertical=7.dp),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                    Cover(SongMenuTarget(record,t).song,Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)))
                                    Column(Modifier.weight(1f)) {
                                        Text(t.title,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=13.sp)
                                        Text(t.artist.orEmpty(),color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=11.sp)
                                    }
                                    Icon(RecordIcons.Play,null,tint=Muted,modifier=Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }
                if(result==null && !loading)Text("Your saved tags and recent history rank songs locally.",color=Muted,fontSize=11.sp)
            }
        }
    }
}
