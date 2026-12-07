package `in`.nishantapps.vesper.data.catalog



import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

class InnerTubeTransportTest {
    private val payload = "{\"response\":\"decoded\"}".toByteArray(Charsets.UTF_8)

    @Test
    fun decodesGzipAndDeflateResponses() {
        assertDecoded(encode(payload, ::GZIPOutputStream), "gzip")
        assertDecoded(encode(payload, ::DeflaterOutputStream), "deflate")
    }

    @Test
    fun decodesStackedEncodingsInReverseOrder() {
        val gzip = encode(payload, ::GZIPOutputStream)
        val stacked = encode(gzip, ::DeflaterOutputStream)
        assertDecoded(stacked, "gzip, deflate")
    }

    private fun assertDecoded(bytes: ByteArray, encoding: String) {
        val decoded = InnerTubeClient.decodeContentEncoding(ByteArrayInputStream(bytes), encoding)
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertEquals(String(payload, Charsets.UTF_8), decoded)
    }

    private fun encode(bytes: ByteArray, compressor: (ByteArrayOutputStream) -> java.io.OutputStream): ByteArray {
        val output = ByteArrayOutputStream()
        compressor(output).use { it.write(bytes) }
        return output.toByteArray()
    }
}