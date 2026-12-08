package `in`.nishantapps.vesper.ui.navigation

import `in`.nishantapps.vesper.ui.player.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal fun miniGesture(direction:PlayerGesture?):PlayerGesture?=when(direction) {
    PlayerGesture.NEXT->PlayerGesture.MINI_NEXT
    PlayerGesture.PREVIOUS->PlayerGesture.MINI_PREVIOUS
    PlayerGesture.MINIMIZE->PlayerGesture.DISMISS
    PlayerGesture.EXPAND->PlayerGesture.EXPAND
    else->null
}

/** The hit region stays fixed while the whole glass surface moves.
 * Capture after directional slop in Initial pass, so buttons remain tappable
 * but cannot accidentally click on a swipe. The seek bar owns its own region. */
@Composable
internal fun SwipeableMiniPlayer(
    trackId:String,preferences:PlayerGesturePreferences,
    onGesture:(PlayerGesture)->Unit,onBounds:(Rect)->Unit,
    content:@Composable (Modifier,(Rect)->Unit)->Unit
) {
    val scope=rememberCoroutineScope()
    val action by rememberUpdatedState(onGesture)
    val activeTrackId by rememberUpdatedState(trackId)
    val reportBounds by rememberUpdatedState(onBounds)
    var base by remember{mutableStateOf<Rect?>(null)}
    var seekBounds by remember{mutableStateOf<Rect?>(null)}
    var offset by remember{mutableStateOf(Offset.Zero)}
    var settling by remember{mutableStateOf(false)}
    val directions=remember(preferences){setOf(PlayerGesture.MINI_NEXT,PlayerGesture.MINI_PREVIOUS,
        PlayerGesture.DISMISS,PlayerGesture.EXPAND).filter(preferences::enabled).toSet()}
    // Observe the translation in composition (rather than only in the draw layer)
    // so the refraction mask tracks the glass surface during every animation frame.
    val translatedBounds=base?.translate(offset)
    SideEffect { translatedBounds?.let(reportBounds) }
    Box(Modifier.fillMaxWidth().onGloballyPositioned {
        base=Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))
    }.pointerInput(trackId,directions) {
        if(directions.isEmpty())return@pointerInput
        val threshold=64.dp.toPx()
        val verticalThreshold=52.dp.toPx()
        val slop=viewConfiguration.touchSlop
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            if(settling) {
                down.consume()
                do {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach{it.consume()}
                } while(event.changes.any{it.pressed})
                return@awaitEachGesture
            }
            val origin=base?.topLeft ?: return@awaitEachGesture
            // Slider receives taps and scrubbing exclusively.
            if(seekBounds?.contains(origin+down.position)==true)return@awaitEachGesture
            var locked:PlayerGesture?=null
            var total=Offset.Zero
            var committed=false
            try {
                while(true) {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val change=event.changes.firstOrNull{it.id==down.id} ?: break
                    if(event.changes.any{it.id!=down.id && it.pressed} || change.isConsumed)break
                    total+=change.position-change.previousPosition
                    if(locked==null) {
                        val candidate=miniGesture(swipeDirection(total.x,total.y,slop))
                        if(candidate!=null) {
                            if(candidate !in directions)break
                            locked=candidate
                        }
                    }
                    val gesture=locked
                    if(gesture!=null) {
                        change.consume()
                        val horizontal=gesture==PlayerGesture.MINI_NEXT || gesture==PlayerGesture.MINI_PREVIOUS
                        offset=if(horizontal)Offset(total.x,0f) else Offset(0f,total.y)
                        if(!change.pressed) {
                            val minimum=if(horizontal)threshold else verticalThreshold
                            val valid=miniGesture(swipeDirection(total.x,total.y,minimum))==gesture
                            committed=true
                            settling=true
                            val travelX=size.width.toFloat()+24.dp.toPx()
                            val travelY=size.height.toFloat()+120.dp.toPx()
                            scope.launch {
                                suspend fun move(target:Offset,spec:AnimationSpec<Float>) {
                                    val from=offset
                                    animate(0f,1f,animationSpec=spec){value,_->offset=from+(target-from)*value}
                                }
                                try {
                                    if(!valid) {
                                        move(Offset.Zero,spring(dampingRatio=.76f,stiffness=Spring.StiffnessMedium))
                                    } else {
                                        val destination=when(gesture) {
                                            PlayerGesture.MINI_NEXT->Offset(-travelX,0f)
                                            PlayerGesture.MINI_PREVIOUS->Offset(travelX,0f)
                                            PlayerGesture.DISMISS->Offset(0f,travelY)
                                            else->Offset(0f,-travelY)
                                        }
                                        move(destination,tween(180,easing=FastOutSlowInEasing))
                                        if(activeTrackId==trackId)action(gesture)
                                        if(horizontal) {
                                            offset=-destination
                                            withFrameNanos{}
                                            move(Offset.Zero,spring(dampingRatio=.85f,stiffness=Spring.StiffnessMedium))
                                        }
                                    }
                                } finally {offset=Offset.Zero;settling=false}
                            }
                            break
                        }
                    }
                    if(!change.pressed)break
                }
            } finally {
                if(!committed && offset!=Offset.Zero && !settling) {
                    settling=true
                    scope.launch {
                        val from=offset
                        try { animate(0f,1f,animationSpec=spring(dampingRatio=.76f,stiffness=Spring.StiffnessMedium)){
                            value,_->offset=from*(1f-value)
                        } } finally {offset=Offset.Zero;settling=false}
                    }
                }
            }
        }
    }) {
        content(Modifier.graphicsLayer { translationX=offset.x;translationY=offset.y }) { seekBounds=it }
    }
}
