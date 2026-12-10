package `in`.nishantapps.vesper.ui.library

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dedicated Downloads section: storage, queue control, quality, automation and saved copies. */
@Composable
internal fun DownloadsManagerContent(m:RoomModel,onDownloadAudio:()->Unit,onImport:()->Unit,onClose:(()->Unit)?=null) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp)
        .padding(bottom=26.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Headline("Downloads",30)
                Text(downloadHeadline(m),color=Muted,fontSize=12.sp)
            }
            if(onClose!=null)GlassIcon(RecordIcons.Close,"Close downloads",onClick=onClose)
        }
        DownloadStorageCard(m)
        DownloadQueueControls(m)
        DownloadQualityPicker(m)
        DownloadAutomation(m)
        val tasks=m.downloadTasks
        if(tasks.isEmpty()) {
            Row(Modifier.fillMaxWidth().glass(18).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(RecordIcons.Download,null,Modifier.size(22.dp),tint=Muted)
                Text("Nothing in the queue. Download a song, album or playlist and it appears here.",
                    Modifier.padding(start=12.dp),color=Muted,fontSize=13.sp)
            }
        } else {
            val active=m.downloadActiveIds
            val ordered=tasks.sortedWith(compareBy<DownloadTask>{it.state(active)!=DownloadState.ACTIVE}
                .thenBy{it.state(active)!=DownloadState.PAUSED && it.state(active)!=DownloadState.WAITING}
                .thenBy{it.state(active)!=DownloadState.FAILED}
                .thenBy{it.state(active)!=DownloadState.QUEUED})
            ordered.forEach { task ->
                DownloadTaskRow(m,task,m.downloadProgressById[task.id])
            }
            if(m.downloadFailedCount>0) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    GlassActionButton(onClick={m.retryAllDownloads()}){Text("Retry all")}
                    GlassActionButton(onClick={m.clearFailedDownloads()}){Text("Clear failed")}
                }
            }
        }
        DownloadSavedCopies(m)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton(onClick=onDownloadAudio,modifier=Modifier.weight(1f)){Text("Download a link")}
            GlassActionButton(onClick=onImport,modifier=Modifier.weight(1f)){Text("Import audio")}
        }
    }
}

/** Compact version embedded in the Library's Downloads section. */
@Composable
internal fun DownloadsSection(m:RoomModel,manage:()->Unit,onDownloadAudio:()->Unit,onImport:()->Unit) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        DownloadStorageCard(m)
        val active=m.downloadActiveIds
        val visible=m.downloadTasks.sortedWith(compareBy<DownloadTask>{it.state(active)!=DownloadState.ACTIVE}
            .thenBy{it.state(active)!=DownloadState.FAILED})
        visible.take(3).forEach { task -> DownloadTaskRow(m,task,m.downloadProgressById[task.id]) }
        if(visible.size>3)Text("And ${visible.size-3} more in the queue",color=Muted,fontSize=12.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton(onClick=manage,modifier=Modifier.weight(1f)){Text("Manage downloads")}
            GlassActionButton(onClick=onDownloadAudio){Text("Add a link")}
        }
        GlassActionButton(onClick=onImport,modifier=Modifier.fillMaxWidth()){Text("Import audio from this device")}
    }
}

/** One line of queue state, so paused and failed work is visible without scrolling. */
private fun downloadHeadline(m:RoomModel):String {
    val parts=buildList {
        if(m.downloadActiveCount>0)add(m.downloadActiveCount.toString()+" downloading")
        if(m.downloadQueuedCount>0)add(m.downloadQueuedCount.toString()+" queued")
        if(m.downloadPausedCount>0)add(m.downloadPausedCount.toString()+" paused")
        if(m.downloadFailedCount>0)add(m.downloadFailedCount.toString()+" failed")
    }
    return if(parts.isEmpty())"Offline copies, queue and storage" else parts.joinToString(" · ")
}

