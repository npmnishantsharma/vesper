package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SabrAssemblerTest {
    private fun withTemp(block:(File)->Unit) {
        val file=File.createTempFile("sabr",".part")
        try { block(file) } finally { file.delete() }
    }

    private fun bytes(vararg values:Int)=ByteArray(values.size){values[it].toByte()}

    @Test fun contiguousChunksBuildTheFileInOrder() =withTemp { file ->
        val assembler=SabrAssembler(file)
        try {
            assertEquals(3,assembler.append(0,3,bytes(1,2,3)))
            assertEquals(6,assembler.append(3,6,bytes(4,5,6)))
        } finally { assembler.close() }
        assertArrayEquals(bytes(1,2,3,4,5,6),file.readBytes())
    }

    @Test fun duplicateChunksAreIgnored() =withTemp { file ->
        val assembler=SabrAssembler(file)
        try {
            assembler.append(0,4,bytes(1,2,3,4))
            assertEquals(4,assembler.append(0,4,bytes(1,2,3,4)))
        } finally { assembler.close() }
        assertArrayEquals(bytes(1,2,3,4),file.readBytes())
    }

    @Test fun partialOverlapAppendsOnlyTheNewTail() =withTemp { file ->
        val assembler=SabrAssembler(file)
        try {
            assembler.append(0,4,bytes(1,2,3,4))
            assertEquals(8,assembler.append(0,8,bytes(1,2,3,4,5,6,7,8)))
        } finally { assembler.close() }
        assertArrayEquals(bytes(1,2,3,4,5,6,7,8),file.readBytes())
    }

    @Test fun gapsAreRejectedInsteadOfLeavingHoles() =withTemp { file ->
        val assembler=SabrAssembler(file)
        try {
            assembler.append(0,4,bytes(1,2,3,4))
            assertThrows(IllegalArgumentException::class.java) {
                assembler.append(8,12,bytes(9,10,11,12))
            }
        } finally { assembler.close() }
        assertArrayEquals(bytes(1,2,3,4),file.readBytes())
    }

    @Test fun resumeTruncatesToTheRecordedPrefix() =withTemp { file ->
        file.writeBytes(bytes(1,2,3,4,5,6))
        val assembler=SabrAssembler(file)
        try {
            assertEquals(3,assembler.resumeFrom(3))
            assertEquals(5,assembler.append(3,5,bytes(4,5)))
        } finally { assembler.close() }
        assertArrayEquals(bytes(1,2,3,4,5),file.readBytes())
    }

    @Test fun resumeBeyondTheFileKeepsEverything() =withTemp { file ->
        file.writeBytes(bytes(1,2,3))
        val assembler=SabrAssembler(file)
        try { assertEquals(3,assembler.resumeFrom(999)) } finally { assembler.close() }
        assertArrayEquals(bytes(1,2,3),file.readBytes())
    }

    @Test fun oversizeAndTruncatedChunksAreRejected() =withTemp { file ->
        val assembler=SabrAssembler(file)
        try {
            assertThrows(IllegalArgumentException::class.java) {
                assembler.append(0,4,bytes(1,2))
            }
            assertThrows(IllegalArgumentException::class.java) {
                assembler.append(0,8,bytes(1,2,3,4),limit=4)
            }
        } finally { assembler.close() }
        assertEquals(0,file.length())
    }

    @Test fun negativeRangesAreRejected() =withTemp { file ->
        val assembler=SabrAssembler(file)
        try {
            assertThrows(IllegalArgumentException::class.java) { assembler.append(-1,4,bytes(1,2,3,4,5)) }
            assertThrows(IllegalArgumentException::class.java) { assembler.append(4,2,bytes(1,2,3)) }
        } finally { assembler.close() }
    }
}

class AudioContainerTest {
    private fun head(vararg values:Int)=ByteArray(values.size){values[it].toByte()}

    @Test fun knownAudioContainersAreRecognised() {
        assertTrue(looksLikeAudioContainer(head(0x47,0x40,0x11,0x10)))                       // MPEG-TS
        assertTrue(looksLikeAudioContainer(head(0x1A,0x45,0xDF,0xA3)))                       // WebM
        assertTrue(looksLikeAudioContainer(head(0x4F,0x67,0x67,0x53)))                       // Ogg
        assertTrue(looksLikeAudioContainer(head(0x49,0x44,0x33,0x04)))                       // ID3
        assertTrue(looksLikeAudioContainer(head(0xFF,0xF1,0x50,0x80)))                       // ADTS
        assertTrue(looksLikeAudioContainer(byteArrayOf(0,0,0,32)+"ftypisom".toByteArray()))  // fMP4
        assertTrue(looksLikeAudioContainer(byteArrayOf(0,0,0,32)+"stypmsdh".toByteArray()))
        assertTrue(looksLikeAudioContainer(byteArrayOf(0,0,0,32)+"moof".toByteArray()))
    }

    @Test fun losslessAndLegacyContainersAreRecognised() {
        assertTrue(looksLikeAudioContainer(head(0x66,0x4C,0x61,0x43)))   // fLaC
        assertTrue(looksLikeAudioContainer(head(0x52,0x49,0x46,0x46)))   // RIFF/WAV
        assertTrue(looksLikeAudioContainer(head(0x46,0x4F,0x52,0x4D)))   // AIFF
        assertTrue(looksLikeAudioContainer(head(0x23,0x21,0x41,0x4D)))   // AMR
        assertTrue(looksLikeAudioContainer(head(0x63,0x61,0x66,0x66)))   // CAF
        assertTrue(looksLikeAudioContainer(head(0x0B,0x77,0x00,0x00)))   // AC-3
        assertTrue(looksLikeAudioContainer(head(0xFF,0xFB,0x90,0x00)))   // MP3 frame
    }

    @Test fun otherPayloadsAreRejected() {
        assertFalse(looksLikeAudioContainer(ByteArray(0)))
        assertFalse(looksLikeAudioContainer(head(0x3C,0x21,0x44,0x4F)))                      // html
        assertFalse(looksLikeAudioContainer("#EXTM3U".toByteArray()))
        assertFalse(looksLikeAudioContainer(byteArrayOf(0,0,0,32)+"junk".toByteArray()))
    }
}
