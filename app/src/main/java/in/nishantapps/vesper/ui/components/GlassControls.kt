package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun GlassActionButton(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    content:@Composable RowScope.()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,
        spring(dampingRatio=.8f,stiffness=Spring.StiffnessMedium),label="glass button press")
    Row(modifier.heightIn(min=44.dp).graphicsLayer {
        alpha=if(enabled)1f else .4f
        scaleX=1f-.025f*amount;scaleY=1f-.025f*amount
    }.glass(20,.85f+amount*.4f)
        .adaptiveFocusOutline(20).clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClick=onClick)
        .padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.Center) {
        CompositionLocalProvider(LocalContentColor provides Ink,LocalTextStyle provides TextStyle(
            fontSize=14.sp,fontWeight=FontWeight.Medium)) { content() }
    }
}

@Composable
internal fun GlassChoiceChip(selected:Boolean,onClick:()->Unit,label:@Composable ()->Unit,
    modifier:Modifier=Modifier,leadingIcon:(@Composable ()->Unit)?=null) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,spring(),label="glass choice press")
    val accent=Accent
    Row(modifier.heightIn(min=42.dp).glass(18,if(selected)1.35f else .65f)
        .background(accent.copy(alpha=if(selected).14f else .025f+amount*.07f))
        .adaptiveFocusOutline(18).clickable(interactionSource=interaction,indication=null,role=Role.RadioButton,onClick=onClick)
        .semantics{this.selected=selected}.padding(horizontal=10.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides if(selected)accent else Ink,
            LocalTextStyle provides TextStyle(fontSize=13.sp,fontWeight=FontWeight.Medium)) {
            if(leadingIcon!=null){leadingIcon();Spacer(Modifier.width(6.dp))}
            label()
        }
    }
}

@Composable
internal fun GlassTextField(value:String,onValueChange:(String)->Unit,modifier:Modifier=Modifier,
    singleLine:Boolean=false,label:(@Composable ()->Unit)?=null,placeholder:(@Composable ()->Unit)?=null,
    leadingIcon:(@Composable ()->Unit)?=null,trailingIcon:(@Composable ()->Unit)?=null,
    minLines:Int=1,maxLines:Int=if(singleLine)1 else Int.MAX_VALUE,
    keyboardOptions:KeyboardOptions=KeyboardOptions.Default,isError:Boolean=false) {
    val color=if(isError)Color(0xffffaaa8) else Ink
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(label!=null)CompositionLocalProvider(LocalContentColor provides Muted,
            LocalTextStyle provides TextStyle(fontSize=12.sp)){label()}
        BasicTextField(value,onValueChange,Modifier.fillMaxWidth().glass(18,if(isError)1.4f else .85f),
            singleLine=singleLine,minLines=minLines,maxLines=maxLines,keyboardOptions=keyboardOptions,
            textStyle=TextStyle(color=color,fontSize=15.sp),cursorBrush=SolidColor(Accent),
            decorationBox={field->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=13.dp,vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalContentColor provides Muted,LocalTextStyle provides TextStyle(fontSize=14.sp)) {
                        if(leadingIcon!=null){leadingIcon();Spacer(Modifier.width(9.dp))}
                        Box(Modifier.weight(1f)) {
                            if(value.isEmpty() && placeholder!=null)placeholder()
                            field()
                        }
                        if(trailingIcon!=null)trailingIcon()
                    }
                }
            })
    }
}

@Composable
internal fun GlassSlider(value:Float,onValueChange:(Float)->Unit,modifier:Modifier=Modifier,
    valueRange:ClosedFloatingPointRange<Float> =0f..1f,steps:Int=0,tint:Color=Accent,description:String="Adjustment") {
    LiquidGlassSeekBar(value,onValueChange,{},true,modifier,
        valueRange=valueRange,steps=steps,tint=tint,description=description)
}
