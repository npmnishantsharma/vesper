package `in`.nishantapps.vesper.ui.library

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DownloadAudioContent(m:RoomModel,onDone:()->Unit) {
    var url by remember{mutableStateOf("")}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Headline("Download audio",28)
        Text("Paste a direct HTTPS audio-file link, or an .m3u8 playlist, for music you have permission to download. Streaming service pages aren't audio-file links.",
            color=Muted,fontSize=13.sp,lineHeight=19.sp)
        BasicTextField(value=url,onValueChange={url=it;m.clearDownloadError()},singleLine=true,
            textStyle=TextStyle(color=Ink,fontSize=15.sp),cursorBrush=SolidColor(Accent),
            modifier=Modifier.fillMaxWidth().glass(20).padding(16.dp),
            decorationBox={field->Box{if(url.isBlank())Text("https://…/audio.mp3 or …/index.m3u8",color=Muted,fontSize=15.sp);field()}})
        if(url.isNotBlank())Primary("Download",RecordIcons.Download,Modifier.fillMaxWidth()){m.downloadAudio(url)}
        DownloadQualityPicker(m)
        val active=m.downloadTasks.filter{it.error==null}
        if(active.isNotEmpty()) {
            Text("Queue · ${active.size}",color=Muted,fontSize=13.sp)
            val currentId=m.downloadProgress?.taskId
            active.take(6).forEach { task -> DownloadTaskRow(m,task,m.downloadProgressById[task.id] ?: if(task.id==currentId)m.downloadProgress else null) }
        }
        if(m.downloadFailedCount>0) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("${m.downloadFailedCount} failed",Modifier.weight(1f),color=Muted,fontSize=13.sp)
                GlassActionButton(onClick={m.retryAllDownloads()}){Text("Retry all")}
            }
        }
        m.downloadError?.let{Text(it,color=Accent,fontSize=13.sp)}
        DownloadStorageCard(m)
        Primary("Done",RecordIcons.Done,Modifier.fillMaxWidth(),onClick=onDone)
    }
}

/** Compact queue status used by the Library and by the direct-link sheet. */
@Composable
internal fun DownloadStatus(m:RoomModel) {
    val job=m.downloadProgress
    if(job!=null) {
        Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(job.title,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
                    val detail=buildString {
                        append(formatBytes(job.bytes))
                        job.total?.let{append(" / ").append(formatBytes(it))}
                        job.percent?.let{append(" · ").append(it).append("%")}
                        job.speedLabel().takeIf{it.isNotBlank()}?.let{append(" · ").append(it)}
                    }
                    Text(detail,color=Muted,fontSize=12.sp)
                }
                GlassActionButton(onClick={m.pauseDownload(job.taskId ?: job.sourceKey.orEmpty())}){Text("Pause")}
                GlassIcon(RecordIcons.Close,"Cancel download",size=38,onClick=m::cancelDownload)
            }
            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(Ink.copy(alpha=.14f))) {
                Box(Modifier.fillMaxWidth(job.fraction ?: 0f).fillMaxHeight().background(Accent))
            }
        }
    }
    if(m.pendingDownloads.isNotEmpty()) {
        Text("Queued · ${m.pendingDownloads.size}",color=Muted,fontSize=13.sp)
        m.pendingDownloads.take(4).forEach { song ->
            Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(song.title,color=Ink,fontSize=14.sp,modifier=Modifier.weight(1f),maxLines=1)
                GlassIcon(RecordIcons.Close,"Cancel queued download",size=34){m.cancelQueuedDownload(song.id)}
            }
        }
    }
    m.failedDownloads.take(4).forEach { song ->
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(song.title+" · Failed",color=Muted,fontSize=13.sp,modifier=Modifier.weight(1f),maxLines=1)
            GlassActionButton(onClick={m.retryFailedDownload(song.id)}){Text("Retry")}
            GlassIcon(RecordIcons.Close,"Remove failed download",size=34){m.cancelQueuedDownload(song.id)}
        }
    }
    m.downloadError?.let{Text(it,color=Accent,fontSize=13.sp)}
}
