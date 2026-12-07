package `in`.nishantapps.vesper.data.artwork



import org.junit.Assert.*
import org.junit.Test

class ArtworkDiagnosticsTest {
    @Test fun logsPublicImagePathWithoutQueryOrFragment() {
        assertEquals("https://i.ytimg.com/vi/example/default.jpg?[redacted]",
            artworkDiagnosticUrl("https://i.ytimg.com/vi/example/default.jpg?token=private#fragment"))
        assertEquals("https://music.youtube.com/img/mix.png", artworkDiagnosticUrl("/img/mix.png"))
    }

    @Test fun hidesUserInfoUnknownPathsAndPrivateFiles() {
        val blocked = artworkDiagnosticUrl("https://user:password@untrusted.example/secret?key=hidden")
        assertEquals("https://untrusted.example/[path redacted]?[redacted]", blocked)
        assertEquals("content:[private path]", artworkDiagnosticUrl("content://local/private/file"))
        assertEquals("file:[private path]", artworkDiagnosticUrl("file:///private/file.jpg"))
        assertEquals("[invalid URL]", artworkDiagnosticUrl("https://invalid URL"))
    }
}
