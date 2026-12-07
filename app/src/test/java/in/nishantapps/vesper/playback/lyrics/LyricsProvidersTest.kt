package `in`.nishantapps.vesper.playback.lyrics

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LyricsProvidersTest {
    private val q=LyricQuery("abcdefghijk","Example","Artist","Album",10)
    @Test fun enhancedLrcUsesRealBoundaries() {
        val lines=parseEnhancedLrc("[00:01.00]<00:01.00>First <00:01.50>word<00:02.00>\n[00:03.00]Next line",10000)
        assertEquals("First word",lines.first().cue.text)
        assertEquals(listOf(TimedWord(0,6,1000,1500),TimedWord(6,10,1500,2000)),lines.first().words)
        assertTrue(lines.last().words.isEmpty())
    }
    @Test fun lyricsPlusUsesAbsoluteMilliseconds() {
        val doc=JSONObject("""{"metadata":{"source":"Example"},"lyrics":[
          {"time":1000,"duration":1000,"text":"Hello world","syllabus":[
             {"time":1000,"duration":200,"text":"Hel"},{"time":1200,"duration":300,"text":"lo "},{"time":1500,"duration":500,"text":"world"}]},
          {"time":3000,"duration":1000,"text":"Another line","transliteration":{"text":"sample"}}]}""")
        val result=parseLyricsPlus(doc,q)!!
        assertEquals(3,result.granularity())
        assertEquals("sample",result.lines[1].romanization)
        assertEquals(TimedWord(6,11,1500,2000),result.lines[0].words.last())
    }
    @Test fun qrcAndPriority() {
        val words=parseQrc("[1000,1000]First (1000,500)word(1500,500)",10000)
        assertEquals("First word",words.single().cue.text)
        val qq=RichLyrics(words,q.videoId.orEmpty(),"","",LyricsSource.QQ)
        val line=qq.copy(lines=words.map { it.copy(words=emptyList()) },provider=LyricsSource.KUGOU)
        val simp=qq.copy(provider=LyricsSource.SIMPMUSIC)
        assertEquals(2,qq.granularity())
        assertEquals(LyricsSource.QQ,bestLyrics(listOf(line,simp,qq),listOf(LyricsSource.KUGOU,LyricsSource.QQ,LyricsSource.SIMPMUSIC))?.provider)
        assertEquals(LyricsSource.SIMPMUSIC,bestLyrics(listOf(qq,simp),listOf(LyricsSource.SIMPMUSIC,LyricsSource.QQ))?.provider)
    }
    @Test fun simpRejectsDifferentVideo() {
        val doc=JSONObject().put("success",true).put("data",org.json.JSONArray().put(JSONObject()
            .put("videoId","12345678901").put("syncedLyrics","[00:01]Test\n[00:02]Example")))
        assertNull(parseSimpLyrics(doc,q))
    }
}
