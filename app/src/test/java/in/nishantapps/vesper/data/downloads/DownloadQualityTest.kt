package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class DownloadQualityTest {
    private fun formats(vararg kbps:Int)=kbps.mapIndexed{i,rate->
        AudioFormatInfo(i+1,rate,"audio/mp4","https://audio.example/$i") }

    @Test fun tiersFollowTheActualFormats() {
        val profile=qualityProfile(formats(64,128,256))!!
        assertTrue(profile.verified)
        assertEquals(listOf(64,128,256),profile.bitrates)
        assertEquals(64,profile.kbps(DownloadQuality.LOW))
        assertEquals(128,profile.kbps(DownloadQuality.MEDIUM))
        assertEquals(256,profile.kbps(DownloadQuality.HIGH))
        assertEquals(256,profile.highest?.kbps)
    }
    @Test fun selectionMatchesTheBadge() {
        val list=formats(48,64,128,160,256)
        val profile=qualityProfile(list)!!
        DownloadQuality.entries.forEach { quality ->
            assertEquals(profile.kbps(quality),selectFormatForQuality(list,quality)?.bitrateKbps)
        }
        assertEquals(48,selectFormatForQuality(list,DownloadQuality.LOW)?.bitrateKbps)
        assertEquals(256,selectFormatForQuality(list,DownloadQuality.HIGH)?.bitrateKbps)
    }
    @Test fun drcFormatsAreAvoidedWhenAClearStreamExists() {
        val clear=formats(128)
        val drc=listOf(AudioFormatInfo(9,300,"audio/webm","https://audio.example/drc",null,true))
        val profile=qualityProfile(clear+drc)!!
        assertEquals(128,profile.highest?.kbps)
        assertEquals(128,selectFormatForQuality(clear+drc,DownloadQuality.HIGH)?.bitrateKbps)
    }
    @Test fun singleFormatStillOffersEveryTier() {
        val profile=qualityProfile(formats(128))!!
        assertEquals(3,profile.tiers.size)
        assertEquals(listOf(128),profile.bitrates)
        assertEquals(128,profile.kbps(DownloadQuality.LOW))
        assertEquals(128,profile.kbps(DownloadQuality.HIGH))
    }
    @Test fun profileIgnoresNonAudioAndEmptyInput() {
        assertNull(qualityProfile(emptyList()))
        assertNull(qualityProfile(listOf(AudioFormatInfo(1,0,"audio/mp4","https://audio.example/zero"))))
        assertNotNull(qualityProfile(listOf(AudioFormatInfo(1,128,"application/octet-stream","https://audio.example/x"))))
    }
    @Test fun badgeAndDescriptionNeverInventBitrates() {
        val estimated=estimatedQualityProfile()
        assertFalse(estimated.verified)
        assertEquals("LQ·MQ·HQ",estimated.badge())
        assertTrue(estimated.bitrates.isEmpty())
        assertTrue(estimated.contentDescription().contains("low, medium and high"))
        val verified=qualityProfile(formats(64,128,256))!!
        assertEquals("64k·128k·256k",verified.badge())
        assertEquals("64 / 128 / 256 kbps",verified.bitrateLabel())
    }
    @Test fun codecLabelsCoverProviderMimeTypes() {
        assertEquals("AAC",codecLabel("audio/mp4"))
        assertEquals("AAC",codecLabel("audio/mp4; codecs=\"mp4a.40.2\""))
        assertEquals("Opus",codecLabel("audio/webm"))
        assertEquals("MP3",codecLabel("audio/mpeg"))
        assertEquals("",codecLabel(""))
    }
    @Test fun lowQualityOnlyWarnsForTinyStreams() {
        assertTrue(qualityProfile(formats(48,64))!!.isLowQualityOnly())
        assertFalse(qualityProfile(formats(64,128,256))!!.isLowQualityOnly())
    }
    @Test fun qualityNamesRoundTripAndFallBackSafely() {
        assertEquals(DownloadQuality.LOW,DownloadQuality.of("low"))
        assertEquals(DownloadQuality.MEDIUM,DownloadQuality.of(" MEDIUM "))
        assertEquals(DownloadQuality.HIGH,DownloadQuality.of("not-a-quality"))
        assertEquals(DownloadQuality.HIGH,DownloadQuality.of(null))
        assertEquals(DownloadQuality.LOW,DownloadQuality.nearest(64))
        assertEquals(DownloadQuality.MEDIUM,DownloadQuality.nearest(160))
        assertEquals(DownloadQuality.HIGH,DownloadQuality.nearest(256))
    }
}
