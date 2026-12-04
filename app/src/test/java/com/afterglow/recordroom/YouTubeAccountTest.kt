package com.afterglow.recordroom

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

    @Test fun unsafeHeaderIsRejected() {
        assertTrue(musicSessionHeaders("SAPISID=dummy\r\nX-Injected: yes", 123L).isEmpty())
    }
}
