package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PlaybackOptions(m: RoomModel) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Text("Playback speed · ${"%.2f".format(m.playbackSpeed)}×",color=Ink)
        Slider(value=m.playbackSpeed,onValueChange={m.setAudioSettings(it,m.playbackPitch)},valueRange=.5f..2f,steps=5)
        Text("Pitch · ${"%.2f".format(m.playbackPitch)}×",color=Ink)
        Slider(value=m.playbackPitch,onValueChange={m.setAudioSettings(m.playbackSpeed,it)},valueRange=.75f..1.25f,steps=3)
        TextButton(onClick={m.setAudioSettings(1f,1f)}) { Text("Reset audio settings") }
        Text("Applies to native audio playback only.",color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text("Sleep timer",color=Ink,fontSize=17.sp)
        Text(if(m.sleepSeconds>0) "${m.sleepSeconds/60}m ${m.sleepSeconds%60}s remaining" else "Off",color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(15,30,60).forEach { minutes ->
                OutlinedButton(onClick={m.startSleepTimer(minutes)},modifier=Modifier.weight(1f)) { Text("${minutes}m") }
            }
        }
        if(m.sleepSeconds>0) TextButton(onClick={m.startSleepTimer(0)}) { Text("Cancel timer") }
    }
}
