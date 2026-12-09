package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.catalog.YouTubeWatchEndpoint
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.songClickable(m:RoomModel,record:Record,track:Track?=null,onClick:()->Unit):Modifier {
    val target=track ?: record.tracks.firstOrNull()?.takeIf { record.playsDirectlyOnTap() }
    return if(target==null) clickable(onClick=onClick) else combinedClickable(
        onClick=onClick,onLongClick={m.openSongMenu(record,target)},onLongClickLabel="Song options")
}

@Composable
internal fun SongMenuContent(m:RoomModel,target:SongMenuTarget,dismiss:()->Unit,onPlayerOptions:(()->Unit)?=null,onPlaylist:((SongMenuTarget)->Unit)?=null,onDownload:(()->Unit)?=null,onShareClip:((Record)->Unit)?=null) {
    val song=target.song
    val context=LocalContext.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=22.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Cover(song,Modifier.size(66.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(song.title,color=Ink,fontSize=20.sp,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(song.artist,color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
        SongAction(RecordIcons.Play,"Play now") { dismiss();m.play(song) }
        SongAction(RecordIcons.Next,"Play next") { dismiss();m.enqueueSong(target,true) }
        SongAction(RecordIcons.Queue,"Add to queue") { dismiss();m.enqueueSong(target,false) }
        if(onPlaylist!=null)SongAction(RecordIcons.PlaylistAdd,"Add to playlist") { onPlaylist(target) }
        SongAction(if(song.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,if(song.id in m.liked)"Remove from your shelf" else "Save song") { m.toggleLike(song);dismiss() }
        if(FeatureFlags.DOWNLOADS) {
            if(song.id in m.downloadedIds || song.id in m.downloadedSourceIds)SongAction(RecordIcons.Done,"Available offline") { dismiss() }
            else SongAction(RecordIcons.Download,"Save offline copy") { dismiss();m.saveOfflineCopy(song) }
            if(song.id in m.downloadedIds)SongAction(RecordIcons.Close,"Remove download") { dismiss();m.removeDownload(song.id) }
            if(song.remoteKind!=null && onDownload!=null)SongAction(RecordIcons.File,"Download audio file",onDownload)
        }
        if(onShareClip!=null)SongAction(RecordIcons.Share,"Share music clip") { onShareClip(song) }
        if(song.remoteKind!=null) {
            SongAction(RecordIcons.Radio,"Start radio") { dismiss();m.playRemoteEndpoint(YouTubeWatchEndpoint(song.remoteId.orEmpty())) }
            SongAction(RecordIcons.Share,"Share song") {
                dismiss()
                val intent=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://music.youtube.com/watch?v="+song.remoteId)
                context.startActivity(Intent.createChooser(intent,"Share song"))
            }
        }
        if(onPlayerOptions!=null) SongAction(RecordIcons.Settings,"Player settings",onPlayerOptions)
        GlassActionButton(onClick=dismiss,modifier=Modifier.fillMaxWidth()) { Text("Cancel",color=Muted) }
    }
}

@Composable
private fun SongAction(icon:ImageVector,label:String,action:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=46.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick=action).padding(horizontal=10.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(22.dp),tint=Ink)
        Spacer(Modifier.width(14.dp))
        Text(label,color=Ink,fontSize=15.sp)
    }
}
