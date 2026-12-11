package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.theme.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun BackgroundSettings(initial:BackgroundPreferences,pigment:FluidPigment?,onApply:(BackgroundPreferences)->Unit) {
    var draft by remember { mutableStateOf(initial) }
    var selectedStop by remember { mutableIntStateOf(0) }
    val preview=remember(draft,pigment) {
        if(draft.mode.fluid) {
            val source=pigment?.colors?.toList().orEmpty().ifEmpty {
                listOf(0xff453649.toInt(),0xff262332.toInt(),0xff131119.toInt())
            }
            (source.map {
                liquidPreviewColor(it,draft.mode==BackgroundMode.DARK_LIQUID)
            }+Color.Black)
        } else staticBackgroundColors(draft,pigment)
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal=16.dp).padding(bottom=20.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Background",color=Ink,fontSize=24.sp,fontWeight=FontWeight.Medium)
        Box(Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(18.dp))) {
            BackgroundPalette(preview,draft.angle,Modifier.matchParentSize())
            Row(Modifier.align(Alignment.BottomCenter).padding(10.dp).glass(18).padding(9.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(RecordIcons.Home,null,tint=Ink,modifier=Modifier.size(18.dp))
                Icon(RecordIcons.Search,null,tint=Ink,modifier=Modifier.size(18.dp))
                Icon(RecordIcons.Library,null,tint=Ink,modifier=Modifier.size(18.dp))
                Icon(RecordIcons.Settings,null,tint=Accent,modifier=Modifier.size(18.dp))
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Full glass refraction",color=Ink,fontSize=15.sp)
                Text("Original live backdrop blur and lens. Higher GPU usage.",color=Muted,fontSize=12.sp)
            }
            Switch(draft.fullRefraction,{draft=draft.copy(fullRefraction=it)})
        }
        Text("Color preview",color=Muted,fontSize=11.sp)
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            BackgroundMode.entries.forEach { mode ->
                val selected=draft.mode==mode
                val swatches=if(mode.fluid) {
                    val samples=pigment?.colors?.toList().orEmpty().ifEmpty { draft.gradient }
                    samples.map { liquidPreviewColor(it,mode==BackgroundMode.DARK_LIQUID) }
                } else staticBackgroundColors(draft.copy(mode=mode),pigment)
                Row(Modifier.fillMaxWidth().glass(16,if(selected)1.4f else .65f)
                    .clickable(role=Role.RadioButton){draft=draft.copy(mode=mode)}
                    .semantics { this.selected=selected }
                    .padding(10.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))) {
                        BackgroundPalette(swatches,draft.angle,Modifier.matchParentSize())
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Text(mode.label,color=if(selected)Accent else Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
                        Text(mode.description,color=Muted,fontSize=11.sp,lineHeight=15.sp)
                    }
                    if(selected)Icon(RecordIcons.Done,"Selected",Modifier.size(22.dp),tint=Accent)
                }
            }
        }
        if(draft.mode==BackgroundMode.SOLID) {
            Text("Solid color",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
            BackgroundColorEditor(draft.solid) { draft=draft.copy(solid=it) }
        }
        if(draft.mode==BackgroundMode.GRADIENT) {
            val index=selectedStop.coerceIn(0,draft.gradient.lastIndex)
            val colors=draft.gradient
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("Gradient colors · ${colors.size}",Modifier.weight(1f),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
                GlassIcon(RecordIcons.AddWidget,"Add gradient color",size=38) {
                    draft=draft.copy(gradient=colors.toMutableList().apply { add(index+1,colors[index]) })
                    selectedStop=index+1
                }
            }
            val stopsScroll=rememberLazyListState()
            LaunchedEffect(index,colors.size) {
                if(index !in stopsScroll.layoutInfo.visibleItemsInfo.map { it.index })
                    stopsScroll.animateScrollToItem(index)
            }
            LazyRow(state=stopsScroll,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                itemsIndexed(colors) { i,color ->
                    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(Color(color))
                            .border(if(index==i)2.dp else 1.dp,if(index==i)Ink else Ink.copy(alpha=.22f),CircleShape)
                            .clickable { selectedStop=i }.semantics { selected=index==i })
                        Text((i+1).toString(),fontSize=11.sp,color=if(index==i)Accent else Muted)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Color ${index+1}",color=Muted,fontSize=12.sp)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    GlassActionButton(enabled=index>0,onClick={
                        val reordered=colors.toMutableList()
                        java.util.Collections.swap(reordered,index,index-1)
                        draft=draft.copy(gradient=reordered)
                        selectedStop=index-1
                    }){Text("Left")}
                    GlassActionButton(enabled=index<colors.lastIndex,onClick={
                        val reordered=colors.toMutableList()
                        java.util.Collections.swap(reordered,index,index+1)
                        draft=draft.copy(gradient=reordered)
                        selectedStop=index+1
                    }){Text("Right")}
                    GlassActionButton(enabled=colors.size>2,onClick={
                        draft=draft.copy(gradient=colors.toMutableList().apply { removeAt(index) })
                        selectedStop=index.coerceAtMost(draft.gradient.lastIndex)
                    }){Text("Remove")}
                }
            }
            key(index) {
                BackgroundColorEditor(colors[index]) { value ->
                    draft=draft.copy(gradient=draft.gradient.toMutableList().apply { this[index]=value })
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Gradient angle",Modifier.weight(1f),color=Ink,fontSize=14.sp)
                Text("${draft.angle}°",color=Accent,fontSize=13.sp)
            }
            GlassSlider(draft.angle.toFloat(),{draft=draft.copy(angle=it.roundToInt())},valueRange=0f..360f)
        }
        if(!draft.mode.fluid)Text("Light colors are gently darkened to keep text and controls readable.",
            color=Muted,fontSize=12.sp,lineHeight=17.sp)
        GlassActionButton(onClick={onApply(draft)},modifier=Modifier.fillMaxWidth()) {
            Icon(RecordIcons.Done,null,Modifier.size(20.dp),tint=Accent)
            Spacer(Modifier.width(8.dp))
            Text("Apply background",color=Accent,fontWeight=FontWeight.Medium)
        }
    }
}