@Composable
internal fun DownloadStorageCard(m:RoomModel) {
    val storage=m.downloadStorage
    Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Storage",Modifier.weight(1f),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
            Text(formatBytes(storage.total),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        }
        if(storage.total>0) {
            Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(7.dp))
                .background(Ink.copy(alpha=.10f))) {
                val parts=listOf(storage.audioBytes to Accent,storage.coverBytes+storage.lyricBytes to Accent.copy(alpha=.55f),
                    storage.partialBytes to Muted)
                parts.filter{it.first>0}.forEach { (bytes,color) ->
                    Box(Modifier.weight((bytes.toFloat()/storage.total).coerceAtLeast(.001f)).fillMaxHeight()
                        .background(color))
                }
            }
            Text(storage.summary(),color=Muted,fontSize=11.sp,lineHeight=15.sp)
        } else {
            Text("Downloads, artwork and lyrics are stored privately on this device.",
                color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(m.downloadedRecords.size.toString()+" saved songs",Modifier.weight(1f),color=Muted,fontSize=12.sp)
            GlassActionButton(onClick={m.verifyDownloads()}){Text("Verify")}
        }
        if(m.damagedDownloads.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("${m.damagedDownloads.size} file(s) need attention",Modifier.weight(1f),
                    color=Accent,fontSize=12.sp)
                GlassActionButton(onClick={m.removeDamagedDownloads()}){Text("Remove damaged")}
            }
        }
    }
}

@Composable
private fun DownloadQueueControls(m:RoomModel) {
    val anyTasks=m.downloadTasks.isNotEmpty()
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        val allPaused=m.downloadsPausedAll
        GlassActionButton(modifier=Modifier.weight(1f),enabled=anyTasks,onClick={
            if(allPaused)m.resumeAllDownloads() else m.pauseAllDownloads()
        }) { Text(if(allPaused)"Resume all" else "Pause all") }
        GlassActionButton(modifier=Modifier.weight(1f),enabled=anyTasks,onClick={m.clearDownloadQueue()}){
            Text("Clear queue")
        }
    }
}

@Composable
internal fun DownloadQualityPicker(m:RoomModel) {
    Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("Download quality",color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            DownloadQuality.entries.forEach { quality ->
                FilterChip(selected=m.downloadQuality==quality,onClick={m.setDownloadQuality(quality)},
                    label={Text(quality.label)},
                    trailingIcon={Text("${quality.targetKbps}k",color=Muted,fontSize=10.sp)})
            }
        }
        Text(m.downloadQuality.detail+" · used for new downloads. Saved files keep their original quality.",
            color=Muted,fontSize=11.sp,lineHeight=15.sp)
    }
}

@Composable
private fun DownloadAutomation(m:RoomModel) {
    Column(Modifier.fillMaxWidth().glass(20)) {
        DownloadToggle("Download liked songs","Save a copy whenever you like a song",m.autoDownloadLiked,
            m::setAutoDownloadLiked)
        HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
        DownloadToggle("Smart downloads","Save the songs you replay most",m.smartDownloadsEnabled,
            m::setSmartDownloadsEnabled)
        if(m.smartDownloadsEnabled) {
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=10.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text("Songs to keep",Modifier.weight(1f),color=Ink,fontSize=14.sp)
                GlassActionButton(enabled=m.smartDownloadLimit>3,
                    onClick={m.setSmartDownloadLimit(m.smartDownloadLimit-1)}){Text("−")}
                Text(m.smartDownloadLimit.toString(),Modifier.padding(horizontal=10.dp),color=Ink,fontSize=14.sp)
                GlassActionButton(enabled=m.smartDownloadLimit<50,
                    onClick={m.setSmartDownloadLimit(m.smartDownloadLimit+1)}){Text("+")}
            }
            val candidates=remember(m.listeningHistory,m.smartDownloadLimit){m.smartDownloadCandidates()}
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp).padding(bottom=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(if(candidates.isEmpty())"Play a few songs twice to build a profile"
                    else candidates.size.toString()+" suggestions ready",Modifier.weight(1f),
                    color=Muted,fontSize=12.sp)
                GlassActionButton(enabled=candidates.isNotEmpty(),onClick={m.runSmartDownloads()}){
                    Text("Download now")
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
        DownloadToggle("Wi-Fi only","Wait for an unmetered connection",m.downloadWifiOnly,m::setDownloadWifiOnly)
    }
}

@Composable
private fun DownloadToggle(title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
            Text(subtitle,color=Muted,fontSize=11.sp,lineHeight=15.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange)
    }
}

