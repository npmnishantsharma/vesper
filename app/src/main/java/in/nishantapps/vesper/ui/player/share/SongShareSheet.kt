package `in`.nishantapps.vesper.ui.player.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.isRemoteTrack
import `in`.nishantapps.vesper.ui.components.RecordIcons

internal fun songShareLink(song:Record,position:Long,atTime:Boolean):String? {
    val id=song.tracks.singleOrNull()?.takeIf{it.isRemoteTrack}?.id?.removePrefix("yt-track-") ?: return null
    if(!id.matches(Regex("[A-Za-z0-9_-]{11}")))return null
    return "https://music.youtube.com/watch?v=$id"+if(atTime && position>=1000)"&t=${position/1000}s" else ""
}

internal data class ClipShareTarget(val component:ComponentName,val story:Boolean=false)
private data class ShareDestination(val label:String,val component:ComponentName,val video:Boolean,val story:Boolean=false)

private fun discoverShareDestinations(context:Context,hasLink:Boolean):List<ShareDestination> {
    val pm=context.packageManager
    fun targets(action:String,mime:String,video:Boolean,story:Boolean=false):List<ShareDestination> {
        val probe=Intent(action).setType(mime)
        if(story)probe.setPackage("com.instagram.android")
        return pm.queryIntentActivities(probe,PackageManager.MATCH_DEFAULT_ONLY).mapNotNull { result ->
            val info=result.activityInfo ?: return@mapNotNull null
            if(!info.exported || !info.enabled || !info.applicationInfo.enabled || info.packageName==context.packageName ||
                (!info.permission.isNullOrEmpty() && context.checkSelfPermission(info.permission)!=PackageManager.PERMISSION_GRANTED))return@mapNotNull null
            val label=if(story)"Stories" else result.loadLabel(pm).toString().ifBlank { info.applicationInfo.loadLabel(pm).toString() }
            ShareDestination(label,ComponentName(info.packageName,info.name),video,story)
        }.distinctBy { it.component }
    }
    val links=if(hasLink)targets(Intent.ACTION_SEND,"text/plain",false) else emptyList()
    val videos=targets(Intent.ACTION_SEND,"video/mp4",true)
    val stories=targets("com.instagram.share.ADD_TO_STORY","video/mp4",true,true)
    return (links+videos.filter { video->links.none { it.component==video.component } }+stories)
        .distinctBy { Triple(it.component,it.video,it.story) }
        .sortedWith(compareBy<ShareDestination>({it.label.lowercase()},{it.component.flattenToString()}))
}

@Composable
internal fun SongShareSheet(song:Record,position:Long,onDismiss:()->Unit,onClip:(ClipShareTarget?)->Unit) {
    val context=LocalContext.current
    val pm=context.packageManager
    var atTime by remember(song.id){mutableStateOf(false)}
    val link=songShareLink(song,position,atTime)
    val hasLink=link!=null
    var destinations by remember(song.id,hasLink) { mutableStateOf(discoverShareDestinations(context,hasLink)) }
    // Refresh on package changes while this sheet is open. No broad package visibility permission.
    DisposableEffect(context,song.id,hasLink) {
        val receiver=object:android.content.BroadcastReceiver() {
            override fun onReceive(ctx:Context?,intent:Intent?) {
                destinations=discoverShareDestinations(context,hasLink)
            }
        }
        val filter=android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED);addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED);addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        androidx.core.content.ContextCompat.registerReceiver(context,receiver,filter,
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    fun send(component:ComponentName?=null) {
        val value=link ?: return
        val intent=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value)
        try {
            context.startActivity(if(component==null)Intent.createChooser(intent,"Share song") else intent.setComponent(component))
            onDismiss()
        } catch(_:Exception) { Toast.makeText(context,"Sharing app unavailable",Toast.LENGTH_SHORT).show() }
    }
    val quick=destinations.firstOrNull { !it.video && (it.label.equals("Quick Share",true)||it.label.equals("Nearby Share",true)) }
    Column(Modifier.fillMaxWidth().background(Color(0xff222222)).padding(bottom=16.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top=4.dp,bottom=14.dp).width(38.dp).height(4.dp).clip(CircleShape).background(Color(0xff555555)))
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("Share",fontSize=22.sp,fontWeight=FontWeight.Bold,color=Color.White)
            Spacer(Modifier.weight(1f))
            if(link!=null) {
                Text("%d:%02d".format(position/60000,position/1000%60),color=Color.White,fontSize=15.sp)
                Spacer(Modifier.width(12.dp))
                Switch(atTime,{atTime=it},enabled=position>=1000,modifier=Modifier.semantics { contentDescription="Share at current playback time" },
                    colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xff777777)))
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for(dest in destinations.filter { it!=quick }) {
                val image=remember(dest.component) { runCatching {
                    val icon=pm.getActivityIcon(dest.component)
                    Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888).also { icon.setBounds(0,0,128,128);icon.draw(Canvas(it)) }.asImageBitmap()
                }.getOrNull() }
                Column(Modifier.width(79.dp).clip(RoundedCornerShape(12.dp)).clickable {
                    if(dest.video)onClip(ClipShareTarget(dest.component,dest.story)) else send(dest.component)
                }.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    if(image!=null)Image(image,null,Modifier.size(54.dp).clip(CircleShape))
                    else Icon(RecordIcons.Share,null,Modifier.size(54.dp),tint=Color.White)
                    Spacer(Modifier.height(8.dp))
                    Text(dest.label,color=Color(0xffbbbbbb),fontSize=12.sp,maxLines=1)
                }
            }
            Column(Modifier.width(79.dp).clip(RoundedCornerShape(12.dp)).clickable{onClip(null)}.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp).background(Color(0xff454545),CircleShape),contentAlignment=Alignment.Center){Icon(RecordIcons.Image,null,tint=Color.White)}
                Spacer(Modifier.height(8.dp));Text("Music clip",fontSize=12.sp,color=Color(0xffbbbbbb))
            }
        }
        HorizontalDivider(color=Color(0xff444444))
        if(link!=null) {
            ShareRow("Copy link",RecordIcons.File) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Song link",link))
                Toast.makeText(context,"Link copied",Toast.LENGTH_SHORT).show();onDismiss()
            }
            if(quick!=null)ShareRow("Quick Share",RecordIcons.Sync){send(quick.component)}
            ShareRow("Share with other apps",RecordIcons.Share){send()}
        }
        ShareRow("Create music clip",RecordIcons.Image){onClip(null)}
    }
}

@Composable private fun ShareRow(label:String,icon:ImageVector,action:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=action).padding(horizontal=18.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(Color(0xff404040),CircleShape),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(25.dp),tint=Color.White)
        }
        Spacer(Modifier.width(14.dp));Text(label,color=Color.White,fontSize=17.sp)
    }
}
