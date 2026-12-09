package `in`.nishantapps.vesper.playback.lyrics

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WordLyricsTest {
    private val ttml="""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
        <head><metadata><itunes:iTunesMetadata><itunes:transliterations><itunes:transliteration>
            <itunes:text for="L1">sample pronunciation</itunes:text>
        </itunes:transliteration></itunes:transliterations></itunes:iTunesMetadata></metadata></head>
        <body><div><p begin="1s" end="3s" itunes:key="L1"><span begin="1s" end="1.5s">Hel</span><span begin="1.5s" end="2s">lo</span> <span begin="2s" end="3s">world</span><span ttm:role="x-translation">example translation</span></p>
        <p begin="00:04.000" end="00:05.000">Another line</p></div></body></tt>"""

    @Test fun parsesTimedSyllablesWithoutInsertingSpaces() {
        val lines=parseWordTtml(ttml,10000)
        assertEquals(2,lines.size)
        val first=lines.first()
        assertEquals("Hello world",first.cue.text)
        assertEquals(listOf(TimedWord(0,3,1000,1500),TimedWord(3,5,1500,2000),TimedWord(6,11,2000,3000)),first.words)
        assertEquals("example translation",first.translation)
        assertEquals("sample pronunciation",first.romanization)
        assertTrue(lines[1].words.isEmpty())
    }

    @Test fun backgroundVocalsKeepIndependentTimingAndOffsets() {
        val input="""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
        <p begin="1s" end="4s"><span begin="1s" end="2s">Lead</span> <span begin="2s" end="4s">voice</span><span ttm:role="x-bg" begin="2s" end="3.5s"><span begin="2s" end="3.5s">Echo</span></span></p>
        </div></body></tt>"""
        val lead=parseWordTtml(input,10000).single()
        assertEquals("Lead voice",lead.cue.text)
        val bg=lead.background.single()
        assertEquals("Echo",bg.cue.text)
        assertEquals(TimedWord(0,4,2000,3500),bg.words.single())
        assertEquals(.5f,bg.words.single().progress(2750),.001f)
    }

    @Test fun timingUsesExplicitProviderValues() {
        assertEquals(1234L,parseLyricTime("00:01.234"))
        assertEquals(62345L,parseLyricTime("00:01:02.345"))
        assertEquals(1250L,parseLyricTime("1250ms"))
        assertEquals(1500L,parseLyricTime("1.5s"))
        assertNull(parseLyricTime("00:75"))
        assertNull(parseLyricTime("NaN"))
        val w=TimedWord(0,4,1000,2000)
        assertEquals(0f,w.progress(500),.001f)
        assertEquals(.5f,w.progress(1500),.001f)
        assertEquals(1f,w.progress(2500),.001f)
    }

    @Test fun singleSpanAndLineOnlyAreNotWordSync() {
        val lines=parseWordTtml("""<tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="1s" end="2s"><span begin="1s" end="2s">One line</span></p>
            <p begin="3s" end="4s">Two</p><p>No timings</p>
            </div></body></tt>""",10000)
        assertEquals(2,lines.size)
        assertTrue(lines.all { it.words.isEmpty() })
    }

    @Test fun forbidsDtdAndRejectsWrongTrack() {
        assertTrue(parseWordTtml("""<!DOCTYPE tt [<!ENTITY bad SYSTEM "file:///etc/passwd">]><tt>&bad;</tt>""",10000).isEmpty())
        val response=JSONObject().put("success",true).put("data",JSONObject()
            .put("videoId","abcdefghijk").put("song","Example").put("artist","Example Artist")
            .put("duration",10).put("format","ttml").put("lyrics",ttml)
            .put("submitter",JSONObject().put("displayName","Example contributor").put("keyId","test-curator")))
        val result=parseUnisonLyrics(response,"abcdefghijk","Example","Example Artist",10)!!
        assertTrue(result.hasWordTiming)
        assertEquals("test-curator",result.contributorId)
        assertNull(parseUnisonLyrics(response,"12345678901","Example","Example Artist",10))
        assertNull(parseUnisonLyrics(response,null,"Wrong title","Example Artist",10))
        assertNull(parseUnisonLyrics(response,null,"Example","Example Artist",20))
    }
}