@Composable
private fun BackgroundColorEditor(value:Int,onChange:(Int)->Unit) {
    // Keep an unfinished hexadecimal edit intact until it becomes a valid RGB color.
    var text by remember { mutableStateOf(backgroundHex(value)) }
    LaunchedEffect(value) {
        if(parseBackgroundHex(text)!=value)text=backgroundHex(value)
    }
    val color=Color(value)
    Column(Modifier.fillMaxWidth().glass(18,.65f).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(color)
                .border(1.dp,Ink.copy(alpha=.3f),RoundedCornerShape(12.dp)))
            GlassTextField(value=text,onValueChange={
                text=it.take(7)
                parseBackgroundHex(text)?.let(onChange)
            },modifier=Modifier.weight(1f),label={Text("HEX color")},
                singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
                isError=parseBackgroundHex(text)==null)
        }
        fun change(r:Int,g:Int,b:Int) {
            val next=0xff000000.toInt() or (r shl 16) or (g shl 8) or b
            text=backgroundHex(next)
            onChange(next)
        }
        val r=value shr 16 and 255;val g=value shr 8 and 255;val b=value and 255
        BackgroundChannel("Red",r,Color(0xffd98080)){change(it,g,b)}
        BackgroundChannel("Green",g,Color(0xff81c895)){change(r,it,b)}
        BackgroundChannel("Blue",b,Color(0xff83aef0)){change(r,g,it)}
    }
}

@Composable
private fun BackgroundChannel(label:String,value:Int,tint:Color,onChange:(Int)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,color=Muted,fontSize=12.sp,modifier=Modifier.width(46.dp))
        GlassSlider(value.toFloat(),{onChange(it.roundToInt())},modifier=Modifier.weight(1f),
            valueRange=0f..255f,tint=tint)
        Text(value.toString(),color=Ink,fontSize=12.sp,modifier=Modifier.width(30.dp))
    }
}

private fun liquidPreviewColor(value:Int,dark:Boolean):Color {
    val pigment=lerp(Color(value),Color.Black,.38f)
    return if(dark)Color(darkLiquidColor(pigment.toArgb())) else pigment
}
