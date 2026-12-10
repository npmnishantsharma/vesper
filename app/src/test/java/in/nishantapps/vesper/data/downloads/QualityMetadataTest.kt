package `in`.nishantapps.vesper.data.downloads

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QualityMetadataTest {
    @Test fun readsActualFormatMetadataWithoutMediaUrls() {
        val doc=JSONObject("""{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[
            {"itag":251,"mimeType":"audio/webm; codecs=opus","bitrate":160000,"averageBitrate":135000,"audioSampleRate":"48000","audioChannels":2,"contentLength":"3500000","url":"https://example.invalid/private"},
            {"itag":18,"mimeType":"video/mp4","bitrate":300000}
        ]}}""")
        val format=reportedAudioMetadata(doc).single()
        assertEquals("",format.url)
        assertEquals(135,format.bitrateKbps)
        assertEquals("Opus",format.codec)
        assertEquals(48000,format.sampleRateHz)
        assertEquals(2,format.channelCount)
        assertEquals(3500000L,format.contentLength)
        val profile=qualityProfile(listOf(format))!!
        val restored=QualityCatalogCodec.decode(QualityCatalogCodec.encode(mapOf("test" to profile)))["test"]
        assertEquals(profile,restored)
    }
    @Test fun deniesUnavailableAndProtectedResponses(){
        assertTrue(reportedAudioMetadata(JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")).isEmpty())
        assertTrue(reportedAudioMetadata(JSONObject("""{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"mimeType":"audio/mp4","bitrate":128000,"drmFamilies":["x"]}]}}""")).isEmpty())
    }
    @Test fun absentMetadataIsNotInvented(){
        val f=reportedAudioMetadata(JSONObject("""{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"mimeType":"audio/opus","bitrate":128000}]}}""")).single()
        assertNull(f.sampleRateHz);assertNull(f.channelCount);assertNull(f.contentLength)
    }
    @Test fun losslessnessIsCodecBasedNotBitrateBased(){
        assertEquals("Lossless encoding",encodingLabel("FLAC"))
        assertEquals("Lossless encoding",encodingLabel("ALAC"))
        assertEquals("Lossy",encodingLabel("Opus"))
        assertEquals("Unknown",encodingLabel(""))
    }
    @Test fun albumPrefetchSkipsFreshCatalogButRefreshesStaleOrPartialRemoteData(){
        val now=1_800_000_000_000L
        val complete=qualityProfile(listOf(AudioFormatInfo(bitrateKbps=48,mimeType="audio/opus"),AudioFormatInfo(bitrateKbps=128,mimeType="audio/opus")),now-1000)!!
        assertTrue(qualityCacheFresh(complete,true,now))
        assertFalse(qualityCacheFresh(complete.copy(updatedAt=now-QUALITY_CACHE_TTL_MS),true,now))
        assertFalse(qualityCacheFresh(complete.copy(updatedAt=now+1),true,now))
        val partial=complete.copy(tiers=complete.tiers.take(1))
        assertFalse(qualityCacheFresh(partial,true,now))
        assertTrue(qualityCacheFresh(partial,false,now))
        assertFalse(qualityCacheFresh(null,true,now))
        assertFalse(qualityCacheFresh(estimatedQualityProfile(),true,now))
    }
}
