package `in`.nishantapps.vesper.ui.home

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.home.*

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HomeLayoutTest {
    private fun song(id: String) = Record("yt-song-$id", "Song $id", "Artist", Source.YOUTUBE,
        "Song", tracks = listOf(Track("Song $id", 180, "https://music.youtube.com/watch?v=$id", "yt-track-$id")),
        remoteKind = YouTubeKind.SONG, remoteId = id)

    @Test fun preferencesRoundTripKeepsHiddenOrderAndLayout() {
        val keys = listOf("first", "second", "third")
        val prefs = HomePreferences(hidden = setOf("third"), layouts = mapOf("second" to HomeLayout.GRID), compact = true)
            .move(keys, "second", -1)
        val restored = HomePreferences.decode(prefs.encode())
        assertEquals(prefs, restored)
        assertEquals(listOf("second", "first", "third", "new"), restored.ordered(keys + "new"))
        assertEquals(HomePreferences(), HomePreferences.decode("invalid json"))
    }

    @Test fun editorReordersVisibleWidgetsAndAddsHiddenWidgetsAtEnd() {
        val keys = listOf("a", "hidden", "b", "c")
        val original = HomePreferences(hidden = setOf("hidden"))
        val moved = original.moveVisible(keys, "a", 1)
        assertEquals(listOf("b", "a", "c"), moved.ordered(keys).filterNot { it in moved.hidden })
        val added = moved.addWidget(keys, "hidden", HomeLayout.WIDE)
        assertEquals(listOf("b", "a", "c", "hidden"), added.ordered(keys))
        assertTrue(added.hidden.isEmpty())
        assertEquals(HomeLayout.WIDE, added.layouts["hidden"])
        assertEquals(added, HomePreferences.decode(added.encode()))
        assertEquals(original, original.moveVisible(keys, "a", -1))
    }

    @Test fun dragInsertsAtTargetAndPreservesHiddenAndUnavailableWidgets() {
        val keys = listOf("a", "hidden", "b", "c", "d")
        val prefs = HomePreferences(order = keys + "unavailable", hidden = setOf("hidden"))
        val down = prefs.moveWidget(keys, "a", "d")
        assertEquals(listOf("b", "c", "d", "a"), down.ordered(keys).filterNot { it in down.hidden })
        assertEquals("unavailable", down.order.last())
        val up = down.moveWidget(keys, "a", "b")
        assertEquals(listOf("a", "b", "c", "d"), up.ordered(keys).filterNot { it in up.hidden })
        assertEquals(up, up.moveWidget(keys, "a", "hidden"))
        assertEquals(up, up.moveWidget(keys, "missing", "b"))
        assertEquals(up, HomePreferences.decode(up.encode()))
    }

    @Test fun continuationMergesWithoutDuplicatingTracks() {
        val first = YouTubeSection("Quick picks", listOf(song("abcdefghijk")), layout = HomeLayout.GRID)
        val second = first.copy(records = first.records + song("12345678901"))
        val next = YouTubeSection("New releases", listOf(song("abcdefghijk")))
        val merged = mergeHomeSections(listOf(first), listOf(second, next))
        assertEquals(listOf("Quick picks", "New releases"), merged.map { it.title })
        assertEquals(2, merged.first().records.size)
        assertEquals(HomeLayout.GRID, merged.first().layout)
    }

    @Test fun snapshotPreservesSectionsAndOmitsFeedToken() {
        val section = YouTubeSection("Quick picks", listOf(song("abcdefghijk")), YouTubeEndpoint("browse-id"),
            "For you", HomeLayout.LIST)
        val page = YouTubePage(section.records, "temporary-continuation-token", listOf(section))
        val encoded = HomeSnapshotCodec.encodeHome(page)
        assertFalse(encoded.toString().contains("temporary-continuation-token"))
        val restored = HomeSnapshotCodec.decodeHome(JSONObject(encoded.toString()))
        assertNull(restored.continuation)
        assertEquals(section.title, restored.sections.single().title)
        assertEquals(section.subtitle, restored.sections.single().subtitle)
        assertEquals(section.layout, restored.sections.single().layout)
        assertEquals(section.more, restored.sections.single().more)
        assertEquals(section.records.map { it.id }, restored.sections.single().records.map { it.id })
    }

    @Test fun parseHomePreservesShelfTitlesAndFeedContinuation() {
        val doc = JSONObject("""{
          "sectionListRenderer":{
            "contents":[
              {"musicCarouselShelfRenderer":{
                "header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"simpleText":"Quick picks"},"strapline":{"simpleText":"For you"}}},
                "contents":[{"musicTwoRowItemRenderer":{"title":{"simpleText":"First song"},"navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}}],
                "continuations":[{"nextContinuationData":{"continuation":"shelf-token"}}]
              }},
              {"musicShelfRenderer":{"title":{"simpleText":"Listen again"},
                "contents":[{"musicTwoRowItemRenderer":{"title":{"simpleText":"Second song"},"navigationEndpoint":{"watchEndpoint":{"videoId":"12345678901"}}}}]
              }}
            ],
            "continuations":[{"nextContinuationData":{"continuation":"feed-token"}}]
          }
        }""")
        val sections = InnerTubeClient.parseHomeSections(doc)
        assertEquals(listOf("Quick picks", "Listen again"), sections.map { it.title })
        assertEquals("For you", sections.first().subtitle)
        assertEquals(HomeLayout.LIST, sections.last().layout)
        assertEquals("feed-token", InnerTubeClient.homeContinuationOf(doc))
    }
}
