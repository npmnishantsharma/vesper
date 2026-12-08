package `in`.nishantapps.vesper.ui.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.insights.*
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun MixesContent(m:RoomModel,onMix:(Record)->Unit) {
    val context=LocalContext.current
    val today=LocalDate.now()
    val revision=m.youtubeAccountRevision
    val scope=rememberCoroutineScope()
    val store=remember(context){InsightsStore.get(context)}
    var rows by remember(revision,today){mutableStateOf<List<InsightDelta>?>(null)}
    var failed by remember(revision){mutableStateOf(false)}
    var more by remember(revision){mutableStateOf(emptyList<Record>())}
    var loadingMore by remember(revision){mutableStateOf(false)}
    LaunchedEffect(revision,today) {
        val result=withContext(Dispatchers.IO){runCatching{store.readRows(playbackScope(context),today.minusDays(364),today)}}
        rows=result.getOrNull();failed=result.isFailure
    }
    val currentRows=rows
    val localIds=m.localRecords.flatMap { it.tracks }.mapTo(mutableSetOf()){it.id}
    val catalog=(m.localRecords+m.records+m.remoteHome+m.remoteHomeSections.flatMap{it.records}+
        m.remoteRelatedRecords+m.nativePlaylistRecords+m.listeningHistory.map{it.record}+more)
        .map { r -> r.copy(tracks=r.tracks.filter { it.isRemoteTrack || it.id in localIds }) }
    val mixes=remember(catalog,m.liked,currentRows,today) {
        personalMixes(catalog,m.liked,currentRows.orEmpty(),today)
    }
    val topArtist=currentRows.orEmpty().filter{it.track.artist.isNotBlank()}.groupBy{it.track.artist}
        .maxByOrNull{it.value.sumOf{row->row.ms}}?.key
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Headline("Made for you",30)
        Text("Daily rotation · "+today.format(DateTimeFormatter.ofPattern("d MMM")),color=Muted,fontSize=13.sp)
        if(currentRows==null && !failed)LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            if(failed)Text("Listening statistics are unavailable. Showing library picks instead.",color=Muted,fontSize=12.sp)
            if(currentRows.isNullOrEmpty())Text("Listen to more songs for personalized picks. Your first mix uses available music.",color=Muted,fontSize=13.sp)
            mixes.forEach { mix ->
                val record=mix.record(today)
                Row(Modifier.fillMaxWidth().glass(22).clickable(enabled=mix.tracks.isNotEmpty()){onMix(record)}
                    .padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Cover(record,Modifier.size(72.dp).clip(RoundedCornerShape(15.dp)))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(mix.kind.label,color=Ink,fontSize=19.sp,fontWeight=FontWeight.SemiBold)
                        Text(mix.kind.description,color=Muted,fontSize=12.sp)
                        Text(if(mix.tracks.isEmpty())"Not enough matching songs yet" else "${mix.tracks.size} songs",color=Accent,fontSize=12.sp)
                    }
                    if(mix.tracks.isNotEmpty())Icon(RecordIcons.Chevron,"Open mix",tint=Ink)
                }
            }
            if(topArtist!=null) {
                GlassActionButton(enabled=!loadingMore,onClick={
                    loadingMore=true
                    scope.launch {
                        try {
                            // Only search after the user explicitly requests this artist.
                            val found=m.searchQueueSongs(topArtist,true)
                            if(m.youtubeAccountRevision==revision)more=(more+found).distinctBy{it.id}
                        } catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
                        catch(_:Exception){m.message="Couldn't find more songs."}
                        finally {loadingMore=false}
                    }
                },modifier=Modifier.fillMaxWidth()) {
                    Text(if(loadingMore)"Finding songs…" else "Find more from $topArtist",maxLines=2)
                }
                Text("This searches YouTube Music for that artist. Listening totals remain on your device.",color=Muted,fontSize=11.sp)
            }
        }
    }
}

@Composable
internal fun MixDetailContent(record:Record,onPlay:(Int)->Unit,onSave:()->Unit,onBack:()->Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            GlassIcon(RecordIcons.Back,"Back to mixes",onClick=onBack)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Headline(record.title,27)
                Text("${record.tracks.size} songs · Made for you",color=Muted,fontSize=12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            GlassIcon(RecordIcons.Play,"Play mix",size=54,selected=true){onPlay(0)}
            GlassActionButton(onClick=onSave) { Icon(RecordIcons.PlaylistAdd,null);Spacer(Modifier.width(6.dp));Text("Save as playlist") }
        }
        LazyColumn(Modifier.weight(1f,fill=false).fillMaxWidth()) {
            itemsIndexed(record.tracks,key={_,t->t.id}) { index,t ->
                val song=SongMenuTarget(record,t).song
                Row(Modifier.fillMaxWidth().clickable{onPlay(index)}.padding(vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Cover(song,Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(t.title,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(t.artist.orEmpty(),color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    ProviderIcon(song.source,Modifier.size(17.dp),color=Muted)
                }
            }
        }
    }
}
