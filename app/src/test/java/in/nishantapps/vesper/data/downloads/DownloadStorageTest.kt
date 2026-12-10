package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class DownloadStorageTest {
    @Test fun formatBytesIsStableAndReadable() {
        assertEquals("512 B",formatBytes(512))
        assertEquals("1.0 KB",formatBytes(1024))
        assertEquals("1.5 KB",formatBytes(1536))
        assertEquals("2.0 MB",formatBytes(2L*1024*1024))
        assertEquals("1.0 GB",formatBytes(1024L*1024*1024))
    }
    @Test fun storageSplitsAudioArtworkLyricsAndPartials() {
        val root=kotlin.io.path.createTempDirectory().toFile()
        val lyrics=File(root,"lyrics").apply{mkdirs()}
        val downloads=File(root,"downloads").apply{mkdirs()}
        try {
            val id="local-"+UUID.randomUUID()
            File(downloads,"$id.audio").writeBytes(ByteArray(2048))
            File(downloads,"$id.jpg").writeBytes(ByteArray(512))
            File(downloads,"$id.part").writeBytes(ByteArray(256))
            File(downloads,"$id.meta.json").writeText("{}")
            File(lyrics,"a.json").writeText("x".repeat(100))
            val storage=measureStorage(downloads,lyrics)
            assertEquals(2048L,storage.audioBytes)
            assertEquals(512L,storage.coverBytes)
            assertEquals(100L,storage.lyricBytes)
            assertEquals(256L,storage.partialBytes)
            assertEquals(2048L+512L+100L+256L,storage.total)
            assertTrue(storage.summary().contains("2.0 KB audio"))
            assertTrue(storage.summary().contains("in progress"))
        } finally { root.deleteRecursively() }
    }
    @Test fun emptyFolderReportsNoDownloads() {
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val storage=measureStorage(root,null)
            assertTrue(storage.isEmpty)
            assertEquals("No downloads yet",storage.summary())
        } finally { root.deleteRecursively() }
    }
    @Test fun savedIdsOnlyIncludeFinishedAudio() {
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val layout=DownloadLayout(root)
            val a="local-"+UUID.randomUUID()
            val b="local-"+UUID.randomUUID()
            layout.audio(a).writeBytes(byteArrayOf(1,2,3))
            layout.part(b).writeBytes(byteArrayOf(1))
            assertEquals(setOf(a),savedAudioIds(root))
            assertNotNull(savedAudioFile(root,a))
            assertNull(savedAudioFile(root,b))
            assertNull(savedAudioFile(root,"../escape"))
        } finally { root.deleteRecursively() }
    }
    @Test fun stalePartialsAreCleanedButFinishedAudioIsKept() {
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val layout=DownloadLayout(root)
            val id="local-"+UUID.randomUUID()
            val part=layout.part(id).apply{writeBytes(byteArrayOf(1));setLastModified(0L)}
            val audio=layout.audio(id).apply{writeBytes(byteArrayOf(1));setLastModified(0L)}
            layout.cleanupStale()
            assertFalse(part.exists())
            assertTrue(audio.exists())
        } finally { root.deleteRecursively() }
    }
    @Test fun sha256MatchesKnownDigest() {
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val file=File(root,"sample.bin").apply{writeText("vesper")}
            assertEquals("ecc9bddb65dc44516ca3eae954eb6d06cbfe4c250cae103f68d5cf346a7cf703",sha256(file))
            assertTrue(sha256(file).matches(Regex("[a-f0-9]{64}")))
        } finally { root.deleteRecursively() }
    }
    @Test fun resumedFileHashesLikeTheWholeTransfer() {
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val whole=File(root,"whole.bin").apply{writeBytes("vesper music".toByteArray())}
            val part=File(root,"resumed.bin")
            part.appendBytes("vesper ".toByteArray())
            part.appendBytes("music".toByteArray())
            assertEquals(sha256(whole),sha256(part))
        } finally { root.deleteRecursively() }
    }
}
