package `in`.nishantapps.vesper.data.updates

import org.junit.Assert.*
import org.junit.Test

class ReleaseNotesTest {
    private val history=parseReleaseHistory("""
        # Changelog

        ## [Unreleased]

        ## [0.1.2] — 2026-12-12

        ### Fixed · Playback
        - Fixed a buffer error.

        ## [0.1.1] — 2026-12-11

        ### New · Downloads
        - Save music.
        - Resume downloads.

        ### Improved · Performance
        - Faster scrolling.

        ## [0.1.0] — Initial release

        ### Added
        - Music playback.
    """.trimIndent())

    @Test fun parsesTagsDatesCategoriesAndAllEntries() {
        assertEquals(listOf("v0.1.2","v0.1.1","v0.1.0"),history.map{it.tag})
        assertEquals("2026-12-11",history[1].date)
        assertEquals(listOf("New · Downloads","Improved · Performance"),history[1].sections.map{it.title})
        assertEquals(listOf("Save music.","Resume downloads."),history[1].sections.first().entries)
    }

    @Test fun upgradeShowsAllSkippedVersionsButNotFutureReleases() {
        assertEquals(listOf("v0.1.2","v0.1.1"),notesSince(history,"0.1.0","0.1.2").map{it.tag})
        assertEquals(listOf("v0.1.1"),notesSince(history,null,"0.1.1").map{it.tag})
        assertEquals("v0.1.0",previousNotes(history,"0.1.1")?.tag)
    }

    @Test fun automaticSheetOnlyOnUpgradeOrNewDebugVersion() {
        assertFalse(shouldShowChangelog(null,"0.1.1",false,false))
        assertTrue(shouldShowChangelog(null,"0.1.1",true,false))
        assertTrue(shouldShowChangelog("0.1.0","0.1.1",true,false))
        assertFalse(shouldShowChangelog("0.1.1","0.1.1",true,false))
        assertFalse(shouldShowChangelog("0.1.2","0.1.1",true,false))
        assertTrue(shouldShowChangelog(null,"0.1.1",false,true))
        assertFalse(shouldShowChangelog("0.1.1","0.1.1",false,true))
    }

    @Test fun updaterUsesNewRepositoryAndRejectsOldAssetUrls() {
        assertEquals("https://github.com/vespermusicapp/vesper/releases",UPDATE_RELEASES)
        val json=org.json.JSONObject().put("tag_name","v0.1.1").put("assets",org.json.JSONArray()
            .put(org.json.JSONObject().put("name","Vesper-v0.1.1.apk")
                .put("browser_download_url","https://github.com/npmnishantsharma/vesper/releases/download/v0.1.1/Vesper-v0.1.1.apk")))
        assertNull(parseGitHubRelease(json)?.apkUrl)
    }
}
