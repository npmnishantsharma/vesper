package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class DownloadLogTest {
    @Test fun errorsKeepStatusAndCodeLocationButNotSecrets() {
        val cause=IOException("HTTP 403 https://example.test/audio?token=secret-token Authorization: Bearer secret-auth")
        val output=safeDownloadFailure(IllegalStateException("Cookie=secret-cookie",cause))
        assertTrue(output.contains("java.lang.IllegalStateException"))
        assertTrue(output.contains("java.io.IOException"))
        assertTrue(output.contains("http=403"))
        assertTrue(output.contains("DownloadLogTest"))
        assertFalse(output.contains("example.test"))
        assertFalse(output.contains("secret"))
        assertFalse(output.contains("Authorization"))
    }
    @Test fun taskLabelsAcceptOnlyGeneratedIdentifiers() {
        val id="12345678-1234-1234-1234-123456789abc"
        assertEquals(id,DownloadLog.task(id))
        assertEquals(id,DownloadLog.task("local-"+id))
        assertEquals("unknown",DownloadLog.task("https://example.test/?token=secret"))
        assertEquals("unknown",DownloadLog.task(null))
    }
    @Test fun exceptionChainsAreBounded() {
        var failure:Throwable=IOException("private message")
        repeat(20){failure=IllegalStateException("private message",failure)}
        assertEquals(3,Regex("caused_by=").findAll(safeDownloadFailure(failure)).count())
        assertFalse(safeDownloadFailure(failure).contains("private message"))
    }
}
