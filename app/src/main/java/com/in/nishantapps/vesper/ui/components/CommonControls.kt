package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.core.model.*

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun Primary(label:String,icon:ImageVector=RecordIcons.Play,modifier:Modifier=Modifier,onClick:()->Unit) {
    Row(modifier.height(54.dp).glass(28,1.5f).clickable(role=Role.Button,onClick=onClick).padding(horizontal=17.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,tint=Ink,modifier=Modifier.size(22.dp));Spacer(Modifier.width(10.dp))
        Text(label,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}
@Composable
internal fun RecordRow(r:Record,subtitle:String,onClick:()->Unit,title:String=r.title){
    Row(Modifier.fillMaxWidth().height(74.dp).glass(19).clickable(onClick=onClick).padding(8.dp),verticalAlignment=Alignment.CenterVertically){
        Cover(r,Modifier.size(58.dp).clip(RoundedCornerShape(9.dp)))
        Column(Modifier.weight(1f).padding(horizontal=12.dp)){Text(title,color=Ink,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis);Text(subtitle,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
        Icon(RecordIcons.Chevron,null,tint=Muted)
    }
}
