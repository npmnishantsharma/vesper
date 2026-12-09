package `in`.nishantapps.vesper.playback.history

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.ui.home.*
import `in`.nishantapps.vesper.ui.library.*

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ListeningHistoryTest {
    private val remote=Record("yt-song-abcdefghijk","Example","Artist",Source.YOUTUBE,"Song",
        tracks=listOf(Track("Example",180,"https://music.youtube.com/watch?v=abcdefghijk","yt-track-abcdefghijk")),
        remoteKind=YouTubeKind.SONG,remoteId="abcdefghijk")
    private val local=Record("local-1","Local","Artist",Source.LOCAL,"Local audio",
        tracks=listOf(Track("Local",120,"content://example/audio/1","local-1")))

    private val zone=ZoneId.of("Asia/Kolkata")
    private val now=Instant.parse("2026-12-07T09:00:00Z").toEpochMilli()
    @Test fun latestPlayMovesToFrontAndHistoryIsBounded() {
        val first=ListeningEntry(remote,now)
        val second=ListeningEntry(local,now-1000)
        assertEquals(listOf(first,second),recentListening(listOf(second,first),first,zone))
        val records=(1..(HISTORY_LIMIT+20)).fold(emptyList<ListeningEntry>()){old,i->
            recentListening(old,ListeningEntry(local.copy(id="local-$i"),now),zone)}
        assertEquals(HISTORY_LIMIT,records.size)
        assertEquals("local-"+(HISTORY_LIMIT+20),records.first().record.id)
    }

    @Test fun savedHistoryRestoresPlayableTrackIdentitiesAndRejectsOtherAccounts() {
        val encoded=ListeningHistoryCodec.encode(listOf(ListeningEntry(remote,now),ListeningEntry(local,null)),"true:1")
        val restored=ListeningHistoryCodec.decode(encoded,"true:1")
        assertEquals(listOf(remote.id,local.id),restored.map { it.record.id })
        assertEquals(remote.tracks.first().uri,restored.first().record.tracks.first().uri)
        assertEquals(local.tracks.first().uri,restored.last().record.tracks.first().uri)
        assertTrue(restored.all { it.record.playsDirectlyOnTap() })
        assertEquals(now,restored.first().playedAt)
        assertNull(restored.last().playedAt)
        assertTrue(ListeningHistoryCodec.decode(encoded,"true:2").isEmpty())
        assertTrue(ListeningHistoryCodec.decode("invalid","true:1").isEmpty())
    }

    @Test fun datedHistoryKeepsSameTrackAcrossDaysAndPlaylistsSeparate() {
        val playlist=remote.copy(id="yt-playlist-VLexample",title="My playlist",remoteId="VLexample",remoteKind=YouTubeKind.PLAYLIST)
        val collection=historyRecord(playlist)!!
        assertEquals(YouTubeKind.PLAYLIST,collection.remoteKind)
        assertEquals("My playlist",collection.title)
        val yesterday=ListeningEntry(remote,now-86400000)
        val today=ListeningEntry(remote,now)
        val old=ListeningEntry(local,null)
        val entries=recentListening(listOf(yesterday,old),today,zone)
        val days=historyDays(listOf(ListeningEntry(collection,now+1000))+entries,zone)
        assertEquals(listOf("Today","Yesterday","Earlier"),days.map { it.label(LocalDate.of(2026,12,7)) })
        assertEquals(listOf(playlist.id),days.first().playlists.map { it.id })
        assertTrue(days.first().playlists.first().tracks.isEmpty())
        assertEquals(listOf(remote.id),days.first().songs.map { it.id })
        assertEquals(listOf(remote.id),days[1].songs.map { it.id })
        assertEquals("5 Dec 2026",HistoryDay(LocalDate.of(2026,12,5),emptyList(),emptyList()).label(LocalDate.of(2026,12,7)))
    }

    @Test fun oldHistoryMigratesWithoutInventingDates() {
        val legacy=org.json.JSONObject().put("scope","true:1").put("records",org.json.JSONArray()
            .put(LastPlaybackCodec.encode(LastPlayback(remote,0,0,false,0,"true:1")))).toString()
        val entries=ListeningHistoryCodec.decode(legacy,"true:1")
        assertEquals(remote.id,entries.single().record.id)
        assertNull(entries.single().playedAt)
    }

    @Test fun allPreviewsAndDedicatedPagesAreBounded() {
        val items=(1..55).toList()
        assertEquals((1..6).toList(),libraryPage(items,true))
        assertEquals((1..24).toList(),libraryPage(items,false))
        assertEquals((25..48).toList(),libraryPage(items,false,1))
        assertEquals((49..55).toList(),libraryPage(items,false,2))
        assertTrue(libraryPage(emptyList<Int>(),false,5).isEmpty())
    }

    @Test fun overviewShowsOneRecentUniqueRailWithoutLosingDatedHistory() {
        val playlist=remote.copy(id="yt-playlist-VLexample",title="Mix",remoteKind=YouTubeKind.PLAYLIST,remoteId="VLexample")
        val entries=listOf(ListeningEntry(remote,now-86400000),ListeningEntry(local,null),
            ListeningEntry(playlist,now-500),ListeningEntry(remote,now))
        val preview=libraryHistoryPreview(entries)
        assertEquals(listOf(remote.id,playlist.id,local.id),preview.map { it.id })
        assertTrue(preview[1].tracks.isEmpty())
        assertEquals(3,historyDays(entries,zone).size)
        val many=(1..12).map { ListeningEntry(local.copy(id="local-$it"),now+it) }
        assertEquals(6,libraryHistoryPreview(many).size)
        assertEquals("local-12",libraryHistoryPreview(many).first().id)
    }

    @Test fun playlistPlaybackCapturesSongAndCollection() {
        val playlist=remote.copy(id="yt-playlist-VLexample",title="Playlist",remoteKind=YouTubeKind.PLAYLIST,remoteId="VLexample")
        val records=historyRecords(playlist)
        assertEquals(listOf(remote.id,playlist.id),records.map{it.id})
        assertEquals(remote.tracks.single().id,records.first().tracks.single().id)
        val native=local.copy(id="vesper-playlist-example",title="Native")
        assertEquals(listOf(local.id,native.id),historyRecords(native).map{it.id})
    }
    @Test fun searchAndDateFiltersCombineAndExcludeUndatedEntries() {
        val old=ListeningEntry(remote,now-8*86400000L)
        val current=ListeningEntry(remote,now)
        val unknown=ListeningEntry(local,null)
        val playlist=ListeningEntry(remote.copy(id="yt-playlist-VLexample",title="Example mix",
            remoteKind=YouTubeKind.PLAYLIST,remoteId="VLexample"),now)
        val entries=listOf(old,current,unknown,playlist)
        val today=LocalDate.of(2026,12,7)
        assertEquals(listOf(current),filterHistory(entries,"artist  EXAMPLE",HistoryKind.SONGS,HistoryRange.WEEK,today,zone))
        assertEquals(listOf(playlist),filterHistory(entries,"example",HistoryKind.PLAYLISTS,HistoryRange.TODAY,today,zone))
        assertEquals(listOf(unknown),filterHistory(entries,"local",HistoryKind.ALL,HistoryRange.ALL,today,zone))
        assertTrue(filterHistory(entries,"local",HistoryKind.ALL,HistoryRange.MONTH,today,zone).isEmpty())
    }
    @Test fun removingOneDayPreservesOtherDaysAndOtherSongs() {
        val old=ListeningEntry(remote,now-86400000L)
        val current=ListeningEntry(remote,now)
        val other=ListeningEntry(local,now)
        assertEquals(listOf(old,other),removeHistoryEntry(listOf(current,old,other),current))
    }
    @Test fun replayDeduplicatesAndSkipsUnavailableLocalTracksAndCollections() {
        val playlist=remote.copy(id="yt-playlist-VLexample",remoteKind=YouTubeKind.PLAYLIST,remoteId="VLexample")
        val entries=listOf(ListeningEntry(remote,now),ListeningEntry(remote,now-86400000L),
            ListeningEntry(local,now-1000),ListeningEntry(playlist,now-500))
        assertEquals(listOf(remote.id),recentSongRecords(entries,emptyList()).map{it.id})
        assertEquals(listOf(remote.id,local.id),recentSongRecords(entries,listOf(local)).map{it.id})
    }

    @Test fun historyAndDownloadsHaveIndependentSavedLayouts() {
        val preferences=LibraryViewPreferences().choose(LibraryLayoutTarget.HISTORY,HomeLayout.LIST)
            .choose(LibraryLayoutTarget.DOWNLOADS,HomeLayout.GRID)
        assertEquals(preferences,LibraryViewPreferences.decode(preferences.encode()))
        assertEquals(listOf(LibraryFilter.ALL,LibraryFilter.HISTORY,LibraryFilter.DOWNLOADS),
            LibraryFilter.entries.take(3))
    }
}
