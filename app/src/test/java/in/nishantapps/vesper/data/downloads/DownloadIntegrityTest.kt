package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class DownloadIntegrityTest {
    private val id="local-"+UUID.randomUUID()
    private fun meta(bytes:Long=1000L,sha:String="a".repeat(64))=DownloadIntegrity(id,sha,bytes,240,256,"audio/mp4",
        DownloadQuality.HIGH,123L)

    @Test fun codecRoundTripsEveryField() {
        val value=meta()
        assertEquals(value,DownloadIntegrityCodec.decode(DownloadIntegrityCodec.encode(value)))
    }
    @Test fun codecRejectsForeignIdsAndBadDigests() {
        assertNull(DownloadIntegrityCodec.decode("not json"))
        assertNull(DownloadIntegrityCodec.decode(null))
        val badId=DownloadIntegrity("../../etc/passwd","",1,1,1)
        assertNull(DownloadIntegrityCodec.decode(DownloadIntegrityCodec.encode(badId)))
        val badSha=meta(sha="zzz")
        assertNull(DownloadIntegrityCodec.decode(DownloadIntegrityCodec.encode(badSha)))
    }
    @Test fun verdictsDetectMissingTruncatedAndDamagedFiles() {
        assertEquals(IntegrityVerdict.MISSING,integrityVerdict(meta(),null))
        assertEquals(IntegrityVerdict.MISSING,integrityVerdict(meta(),0L))
        assertEquals(IntegrityVerdict.SIZE_MISMATCH,integrityVerdict(meta(bytes=1000),999))
        assertEquals(IntegrityVerdict.UNVERIFIED,integrityVerdict(null,1000))
        assertEquals(IntegrityVerdict.VERIFIED,integrityVerdict(meta(),1000))
        assertEquals(IntegrityVerdict.CHECKSUM_MISMATCH,integrityVerdict(meta(),1000,"b".repeat(64)))
        assertEquals(IntegrityVerdict.VERIFIED,integrityVerdict(meta(),1000,"A".repeat(64).lowercase()))
    }
    @Test fun healthyOnlyCoversVerifiedAndUnverified() {
        assertTrue(IntegrityVerdict.VERIFIED.healthy)
        assertTrue(IntegrityVerdict.UNVERIFIED.healthy)
        assertFalse(IntegrityVerdict.CHECKSUM_MISMATCH.healthy)
        assertFalse(IntegrityVerdict.SIZE_MISMATCH.healthy)
        assertFalse(IntegrityVerdict.UNREADABLE.healthy)
    }
}
