package `in`.nishantapps.vesper.playback.lyrics

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PaxsenixLyricsTest {
    private val q=LyricQuery("abcdefghijk","Morning Light","Sample Artist","Sample Album",180)
    private fun item(id:Long,title:String="Morning Light",artist:String="Sample Artist",ms:Long=180000,
        album:String="Sample Album")=JSONObject().put("trackId",id).put("trackName",title)
        .put("artistName",artist).put("trackTimeMillis",ms).put("collectionName",album)
    private fun results(vararg items:JSONObject)=JSONObject().put("results",JSONArray(items.toList()))
    @Test fun picksMatchingRecordingRatherThanFirstResult() {
        assertEquals(2L,resolveAppleLyricsId(results(item(1,artist="Other Artist"),
            item(2,ms=180200),item(3,ms=182000)),q))
    }
    @Test fun rejectsWrongVersionsAndMissingDuration() {
        assertNull(resolveAppleLyricsId(results(item(1,title="Morning Light (Live)"),
            item(2,ms=190000),item(3,ms=0),item(4,artist="Other Artist")),q))
    }
    @Test fun normalizedTitleAndArtistMatch() {
        assertEquals(1L,resolveAppleLyricsId(results(item(1,title="MORNING  LIGHT",artist="Sample-Artist")),q))
    }
    @Test fun rawTtmlKeepsRealWordTimingAndCredit() {
        val raw="""<tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="1s" end="3s"><span begin="1s" end="2s">Soft </span><span begin="2s" end="3s">light</span></p>
            </div></body></tt>"""
        val parsed=parsePaxsenixLyrics(raw,q)!!
        assertEquals(LyricsSource.PAXSENIX,parsed.provider)
        assertEquals("Apple Music",parsed.upstream)
        assertEquals("Soft light",parsed.lines.single().cue.text)
        assertEquals(listOf(TimedWord(0,5,1000,2000),TimedWord(5,10,2000,3000)),parsed.lines.single().words)
        assertEquals(parsed,parsePaxsenixLyrics(JSONObject().put("ttml",raw).toString(),q))
        assertNull(parsePaxsenixLyrics("""{"error":"Unavailable"}""",q))
    }
}
