package `in`.nishantapps.vesper.data.account

import `in`.nishantapps.vesper.ui.account.*

import org.junit.Assert.*
import org.junit.Test

class YouTubeAccountTest {
    @Test fun anonymousSessionDoesNotGenerateAuthentication() {
        assertTrue(musicSessionHeaders("PREF=demo", 123L).isEmpty())
        assertTrue(musicSessionHeaders("SAPISID=", 123L).isEmpty())
    }

    @Test fun signedInHeadersAreOriginBound() {
        val dummy = "SAPISID=not-a-real-account; PREF=demo"
        val headers = musicSessionHeaders(dummy, 123L)
        assertEquals(dummy, headers["Cookie"])
        assertEquals("https://music.youtube.com", headers["X-Origin"])
        assertTrue(headers.getValue("Authorization").matches(Regex("SAPISIDHASH 123_[a-f0-9]{40}")))
        assertNotEquals(headers["Authorization"], musicSessionHeaders(dummy, 124L)["Authorization"])
    }

    @Test fun verifiedPageAccountIndexIsPreserved() {
        val session = MusicPageSession.parse("""{"authUser":"2","visitorData":"visitor-test","dataSyncId":"sync-test"}""")!!
        assertEquals("2", session.authUser)
        assertEquals("visitor-test", session.visitorData)
        assertEquals("sync-test", session.dataSyncId)
        assertEquals("2", musicSessionHeaders("SAPISID=dummy", 123L, session.authUser)["X-Goog-AuthUser"])
        assertFalse(session.toString().contains("sync-test"))
    }

    @Test fun missingOrInvalidSessionIndexIsNotGuessed() {
        assertNull(MusicPageSession.parse("{}"))
        assertNull(MusicPageSession.parse("null"))
        assertNull(MusicPageSession.parse("""{"authUser":"invalid"}"""))
        assertTrue(musicSessionHeaders("SAPISID=dummy", 123L, "invalid").isEmpty())
    }

    @Test fun musicPageSessionRequiresExactSecureOrigin() {
        assertTrue(isMusicSessionPage("https://music.youtube.com/"))
        assertFalse(isMusicSessionPage("https://accounts.google.com/"))
        assertFalse(isMusicSessionPage("https://music.youtube.com.example.org/"))
        assertFalse(isMusicSessionPage("http://music.youtube.com/"))
    }

    @Test fun unsafeHeaderIsRejected() {
        assertTrue(musicSessionHeaders("SAPISID=dummy\r\nX-Injected: yes", 123L).isEmpty())
    }
}
