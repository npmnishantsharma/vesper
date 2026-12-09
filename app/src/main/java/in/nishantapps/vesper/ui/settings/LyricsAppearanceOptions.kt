package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricsAppearanceOptions(m:RoomModel,onDone:()->Unit) {
    var draft by remember{mutableStateOf(m.lyricsAppearance)}
    var focused by remember{mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Headline("Lyrics appearance",28)
        Text("Make lyrics your own. Preview changes before applying.",color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            LyricOption("Full lyrics",!focused,Modifier.weight(1f)){focused=false}
            LyricOption("Current lyric",focused,Modifier.weight(1f)){focused=true}
        }
        LyricsAppearancePreview(draft,focused)
        LyricSection("Font") {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                LyricFont.entries.forEach { font ->
                    LyricOption(font.label,draft.font==font,Modifier.weight(1f)){draft=draft.copy(font=font)}
                }
            }
        }
        LyricSection("Text size · ${draft.size} sp") {
            GlassSlider(value=draft.size.toFloat(),onValueChange={draft=draft.copy(size=it.roundToInt())},
                valueRange=20f..40f,steps=19,modifier=Modifier.semantics{contentDescription="Lyrics text size"})
        }
        LyricSection("Alignment") {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                LyricAlignment.entries.forEach { alignment ->
                    LyricOption(alignment.label,draft.alignment==alignment,Modifier.weight(1f)){draft=draft.copy(alignment=alignment)}
                }
            }
            Text("Auto: start for full lyrics, centered for the current line.",color=Muted,fontSize=11.sp)
        }
        LyricSection("Inactive line blur · ${if(draft.blurTenths==0)"Off" else String.format(java.util.Locale.ROOT,"%.1f dp",draft.blur)}") {
            GlassSlider(value=draft.blur,onValueChange={draft=draft.copy(blurTenths=(it*10).roundToInt())},
                valueRange=0f..4f,modifier=Modifier.semantics{contentDescription="Inactive lyric blur"})
        }
        LyricSection("Highlight color") {
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                LyricHighlight.entries.forEach { option->
                    val selectedOption=draft.highlight==option
                    Row(Modifier.glass(20,if(selectedOption)1.35f else .65f)
                        .clickable(role=Role.RadioButton){draft=draft.copy(highlight=option)}
                        .semantics{selected=selectedOption}.padding(horizontal=10.dp,vertical=9.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(17.dp).clip(CircleShape).background(option.color(Ink,Accent)))
                        Text(option.label,color=if(selectedOption)Accent else Ink,fontSize=12.sp)
                        if(selectedOption)Icon(RecordIcons.Done,null,Modifier.size(14.dp),tint=Accent)
                    }
                }
            }
        }
        LyricSection("Additional lyrics") {
            listOf(Triple("Translation",draft.showTranslation,{v:Boolean->draft=draft.copy(showTranslation=v)}),
                Triple("Romanization",draft.showRomanization,{v:Boolean->draft=draft.copy(showRomanization=v)}),
                Triple("Background vocals",draft.showBackground,{v:Boolean->draft=draft.copy(showBackground=v)})).forEach { (label,enabled,change) ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(label,color=Ink,modifier=Modifier.weight(1f),fontSize=14.sp)
                    Switch(checked=enabled,onCheckedChange=change)
                }
            }
            Text("Shown when the lyric provider supplies them.",color=Muted,fontSize=12.sp)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            GlassActionButton(onClick={draft=LyricsAppearance()},modifier=Modifier.weight(1f)) {
                Text("Reset",color=Ink)
            }
            GlassActionButton(onClick={m.updateLyricsAppearance(draft);onDone()},modifier=Modifier.weight(1.5f)) {
                Icon(RecordIcons.Done,null,Modifier.size(20.dp),tint=Accent)
                Spacer(Modifier.width(6.dp))
                Text("Apply",color=Accent,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun LyricSection(label:String,content:@Composable ColumnScope.()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,color=Ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun LyricOption(label:String,chosen:Boolean,modifier:Modifier=Modifier,onClick:()->Unit) {
    Box(modifier.glass(16,if(chosen)1.3f else .65f)
        .clickable(role=Role.RadioButton,onClick=onClick).semantics{selected=chosen}
        .padding(horizontal=5.dp,vertical=11.dp),contentAlignment=Alignment.Center) {
        Text(label,color=if(chosen)Accent else Ink,fontSize=12.sp,maxLines=1)
    }
}

@Composable
private fun LyricsAppearancePreview(value:LyricsAppearance,focused:Boolean) {
    val color=value.highlight.color(Ink,Accent)
    val align=value.alignment.resolve(focused)
    val size=if(focused)value.focusedSize(false) else value.size
    Column(Modifier.fillMaxWidth().glass(22,.85f).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(!focused)Text("The quiet sky",Modifier.fillMaxWidth().blur(value.blur.dp),color=Ink.copy(alpha=.30f),
            fontSize=size.sp,lineHeight=(size+6).sp,fontFamily=value.font.family,fontWeight=FontWeight.Bold,textAlign=align)
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color=color)){append("Light across ")}
            withStyle(SpanStyle(color=Ink.copy(alpha=.35f))){append("the water")}
        },Modifier.fillMaxWidth(),fontSize=size.sp,lineHeight=(size+6).sp,fontFamily=value.font.family,
            fontWeight=FontWeight.Bold,textAlign=align)
        if(!focused)Text("A new horizon",Modifier.fillMaxWidth().blur(value.blur.dp),color=Ink.copy(alpha=.42f),
            fontSize=size.sp,lineHeight=(size+6).sp,fontFamily=value.font.family,fontWeight=FontWeight.Bold,textAlign=align)
    }
}
