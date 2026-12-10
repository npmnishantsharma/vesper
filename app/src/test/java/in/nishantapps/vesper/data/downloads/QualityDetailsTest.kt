package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class QualityDetailsTest {
    @Test fun estimatedBadgesExplicitlyMarkEstimates(){
        assertEquals(listOf("LQ ~64k","MQ ~160k","HQ ~256k"),estimatedQualityProfile().detailBadgeLabels())
    }
    @Test fun singleObservedFormatDoesNotInventOtherTiers(){
        val profile=TrackQualityProfile(listOf(QualityTier(DownloadQuality.MEDIUM,135,"Opus")),listOf(135),true)
        assertEquals(listOf("135k"),profile.detailBadgeLabels())
    }
    @Test fun observedTierLabelsUseActualRates(){
        val profile=TrackQualityProfile(listOf(QualityTier(DownloadQuality.LOW,48,"AAC"),QualityTier(DownloadQuality.MEDIUM,128,"Opus"),QualityTier(DownloadQuality.HIGH,192,"Opus")),listOf(48,128,192),true)
        assertEquals(listOf("LQ 48k","MQ 128k","HQ 192k"),profile.detailBadgeLabels())
    }
    @Test fun sizeEstimateUsesBitsAndDuration(){
        assertEquals(3_600_000L,estimatedAudioBytes(160,180))
        assertNull(estimatedAudioBytes(160,0))
        assertNull(estimatedAudioBytes(0,180))
    }
}
