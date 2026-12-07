package com.afterglow.recordroom

import org.junit.Assert.*
import org.junit.Test

class ListeningHistoryTest {
    private val remote=Record("yt-song-abcdefghijk","Example","Artist",Source.YOUTUBE,"Song",
        tracks=listOf(Track("Example",180,"https://music.youtube.com/watch?v=abcdefghijk","yt-track-abcdefghijk")),
        remoteKind=YouTubeKind.SONG,remoteId="abcdefghijk")
    private val local=Record("local-1","Local","Artist",Source.LOCAL,"Local audio",
        tracks=listOf(Track("Local",120,"content://example/audio/1","local-1")))

    @Test fun latestPlayMovesToFrontAndHistoryIsBounded() {
        assertEquals(listOf(remote,local),recentListening(listOf(local,remote),remote))
        val records=(1..120).fold(emptyList<Record>()){old,i->recentListening(old,local.copy(id="local-$i"))}
        assertEquals(HISTORY_LIMIT,records.size)
        assertEquals("local-120",records.first().id)
    }

    @Test fun savedHistoryRestoresPlayableTrackIdentitiesAndRejectsOtherAccounts() {
        val encoded=ListeningHistoryCodec.encode(listOf(remote,local),"true:1")
        val restored=ListeningHistoryCodec.decode(encoded,"true:1")
        assertEquals(listOf(remote.id,local.id),restored.map { it.id })
        assertEquals(remote.tracks.first().uri,restored.first().tracks.first().uri)
        assertEquals(local.tracks.first().uri,restored.last().tracks.first().uri)
        assertTrue(restored.all { it.playsDirectlyOnTap() })
        assertTrue(ListeningHistoryCodec.decode(encoded,"true:2").isEmpty())
        assertTrue(ListeningHistoryCodec.decode("invalid","true:1").isEmpty())
    }

    @Test fun historyAndDownloadsHaveIndependentSavedLayouts() {
        val preferences=LibraryViewPreferences().choose(LibraryLayoutTarget.HISTORY,HomeLayout.LIST)
            .choose(LibraryLayoutTarget.DOWNLOADS,HomeLayout.GRID)
        assertEquals(preferences,LibraryViewPreferences.decode(preferences.encode()))
        assertEquals(listOf(LibraryFilter.ALL,LibraryFilter.HISTORY,LibraryFilter.DOWNLOADS),
            LibraryFilter.entries.take(3))
    }
}
