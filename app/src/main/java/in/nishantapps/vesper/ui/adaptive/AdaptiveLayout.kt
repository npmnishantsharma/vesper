package `in`.nishantapps.vesper.ui.adaptive

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val LocalAdaptiveLayout=compositionLocalOf { FullRoomPane() }

/** Remote/keyboard focus is visible without changing touch appearance. */
internal fun Modifier.adaptiveFocusOutline(radius:Int=16):Modifier=composed {
    var focused by remember { mutableStateOf(false) }
    val remote=LocalAdaptiveLayout.current.remoteInput
    this.onFocusChanged { focused=it.isFocused }
        .then(if(focused && remote)Modifier.border(2.dp,Color.White,RoundedCornerShape(radius.dp)) else Modifier)
}
