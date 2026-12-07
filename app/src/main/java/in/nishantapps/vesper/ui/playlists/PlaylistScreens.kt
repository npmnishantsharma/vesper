package `in`.nishantapps.vesper.ui.playlists

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.playlists.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.ReorderableQueueList
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class PlaylistSort(val label:String) { MANUAL("Custom order"), TITLE("Title"), ARTIST("Artist") }

@Composable
internal fun NativePlaylistScreen(m:RoomModel,record:Record,more:(String)->Unit,bottomClearance:Dp) {
    val p=m.nativePlaylists.firstOrNull { it.id==record.id } ?: return
    var query by remember(record.id) { mutableStateOf("") }
    var sort by remember(record.id) { mutableStateOf(PlaylistSort.MANUAL) }
    var sortMenu by remember { mutableStateOf(false) }
    val visible=remember(record.tracks,query,sort) {
        val tracks=record.tracks.filter { t -> query.isBlank() ||
            t.title.contains(query.trim(),true) || t.artist.orEmpty().contains(query.trim(),true) }
        when(sort) {
            PlaylistSort.MANUAL->tracks
            PlaylistSort.TITLE->tracks.sortedBy { it.title.lowercase() }
            PlaylistSort.ARTIST->tracks.sortedWith(compareBy<Track>{it.artist.orEmpty().lowercase()}.thenBy{it.title.lowercase()})
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(53.dp),verticalAlignment=Alignment.CenterVertically) {
            GlassIcon(RecordIcons.Down,"Back",onClick=m::back)
            Spacer(Modifier.weight(1f))
            Eyebrow("PLAYLIST",Muted)
            Spacer(Modifier.weight(1f))
            GlassIcon(RecordIcons.More,"Playlist options"){more("Playlist options")}
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Cover(record,Modifier.size(112.dp).clip(RoundedCornerShape(16.dp)))
            Column(Modifier.weight(1f)) {
                Text(p.title,color=Ink,fontSize=27.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text("${record.tracks.size} songs",color=Muted,fontSize=13.sp)
                if(p.description.isNotBlank())Text(p.description,color=Muted,fontSize=12.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            GlassIcon(RecordIcons.Play,"Play playlist",size=54,selected=true) {
                if(visible.isNotEmpty())m.play(record.copy(tracks=visible))
                else m.message="Add songs to this playlist first."
            }
            GlassIcon(RecordIcons.Shuffle,"Shuffle playlist",size=46) {
                if(visible.isNotEmpty())m.play(record.copy(tracks=visible),visible.indices.random(),true)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick={more("Playlist songs")}) { Icon(RecordIcons.Add,null);Spacer(Modifier.width(5.dp));Text("Add songs") }
        }
        OutlinedTextField(query,{query=it.take(200)},Modifier.fillMaxWidth(),singleLine=true,
            placeholder={Text("Search in playlist")},leadingIcon={Icon(RecordIcons.Search,null)},
            trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(RecordIcons.Close,"Clear search")}})
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(if(sort==PlaylistSort.MANUAL && query.isBlank())"Drag to reorder · Hold for options" else "${visible.size} songs",Modifier.weight(1f),color=Muted,fontSize=11.sp)
            Box {
                TextButton(onClick={sortMenu=true}){Text(sort.label,color=Ink)}
                DropdownMenu(expanded=sortMenu,onDismissRequest={sortMenu=false}) {
                    PlaylistSort.entries.forEach { option ->
                        DropdownMenuItem(text={Text(option.label)},onClick={sort=option;sortMenu=false})
                    }
                }
            }
        }
        if(visible.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            Text(if(record.tracks.isEmpty())"Add some songs to get started." else "No matching songs.",color=Muted)
        } else ReorderableQueueList(m,record,visible,-1,Modifier.weight(1f).fillMaxWidth(),playlist=true,
            allowReorder=query.isBlank() && sort==PlaylistSort.MANUAL,
            onMove={from,to->m.movePlaylistSong(p.id,from,to)},
            onRemove={index->visible.getOrNull(index)?.let { m.removePlaylistSong(p.id,it.id) }},
            onPlay={index->m.play(record.copy(tracks=visible),index)})
        Spacer(Modifier.height(bottomClearance))
    }
}

