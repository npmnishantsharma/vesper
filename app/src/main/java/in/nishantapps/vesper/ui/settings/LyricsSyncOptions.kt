package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.lyrics.*
import `in`.nishantapps.vesper.ui.components.*
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun LyricsSyncOptions(m:RoomModel) {
    val context=LocalContext.current
    val state by m.lyricModelDownload.collectAsState()
    val installed=remember(state.active,state.message){LyricModelPack.installed(context)}
    val supported=Build.VERSION.SDK_INT>=29 && Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a")
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Headline("Lyrics synchronization",27)
        Text("Provider word timings always take priority.",color=Muted,fontSize=13.sp)
        LyricSyncMode.entries.forEach { mode ->
            Row(Modifier.fillMaxWidth().glass(18).clickable{m.updateLyricMode(mode)}.padding(12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(mode.label,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                    Text(mode.description,color=Muted,fontSize=12.sp)
                }
                RadioButton(selected=m.lyricMode==mode,onClick=null,modifier=Modifier.padding(start=8.dp))
            }
        }
        HorizontalDivider(color=Ink.copy(alpha=.10f))
        Text("Optional English AI model",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        Text(if(installed)"Installed · INT8 Zipformer (about 44 MB)"
            else "Optional one-time download · about 44 MB from Hugging Face.",color=Muted,fontSize=12.sp)
        if(!supported)Text("AI requires a compatible ARM64 device on Android 10 or later. Lightweight mode works without it.",color=Muted,fontSize=12.sp)
        if(state.active) {
            val progress=(state.received.toFloat()/LyricModelPack.totalBytes).coerceIn(0f,1f)
            LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
            Text("Downloading · "+(progress*100).toInt()+"%  ·  "+(state.received/1000000)+" / 44 MB",color=Muted,fontSize=12.sp)
            TextButton(onClick=m::cancelLyricModelDownload,modifier=Modifier.fillMaxWidth()){Text("Cancel download")}
        } else if(!installed) {
            TextButton(enabled=supported,onClick=m::downloadLyricModel,modifier=Modifier.fillMaxWidth()) {
                Text(if(state.message!=null)"Retry download" else "Download AI model")
            }
        }
        state.message?.let{Text(it,color=Muted,fontSize=12.sp)}
        Text("AI is experimental. Runs only while lyrics are visible and music is playing at normal speed, with sufficient memory and a cool device. Automatically falls back during battery saver, low battery, buffering, heat or slow inference. Plain lyrics remain plain. Audio stays on the device.",color=Muted,fontSize=12.sp)
    }
}
