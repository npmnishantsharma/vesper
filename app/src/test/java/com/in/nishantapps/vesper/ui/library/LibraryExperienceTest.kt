package `in`.nishantapps.vesper.ui.library

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.home.*

import org.junit.Assert.*
import org.junit.Test

class LibraryExperienceTest {
    private val playlist=Record("playlist","Mix","Artist",Source.YOUTUBE,"",tracks=emptyList(),remoteKind=YouTubeKind.PLAYLIST)
    private val song=playlist.copy(id="song",title="Song",remoteKind=YouTubeKind.SONG)
    private val local=song.copy(id="local",source=Source.LOCAL,remoteKind=null)

    @Test fun allShowsRealPlaylistsFirstWithoutDuplicates() {
        val groups=libraryGroups(listOf(playlist,playlist),listOf(song,playlist,local),listOf(local),LibraryFilter.ALL)
        assertEquals(listOf("Playlists","Saved music","On your device"),groups.map { it.label })
        assertEquals(listOf(playlist,song,local),groups.flatMap { it.records })
    }

    @Test fun savedAndDeviceFiltersRetainTheirOwnMembership() {
        assertEquals(listOf(song,local),libraryGroups(emptyList(),listOf(song,local),listOf(local),LibraryFilter.SAVED).flatMap { it.records })
        assertEquals(listOf(local),libraryGroups(listOf(playlist),listOf(song),listOf(local),LibraryFilter.DEVICE).flatMap { it.records })
        assertEquals(listOf(playlist),libraryGroups(emptyList(),listOf(playlist,song),emptyList(),LibraryFilter.PLAYLISTS).flatMap { it.records })
        assertTrue(libraryGroups(emptyList(),listOf(song.copy(isDemo=true)),emptyList(),LibraryFilter.ALL).isEmpty())
    }
}

class LibraryViewPreferencesTest {
    @Test fun individualLayoutsAreIndependentAndPersist() {
        val views=LibraryViewPreferences().choose(LibraryLayoutTarget.PLAYLISTS,HomeLayout.WIDE)
            .choose(LibraryLayoutTarget.SAVED,HomeLayout.GRID)
        assertEquals(HomeLayout.WIDE,views.layout(LibraryLayoutTarget.PLAYLISTS))
        assertEquals(HomeLayout.GRID,views.layout(LibraryLayoutTarget.SAVED))
        assertEquals(HomeLayout.VERTICAL,views.layout(LibraryLayoutTarget.DEVICE))
        assertEquals(views,LibraryViewPreferences.decode(views.encode()))
    }
    @Test fun globalChoiceAppliesToEverySectionAndMigratesOldGrid() {
        val views=LibraryViewPreferences.decode(null,true)
        assertEquals(HomeLayout.GRID,views.layout(LibraryLayoutTarget.DEVICE))
        val changed=views.choose(LibraryLayoutTarget.SAVED,HomeLayout.FEATURE)
            .choose(LibraryLayoutTarget.ALL,HomeLayout.CAROUSEL)
        assertTrue(changed.overrides.isEmpty())
        LibraryLayoutTarget.entries.forEach {
            assertEquals(HomeLayout.CAROUSEL,changed.layout(it))
        }
    }
}