@Composable
internal fun PlaylistEditor(m:RoomModel,existing:NativePlaylist?=null,song:SongMenuTarget?=null,
    onDone:(String)->Unit,onCancel:()->Unit) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember(existing?.id) { mutableStateOf(existing?.description.orEmpty()) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Headline(if(existing==null)"New playlist" else "Edit playlist",28)
        if(song!=null)Text("Add "+song.song.title,color=Muted,fontSize=13.sp,maxLines=2)
        OutlinedTextField(title,{title=it.take(100)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Name")})
        OutlinedTextField(description,{description=it.take(1000)},Modifier.fillMaxWidth(),
            label={Text("Description (optional)")},minLines=2,maxLines=4)
        Button(enabled=title.isNotBlank(),modifier=Modifier.fillMaxWidth(),onClick={
            val id=if(existing==null)m.createPlaylist(title,description,song)
                else existing.id.takeIf { m.renamePlaylist(it,title,description) }
            id?.let(onDone)
        }){Text(if(existing==null)"Create playlist" else "Save changes")}
        TextButton(onClick=onCancel,modifier=Modifier.fillMaxWidth()){Text("Cancel")}
    }
}

@Composable
internal fun AddToPlaylistContent(m:RoomModel,target:SongMenuTarget,onNew:()->Unit,onDone:()->Unit) {
    Column(Modifier.fillMaxWidth().heightIn(max=420.dp).padding(horizontal=20.dp).padding(bottom=18.dp)) {
        Headline("Add to playlist",28)
        Text(target.song.title,color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        TextButton(onClick=onNew,modifier=Modifier.fillMaxWidth()) {
            Icon(RecordIcons.Add,null);Spacer(Modifier.width(8.dp));Text("New playlist")
        }
        if(m.nativePlaylists.isEmpty())Text("Create your first playlist.",color=Muted,modifier=Modifier.padding(vertical=16.dp))
        else LazyColumn(Modifier.heightIn(max=310.dp)) {
            items(m.nativePlaylists,key={it.id}) { p ->
                val already=p.tracks.any { it.id==target.track.id }
                val r=p.asRecord(m.localRecords)
                Row(Modifier.fillMaxWidth().clickable(enabled=!already){if(m.addPlaylistSong(p.id,target))onDone()}
                    .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Cover(r,Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text(p.title,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text("${p.tracks.size} songs",color=Muted,fontSize=12.sp)
                    }
                    Icon(if(already)RecordIcons.Done else RecordIcons.Add,if(already)"Already added" else "Add",tint=if(already)Muted else Accent)
                }
                HorizontalDivider(color=Ink.copy(alpha=.07f))
            }
        }
        TextButton(onClick=onDone,modifier=Modifier.fillMaxWidth()){Text("Cancel")}
    }
}

@Composable
internal fun PlaylistOptions(record:Record,onEdit:()->Unit,onCover:()->Unit,onDelete:()->Unit,
    onExport:()->Unit,onSync:(()->Unit)?=null,syncBusy:Boolean=false) {
    Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=22.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Headline(record.title,28)
        TextButton(onClick=onEdit,modifier=Modifier.fillMaxWidth()){Text("Edit name and description")}
        TextButton(onClick=onCover,modifier=Modifier.fillMaxWidth()){Text("Change cover artwork")}
        TextButton(onClick=onExport,modifier=Modifier.fillMaxWidth()){Text("Export playlist")}
        if(onSync!=null)TextButton(onClick=onSync,enabled=!syncBusy,modifier=Modifier.fillMaxWidth()){Text("Sync new songs from YouTube Music")}
        TextButton(onClick=onDelete,modifier=Modifier.fillMaxWidth()){Text("Delete playlist",color=MaterialTheme.colorScheme.error)}
    }
}
