package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HlsCryptoTest {
    private val key=ByteArray(16){it.toByte()}

    private fun encrypt(plain:ByteArray,key:ByteArray,iv:ByteArray):ByteArray {
        val cipher=Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE,SecretKeySpec(key,"AES"),IvParameterSpec(iv))
        return cipher.doFinal(plain)
    }

    @Test fun ivDefaultsToTheMediaSequenceNumber() {
        assertEquals(16,hlsIv(null,0L).size)
        assertArrayEquals(ByteArray(16),hlsIv(null,0L))
        val one=hlsIv(null,1L)
        assertEquals(1,one[15].toInt())
        assertEquals(0,one[0].toInt())
        val large=hlsIv(null,0x0102L)
        assertEquals(2,large[15].toInt())
        assertEquals(1,large[14].toInt())
    }

    @Test fun explicitIvOverridesTheSequence() {
        val iv=hlsIv(HlsKey("AES-128","k","0x000102030405060708090A0B0C0D0E0F"),99L)
        assertArrayEquals(ByteArray(16){it.toByte()},iv)
    }

    @Test fun shortExplicitIvIsLeftPadded() {
        val iv=hlsIv(HlsKey("AES-128","k","0x0102"),0L)
        assertEquals(1,iv[14].toInt())
        assertEquals(2,iv[15].toInt())
    }

    @Test fun aes128CbcSegmentsRoundTrip() {
        val plain="vesper segment payload".toByteArray()
        val iv=hlsIv(null,7L)
        val encrypted=encrypt(plain,key,iv)
        assertFalse(encrypted.contentEquals(plain))
        assertArrayEquals(plain,decryptHlsSegment(encrypted,key,iv))
    }

    @Test fun emptySegmentDecryptsToEmpty() {
        assertEquals(0,decryptHlsSegment(ByteArray(0),key,hlsIv(null,0L)).size)
    }

    @Test fun wrongKeyOrIvFails() {
        val iv=hlsIv(null,7L)
        val encrypted=encrypt("payload".toByteArray(),key,iv)
        assertThrows(Exception::class.java) { decryptHlsSegment(encrypted,ByteArray(16){9},iv) }
        assertThrows(Exception::class.java) { decryptHlsSegment(encrypted,key,hlsIv(null,8L)) }
    }

    @Test fun invalidKeyLengthIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            decryptHlsSegment(ByteArray(32),ByteArray(8),hlsIv(null,0L))
        }
    }
}
