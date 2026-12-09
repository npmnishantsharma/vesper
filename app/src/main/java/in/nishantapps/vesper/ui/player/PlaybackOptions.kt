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
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackOptions(m: RoomModel,onChoosePreset:()->Unit) {
    val audio=m.soundSettings
    LaunchedEffect(Unit){while(true){m.refreshDeviceEq();delay(2000)}}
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
        DeviceEqualizerOptions(m)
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
        SoundSwitch("Volume normalization","Balances loudness with slow, silence-gated attenuation.",audio.normalization) {
            m.updateSoundSettings(audio.copy(normalization=it))
        }
        if(audio.normalization) {
            Text("Normalization strength",color=Ink,fontSize=14.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                LevelingTarget.entries.forEach { target ->
                    GlassChoiceChip(selected=audio.levelingTarget==target,
                        onClick={m.updateSoundSettings(audio.copy(levelingTarget=target))},
                        label={Text(target.label,fontSize=12.sp)},modifier=Modifier.weight(1f))
                }
            }
            Text("Never boosts quiet audio. Slow gain changes preserve dynamics; linked peak protection reduces clipping. Works on decoded streams and local audio.",color=Muted,fontSize=12.sp)
        }
        SoundSwitch("Skip silence","Skip silent portions of decoded audio.",audio.skipSilence) {
            m.updateSoundSettings(audio.copy(skipSilence=it))
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text("Crossfade",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        Text(if(audio.crossfadeSeconds<=0)"Off · gapless playlist mode"
            else if(audio.adaptiveCrossfade)"Adaptive · up to ${audio.crossfadeSeconds}s"
            else "Fades ${audio.crossfadeSeconds}s into the next track",color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(0,3,6,9,12).forEach { seconds ->
                GlassChoiceChip(selected=audio.crossfadeSeconds==seconds,onClick={m.updateSoundSettings(audio.copy(crossfadeSeconds=seconds))},
                    label={Text(if(seconds==0)"Off" else "${seconds}s",fontSize=12.sp)},modifier=Modifier.weight(1f))
            }
        }
        if(audio.crossfadeSeconds>0)SoundSwitch("Adaptive crossfade","Analyze available audio edges and choose a shorter or longer transition.",audio.adaptiveCrossfade) {
            m.updateSoundSettings(audio.copy(adaptiveCrossfade=it))
        }
        if(audio.adaptiveCrossfade && audio.crossfadeSeconds>0)Text("Local and downloaded audio can be analyzed. Unavailable analysis uses a short overlap; consecutive album tracks and skip silence use native transitions.",color=Muted,fontSize=12.sp)
        Text("Gapless mode preloads the next track and preserves supported encoder delay and padding. Crossfade overlaps buffered tracks; if the next track is not ready, playback continues normally. Network stalls and incompatible formats can still cause gaps.",color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text("Playback speed · ${"%.2f".format(m.playbackSpeed)}×",color=Ink)
        GlassSlider(value=m.playbackSpeed,onValueChange={m.setAudioSettings(it,m.playbackPitch)},valueRange=.5f..2f,steps=5,description="Playback speed")
        Text("Pitch · ${"%.2f".format(m.playbackPitch)}×",color=Ink)
        GlassSlider(value=m.playbackPitch,onValueChange={m.setAudioSettings(m.playbackSpeed,it)},valueRange=.75f..1.25f,steps=3,description="Pitch")
        GlassActionButton(onClick={m.setAudioSettings(1f,1f);m.updateSoundSettings(AudioPreferences())}) { Text(if(m.activeDeviceEq!=null)"Reset audio & current EQ" else "Reset audio settings") }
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
private fun DeviceEqualizerOptions(m:RoomModel) {
    SoundSwitch("Per-device equalizer","Remember EQ separately for your audio outputs.",m.deviceEqEnabled,m::enableDeviceEq)
    if(!m.deviceEqEnabled)return
    var menu by remember{mutableStateOf(false)}
    val active=m.activeDeviceEq
    val selection=m.deviceEqSelection
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(active?.label ?: "Default EQ",color=Ink,fontSize=15.sp)
            Text(if(active==null)"Using default settings" else if(active.key in m.deviceEqProfiles)"Saved device profile" else "Inherits default until edited",
                color=Muted,fontSize=12.sp)
        }
        Box {
            GlassActionButton(onClick={menu=true}){Text(if(selection==AUTO_EQ_ROUTE)"Automatic" else if(selection==DEFAULT_EQ_ROUTE)"Default" else "Manual")}
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                DropdownMenuItem(text={Text("Automatic routing")},onClick={m.selectDeviceEq(AUTO_EQ_ROUTE);menu=false})
                DropdownMenuItem(text={Text("Default EQ")},onClick={m.selectDeviceEq(DEFAULT_EQ_ROUTE);menu=false})
                m.deviceEqSnapshot.connected.forEach{route->
                    DropdownMenuItem(text={Text(route.label+(if(route.shared)" (shared)" else ""))},
                        onClick={m.selectDeviceEq(route.key);menu=false})
                }
            }
        }
    }
    if(selection==AUTO_EQ_ROUTE && m.deviceEqSnapshot.automatic==null)Text(
        if(android.os.Build.VERSION.SDK_INT<33)"Automatic media routing requires Android 13+. Select an attached output manually."
        else "No single recognized media route. Default EQ is active; you can choose a connected output manually.",
        color=Muted,fontSize=12.sp)
    if(selection!=AUTO_EQ_ROUTE && selection!=DEFAULT_EQ_ROUTE && active==null)
        Text("Selected output is disconnected. Default EQ is active.",color=Muted,fontSize=12.sp)
    if(active?.shared==true)Text("Android did not expose a stable device identifier. Similar outputs share this profile.",color=Muted,fontSize=12.sp)
    if(active!=null && active.key in m.deviceEqProfiles)
        GlassActionButton(onClick=m::resetDeviceEq){Text("Forget this device EQ")}
    Text("Only EQ enablement, preset and bands are device-specific. Balance, normalization and crossfade remain global.",color=Muted,fontSize=12.sp)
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
