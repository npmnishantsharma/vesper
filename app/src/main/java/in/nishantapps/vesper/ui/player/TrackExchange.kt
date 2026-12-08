package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.model.Record
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.*

internal data class DiscMotion(val x:Float,val y:Float,val rotation:Float)

/** Signed position along the transition: negative left, positive right.
 * A downward curve and matching rolling angle keep both sides symmetric. */
internal fun discMotion(stage:Float,width:Float,height:Float,vinyl:Boolean):DiscMotion {
    val x=stage*width*1.12f
    val y=if(vinyl)stage*stage*height*.44f else 0f
    val rotation=if(vinyl)x/(min(width,height)/2f).coerceAtLeast(1f)*180f/PI.toFloat() else 0f
    return DiscMotion(x,y,rotation)
}

private data class ArtworkFrame(val id:String,val record:Record)
private data class TextFrame(val id:String,val title:String,val artist:String)

@Composable
internal fun TrackArtworkExchange(id:String,record:Record,direction:Int,vinyl:Boolean,modifier:Modifier,
    dragX:Float,content:@Composable (Record)->Unit) {
    // Keep outgoing artwork immutable while the next track enters.
    AnimatedContent(targetState=ArtworkFrame(id,record),contentKey={it.id},modifier=modifier,
        transitionSpec={
            fadeIn(tween(380,delayMillis=50)) togetherWith fadeOut(tween(350)) using SizeTransform(clip=false)
        },label="artwork exchange") { frame ->
        val stage by transition.animateFloat(transitionSpec={tween(460,easing=FastOutSlowInEasing)},label="rolling disc") {
            when(it) {
                EnterExitState.PreEnter->1f
                EnterExitState.Visible->0f
                EnterExitState.PostExit->-1f
            }
        }
        // Hold a single direction for an in-flight entry/exit; button presses
        // cannot reverse artwork that is already rolling off the screen.
        val sign=remember(frame.id,transition.targetState){direction}
        Box(Modifier.fillMaxSize().graphicsLayer {
            val motion=discMotion(stage*sign,size.width,size.height,vinyl)
            val drag=dragX.coerceIn(-size.width,size.width)
            val dragMotion=discMotion(drag/(size.width*1.12f).coerceAtLeast(1f),size.width,size.height,vinyl)
            translationX=motion.x+drag
            translationY=motion.y+dragMotion.y
            rotationZ=motion.rotation+dragMotion.rotation
        },contentAlignment=Alignment.Center) { content(frame.record) }
    }
}

@Composable
internal fun TrackTextExchange(id:String,title:String,artist:String,direction:Int,content:@Composable (String,String)->Unit) {
    AnimatedContent(targetState=TextFrame(id,title,artist),contentKey={it.id},modifier=Modifier.fillMaxWidth(),
        transitionSpec={
            (slideInHorizontally(tween(350,easing=FastOutSlowInEasing)){it*direction/3}+fadeIn(tween(260))) togetherWith
                (slideOutHorizontally(tween(250)){ -it*direction/3 }+fadeOut(tween(180))) using SizeTransform(clip=true)
        },label="track details exchange") { frame -> content(frame.title,frame.artist) }
}
