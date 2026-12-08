package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import org.junit.Assert.*
import org.junit.Test

class LyricAlignmentTest {
    @Test fun estimatesRespectLineBoundsAndLongInstrumentalGaps() {
        val cue=YouTubeTranscriptCue(1000,30000,"Soft morning light")
        val words=estimateWordTiming(cue)
        assertEquals(3,words.size)
        assertEquals(1000L,words.first().startMs)
        assertTrue(words.last().endMs<10000)
        assertTrue(words.zipWithNext().all{(a,b)->a.endMs==b.startMs})
        assertEquals(listOf("Soft","morning","light"),words.map{cue.text.substring(it.from,it.to)})
        assertTrue(estimateWordTiming(YouTubeTranscriptCue(0,3000,"[Instrumental]")).isEmpty())
        assertTrue(estimateWordTiming(YouTubeTranscriptCue(0,0,"Soft morning")).isEmpty())
    }
    @Test fun respectsUnicodeAndPreservesTrueTimings() {
        val cue=YouTubeTranscriptCue(1000,3000,"नीला आसमान")
        val words=estimateWordTiming(cue)
        assertEquals(listOf("नीला","आसमान"),words.map{cue.text.substring(it.from,it.to)})
        val original=RichLyrics(listOf(WordLyricLine(cue,words)),"","","")
        assertSame(original,estimatedLyrics(original,emptyList(),"test"))
    }
    @Test fun sourceCreditAndEstimatedLabelAreSeparate() {
        val cue=YouTubeTranscriptCue(1000,2000,"Morning light rises")
        val result=estimatedLyrics(null,listOf(cue),"LRCLIB")!!
        assertEquals("LRCLIB",result.creditOverride)
        assertEquals("Estimated word timing",result.timingNote)
        assertTrue(result.hasWordTiming)
    }
    @Test fun decodesOnlyCompletedSubwordsAndUsesMediaTime() {
        val result=completeHeardWords(arrayOf("▁MORN","ING","▁LIGHT","▁RI","SES"),
            floatArrayOf(.25f,.4f,.75f,1f,1.2f),2000)
        assertEquals(listOf(HeardWord("morning",2250),HeardWord("light",2750)),result)
    }
    @Test fun confidentMatchesRefineButCannotCrossLineBounds() {
        val cue=YouTubeTranscriptCue(1000,3000,"Soft morning light")
        val line=WordLyricLine(cue,estimateWordTiming(cue))
        val result=refineLyricLine(line,listOf(HeardWord("soft",1150),HeardWord("morning",2200),HeardWord("light",3250)))!!
        assertEquals(listOf(1150L,2200L,3250L),result.map{it.startMs})
        assertTrue(result.zipWithNext().all{(a,b)->a.endMs==b.startMs})
        assertTrue(result.last().endMs<=4000)
        assertNull(refineLyricLine(line,listOf(HeardWord("soft",100),HeardWord("morning",900))))
        assertNull(refineLyricLine(line,listOf(HeardWord("soft",1500),HeardWord("cloud",2200))))
    }
    @Test fun ambiguousRepeatedPairsAreNotTrusted() {
        val cue=YouTubeTranscriptCue(1000,2000,"go now go now")
        val line=WordLyricLine(cue,estimateWordTiming(cue))
        assertNull(refineLyricLine(line,listOf(HeardWord("go",1800),HeardWord("now",2200))))
    }
}
