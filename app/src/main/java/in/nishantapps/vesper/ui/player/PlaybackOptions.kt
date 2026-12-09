package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.playback.audio.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun PlaybackOptions(m: RoomModel,onChoosePreset:()->Unit) {
    val audio=m.soundSettings
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Text("Streaming quality",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            QualityPreference.entries.forEach { q ->
                GlassChoiceChip(selected=audio.quality==q,onClick={m.updateSoundSettings(audio.copy(quality=q))},
                    label={Text(q.label,fontSize=12.sp)},modifier=Modifier.weight(1f))
            }
        }
        Text("Automatic uses data saver on metered networks. Quality applies when a new stream is prepared; availability depends on the source.",color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        SoundSwitch("Equalizer","Five-band tone adjustment",audio.equalizer) {
            m.updateSoundSettings(audio.copy(equalizer=it))
        }
        if(audio.equalizer) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("Preset",Modifier.weight(1f),color=Muted)
                GlassActionButton(onClick=onChoosePreset) { Text(audio.preset.label) }
            }
            eqFrequencies.forEachIndexed { i,hz ->
                val gain=audio.bands.getOrElse(i){0}
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(if(hz>=1000)"${hz/1000} kHz" else "$hz Hz",Modifier.width(63.dp),fontSize=12.sp,color=Muted)
                    GlassSlider(value=gain.toFloat(),onValueChange={v->
                        m.updateSoundSettings(audio.copy(preset=EqPreset.CUSTOM,bands=audio.bands.toMutableList().apply { this[i]=v.toInt() }))
                    },modifier=Modifier.weight(1f),valueRange=-6f..6f,steps=11,description="Equalizer $hz Hz")
                    Text("${if(gain>0)"+" else ""}$gain dB",Modifier.width(48.dp),fontSize=11.sp,color=Muted)
                }
            }
            Text("Automatic headroom prevents excessive gain.",color=Muted,fontSize=11.sp)
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text("Stereo balance",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        val (left,right)=stereoGains(audio.balance)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text("L · ${(left*100).roundToInt()}%",color=Ink,fontSize=13.sp)
            Text(if(audio.balance==0)"Centered" else if(audio.balance<0)"Left" else "Right",color=Muted,fontSize=12.sp)
            Text("R · ${(right*100).roundToInt()}%",color=Ink,fontSize=13.sp)
        }
        GlassSlider(value=audio.balance.toFloat(),onValueChange={m.updateSoundSettings(audio.copy(balance=it.roundToInt()))},
            valueRange=-100f..100f,description="Stereo balance")
        GlassActionButton(onClick={m.updateSoundSettings(audio.copy(balance=0))},enabled=audio.balance!=0,
            modifier=Modifier.align(Alignment.CenterHorizontally)) { Text("Center balance") }
        Text("Adjusts Vesper's stereo output only. Mono audio and multichannel tracks are unchanged.",color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        SoundSwitch("Volume leveling","Gently reduces loud passages without boosting quiet audio.",audio.normalization) {
            m.updateSoundSettings(audio.copy(normalization=it))
        }
        SoundSwitch("Skip silence","Skip silent portions of decoded audio.",audio.skipSilence) {
            m.updateSoundSettings(audio.copy(skipSilence=it))
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text("Crossfade",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        Text(if(audio.crossfadeSeconds<=0)"Off · gapless playlist mode"
            else "Fades ${audio.crossfadeSeconds}s into the next track",color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(0,3,6,9,12).forEach { seconds ->
                GlassChoiceChip(selected=audio.crossfadeSeconds==seconds,onClick={m.updateSoundSettings(audio.copy(crossfadeSeconds=seconds))},
                    label={Text(if(seconds==0)"Off" else "${seconds}s",fontSize=12.sp)},modifier=Modifier.weight(1f))
            }
        }
        Text("Gapless mode preloads the next track and preserves supported encoder delay and padding. Crossfade overlaps buffered tracks; if the next track is not ready, playback continues normally. Network stalls and incompatible formats can still cause gaps.",color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text("Playback speed · ${"%.2f".format(m.playbackSpeed)}×",color=Ink)
        GlassSlider(value=m.playbackSpeed,onValueChange={m.setAudioSettings(it,m.playbackPitch)},valueRange=.5f..2f,steps=5,description="Playback speed")
        Text("Pitch · ${"%.2f".format(m.playbackPitch)}×",color=Ink)
        GlassSlider(value=m.playbackPitch,onValueChange={m.setAudioSettings(m.playbackSpeed,it)},valueRange=.75f..1.25f,steps=3,description="Pitch")
        GlassActionButton(onClick={m.setAudioSettings(1f,1f);m.updateSoundSettings(AudioPreferences())}) { Text("Reset audio settings") }
        if(FeatureFlags.SLEEP_TIMER) {
            HorizontalDivider(color=Ink.copy(alpha=.08f))
            Text("Sleep timer",color=Ink,fontSize=17.sp)
            Text(if(m.sleepSeconds>0) "${m.sleepSeconds/60}m ${m.sleepSeconds%60}s remaining" else "Off",color=Muted,fontSize=13.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(15,30,60).forEach { minutes ->
                    GlassActionButton(onClick={m.startSleepTimer(minutes)},modifier=Modifier.weight(1f)) { Text("${minutes}m") }
                }
            }
            if(m.sleepSeconds>0) GlassActionButton(onClick={m.startSleepTimer(0)}) { Text("Cancel timer") }
        }
    }
}

@Composable
private fun SoundSwitch(title:String,detail:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp)) {
            Text(title,color=Ink,fontSize=15.sp)
            Text(detail,color=Muted,fontSize=12.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange)
    }
}
