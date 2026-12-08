package `in`.nishantapps.vesper.data.updates

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class GitHubUpdatesTest {
    private fun release(tag:String="v0.2.0",url:String="$UPDATE_RELEASES/download/v0.2.0/Vesper-v0.2.0.apk")=
        JSONObject().put("tag_name",tag).put("body","### Fixed\nPlayback")
            .put("assets",JSONArray().put(JSONObject().put("name","Vesper-v0.2.0.apk").put("browser_download_url",url)))
    @Test fun semanticVersionOrdering() {
        assertTrue(AppVersion.parse("0.10.0")!! > AppVersion.parse("0.9.9")!!)
        assertTrue(AppVersion.parse("1.0.0")!! > AppVersion.parse("1.0.0-beta.2")!!)
        assertTrue(AppVersion.parse("1.0.0-beta.10")!! > AppVersion.parse("1.0.0-beta.2")!!)
        assertNull(AppVersion.parse("latest"))
        assertNull(AppVersion.parse("v999999999999.0.0"))
    }
    @Test fun correctAvailableAsset() {
        val r=parseGitHubRelease(release())!!
        assertEquals("$UPDATE_RELEASES/download/v0.2.0/Vesper-v0.2.0.apk",r.apkUrl)
        assertTrue(compareRelease("0.1.0",r) is UpdateResult.Available)
        assertTrue(compareRelease("0.2.0",r) is UpdateResult.Current)
        assertTrue(compareRelease("0.3.0",r) is UpdateResult.Current)
    }
    @Test fun rejectsForeignAssetLinks() {
        assertNull(parseGitHubRelease(release(url="https://example.org/Vesper-v0.2.0.apk"))!!.apkUrl)
        assertNull(parseGitHubRelease(release(url="$UPDATE_RELEASES/download/v0.2.0/other.apk"))!!.apkUrl)
    }
    @Test fun rejectsUnstableAndDraft() {
        assertNull(parseGitHubRelease(release().put("draft",true)))
        assertNull(parseGitHubRelease(release().put("prerelease",true)))
        assertNull(parseGitHubRelease(release("v0.2.0-beta.1")))
    }
}
