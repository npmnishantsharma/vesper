package `in`.nishantapps.vesper.data.updates

import org.junit.Assert.*
import org.junit.Test

class UpdateDownloadTest {
    @Test fun onlyOfficialHttpsAssetRedirectsAreAccepted() {
        assertTrue(allowedUpdateRedirect("$UPDATE_RELEASES/download/v0.1.2/Vesper-v0.1.2.apk"))
        assertTrue(allowedUpdateRedirect("https://release-assets.githubusercontent.com/object?token=opaque"))
        assertTrue(allowedUpdateRedirect("https://objects.githubusercontent.com/object"))
        assertFalse(allowedUpdateRedirect("https://github.com/other/repo/releases/download/v1.0.0/file.apk"))
        assertFalse(allowedUpdateRedirect("http://release-assets.githubusercontent.com/object"))
        assertFalse(allowedUpdateRedirect("https://release-assets.githubusercontent.com.evil.example/object"))
        assertFalse(allowedUpdateRedirect("https://user@release-assets.githubusercontent.com/object"))
        assertFalse(allowedUpdateRedirect("https://release-assets.githubusercontent.com:8443/object"))
        assertFalse(allowedUpdateRedirect("file:///tmp/update.apk"))
    }
    @Test fun checksumRequiresExactlyTheAdvertisedFile() {
        val hash="ab".repeat(32)
        val name="Vesper-v0.1.2.apk"
        assertEquals(hash,parseUpdateChecksum(hash.uppercase()+"  "+name+"\n",name))
        assertEquals(hash,parseUpdateChecksum(hash+" *"+name,name))
        assertNull(parseUpdateChecksum(hash+"  other.apk",name))
        assertNull(parseUpdateChecksum(hash+"  ../"+name,name))
        assertNull(parseUpdateChecksum(hash+"  "+name+"\n"+hash+"  other.apk",name))
        assertNull(parseUpdateChecksum("xyz  "+name,name))
    }
    @Test fun stableTagsOnlyCreateSafeNames() {
        assertEquals("Vesper-v0.1.2.apk",updateFileName("v0.1.2"))
        assertNull(updateFileName("../0.1.2"))
        assertNull(updateFileName("v0.1.2-beta.1"))
    }
}