@Composable
internal fun DownloadTaskRow(m:RoomModel,task:DownloadTask,progress:DownloadProgress?) {
    val state=task.state(m.downloadActiveIds)
    val fraction=progress?.fraction
    Column(Modifier.fillMaxWidth().glass(18).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(Accent.copy(alpha=.14f)),
                contentAlignment=Alignment.Center) {
                Icon(when(state){
                    DownloadState.ACTIVE->RecordIcons.Download
                    DownloadState.PAUSED,DownloadState.WAITING->RecordIcons.Pause
                    DownloadState.FAILED->RecordIcons.Info
                    DownloadState.COMPLETED->RecordIcons.Done
                    else->RecordIcons.Queue
                },null,Modifier.size(19.dp),tint=if(state==DownloadState.FAILED)Accent else Ink)
            }
            Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                Text(task.title,color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,
                    overflow=TextOverflow.Ellipsis)
                val detail=buildString {
                    append(state.label)
                    task.collectionTitle?.takeIf{it.isNotBlank()}?.let{append(" · ").append(it)}
                    append(" · ").append(task.quality.label)
                }
                Text(detail,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                task.error?.let{Text(it,color=Accent,fontSize=11.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
            }
            when(state) {
                DownloadState.ACTIVE,DownloadState.QUEUED,DownloadState.PAUSED,DownloadState.WAITING ->
                    GlassIcon(RecordIcons.Close,"Cancel download",size=34){m.cancelQueuedDownload(task.id)}
                DownloadState.FAILED -> GlassIcon(RecordIcons.Close,"Remove failed download",size=34){
                    m.cancelQueuedDownload(task.id)
                }
                else -> Unit
            }
        }
        if(state==DownloadState.ACTIVE || state==DownloadState.PAUSED) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                .background(Ink.copy(alpha=.12f))) {
                Box(Modifier.fillMaxWidth(fraction ?: 0f).fillMaxHeight().background(Accent))
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                val stats=buildString {
                    progress?.bytes?.takeIf{it>0}?.let{append(formatBytes(it))}
                    progress?.total?.let{append(" / ").append(formatBytes(it))}
                    progress?.percent?.let{append(" · ").append(it).append("%")}
                    progress?.speedLabel()?.takeIf{it.isNotBlank()}?.let{append(" · ").append(it)}
                }
                Text(stats.ifBlank{task.sizeLabel()},Modifier.weight(1f),color=Muted,fontSize=11.sp)
                if(state==DownloadState.ACTIVE)GlassActionButton(onClick={m.pauseDownload(task.id)}){Text("Pause")}
                else GlassActionButton(onClick={m.resumeDownload(task.id)}){Text("Resume")}
            }
        }
        if(state==DownloadState.FAILED) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                GlassActionButton(onClick={m.retryFailedDownload(task.id)}){Text("Retry")}
                GlassActionButton(onClick={m.cancelQueuedDownload(task.id)}){Text("Remove")}
            }
        }
        if(state==DownloadState.QUEUED) {
            GlassActionButton(onClick={m.moveDownloadToFront(task.id)}){Text("Download next")}
        }
    }
}

@Composable
private fun DownloadSavedCopies(m:RoomModel) {
    val records=m.downloadedRecords
    if(records.isEmpty())return
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Saved songs · ${records.size}",color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        records.take(40).forEach { record ->
            val track=record.tracks.firstOrNull() ?: return@forEach
            val profile=m.qualityProfileFor(track)
            Row(Modifier.fillMaxWidth().glass(16).padding(horizontal=10.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Cover(record,Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                    Text(record.title,color=Ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(record.artist,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        profile?.let{QualityBadges(it,onClick={m.openQualityDetails(track,it)})}
                    }
                }
                Text(formatBytes(m.downloadSizeBytes(record.id)),color=Muted,fontSize=11.sp)
                GlassIcon(RecordIcons.Close,"Remove download",size=32){m.removeSongDownload(record)}
            }
        }
        if(records.size>40)Text("Showing 40 of ${records.size}. Use the Library list for the rest.",
            color=Muted,fontSize=11.sp)
    }
}
