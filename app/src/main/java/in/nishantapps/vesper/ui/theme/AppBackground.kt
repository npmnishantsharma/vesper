package `in`.nishantapps.vesper.ui.theme

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.*

internal data class StaticBackground(val colors:List<Color>,val angle:Int)

@Composable
internal fun AppBackground(record:Record?,active:Boolean,revision:Long,prepared:PreparedFluid?,
    preferences:BackgroundPreferences,motionEnabled:Boolean,modifier:Modifier=Modifier,busy:Boolean=false) {
    val static=!preferences.mode.fluid
    val visibility=remember { MutableTransitionState(static) }
    visibility.targetState=static
    val dark by animateFloatAsState(if(preferences.mode==BackgroundMode.DARK_LIQUID)1f else 0f,tween(650),label="dark liquid tone")
    val colors=remember(preferences,prepared) { staticBackgroundColors(preferences,prepared?.pigment) }
    var lastStatic by remember { mutableStateOf(StaticBackground(listOf(Night),preferences.angle)) }
    val target=if(static) StaticBackground(colors,preferences.angle) else lastStatic
    SideEffect { if(static)lastStatic=target }
    Box(modifier) {
        InkFluidBackground(record,active,revision,Modifier.fillMaxSize(),motionEnabled,prepared,
            darkAmount=dark,renderingEnabled=!visibility.currentState || !visibility.targetState,busy=busy)
        AnimatedVisibility(visibility,Modifier.fillMaxSize(),enter=fadeIn(tween(650)),exit=fadeOut(tween(650))) {
            Crossfade(target,animationSpec=tween(1200),label="background palette") { value ->
                BackgroundPalette(value.colors,value.angle,Modifier.fillMaxSize())
            }
        }
    }
}

/** Angle is measured clockwise from the positive horizontal axis. */
@Composable
internal fun BackgroundPalette(colors:List<Color>,angle:Int,modifier:Modifier=Modifier) {
    Canvas(modifier) {
        if(colors.size<2)drawRect(colors.firstOrNull() ?: Night)
        else {
            val radians=angle*PI/180.0
            val dx=cos(radians).toFloat();val dy=sin(radians).toFloat()
            val extent=(abs(dx)*size.width+abs(dy)*size.height)/2f
            val vector=Offset(dx*extent,dy*extent)
            drawRect(Brush.linearGradient(colors,start=center-vector,end=center+vector))
        }
    }
}
