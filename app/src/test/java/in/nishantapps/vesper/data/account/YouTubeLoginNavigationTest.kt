package `in`.nishantapps.vesper.data.account

import `in`.nishantapps.vesper.ui.account.*

import org.junit.Assert.*
import org.junit.Test

class YouTubeLoginNavigationTest {
    @Test fun allowsNormalGoogleAndYouTubeHandoff() {
        assertTrue(allowedLoginPage(MUSIC_LOGIN_URL))
        assertTrue(allowedLoginPage("https://www.youtube.com/signin?action_handle_signin=true"))
        assertTrue(allowedLoginPage("https://music.youtube.com/"))
        assertTrue(allowedLoginPage("https://www.google.com/"))
    }

    @Test fun rejectsLookalikeAndInsecureDestinations() {
        listOf("https://accounts.google.com.evil.example/",
            "https://accounts.google.com@evil.example/",
            "https://evil@accounts.google.com/",
            "http://accounts.google.com/",
            "https://accounts.google.com:444/",
            "intent://accounts.google.com/",
            "javascript:alert(1)",
            "file:///data/local/tmp").forEach { assertFalse(it, allowedLoginNavigation(it)) }
    }

    @Test fun allowsOnlyBlankInternalPage() {
        assertTrue(allowedLoginNavigation("about:blank"))
        assertFalse(allowedLoginPage("about:blank"))
        assertFalse(allowedLoginNavigation("data:text/html,hello"))
    }
}
