package `in`.nishantapps.vesper.ui.account

import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.ui.components.*

import android.net.Uri
import android.graphics.Bitmap
import java.net.URI
import java.util.Locale
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip

private val loginHosts = setOf(
    "accounts.google.com", "music.youtube.com", "www.youtube.com",
    "youtube.com", "m.youtube.com", "accounts.youtube.com",
    "consent.google.com", "consent.youtube.com", "myaccount.google.com",
    "gds.google.com", "google.com", "www.google.com",
    "accounts.google.co.in", "google.co.in", "www.google.co.in",
    "support.google.com", "policies.google.com"
)

// Complete Google's normal YouTube sign-in handoff before entering Music.
internal const val MUSIC_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"

internal fun allowedLoginPage(address: String): Boolean {
    val uri = runCatching { URI(address) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.host?.lowercase(Locale.ROOT) in loginHosts &&
        uri.rawUserInfo == null && uri.port in listOf(-1, 443)
}

internal fun allowedLoginNavigation(address: String): Boolean =
    address == "about:blank" || allowedLoginPage(address)

internal fun isMusicSessionPage(address: String): Boolean =
    allowedLoginPage(address) && runCatching { URI(address).host.equals("music.youtube.com", true) }.getOrDefault(false)

private const val MUSIC_SESSION_CONFIG_JS = """
(() => {
    if (location.origin !== 'https://music.youtube.com') return null;
    const get = key => window.ytcfg?.get?.(key) ?? window.yt?.config_?.[key];
    const index = get('SESSION_INDEX');
    return {
        authUser: index == null ? '' : String(index),
        visitorData: String(get('VISITOR_DATA') ?? ''),
        dataSyncId: String(get('DATASYNC_ID') ?? '')
    };
})()
"""

private fun visibleBlockedDestination(uri: Uri): String {
    // Report only scheme and hostname, never parameters, paths or login secrets.
    val scheme = uri.scheme.orEmpty().take(24)
    val host = uri.host.orEmpty().take(100)
    return if (host.isNotBlank()) "$scheme://$host" else scheme.ifBlank { "unknown address" }
}

@Composable
internal fun YouTubeLoginScreen(model: RoomModel, backdropBlurred:Boolean,onBounds:(Rect)->Unit,onClose: () -> Unit) {
    var host by remember { mutableStateOf("accounts.google.com") }
    var onMusicPage by remember { mutableStateOf(false) }
    var navigationError by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var capturingSession by remember { mutableStateOf(false) }
    LaunchedEffect(model.youtubeAccountConnected) { if (model.youtubeAccountConnected) onClose() }

    GlassModalSurface("Connect YouTube Music",GlassPlacement.FULL,backdropBlurred,onBounds,
        {if(!model.youtubeAccountBusy)onClose()},dismissOutside=false) {
        Column(
            Modifier.fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Connect YouTube Music", color = Ink, fontSize = 20.sp)
                    Text("https://$host", color = Muted, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { webView?.loadUrl(MUSIC_ORIGIN) },
                    enabled = !model.youtubeAccountBusy && host in setOf("www.youtube.com", "youtube.com", "m.youtube.com")) {
                    Text("Music")
                }
                if (onMusicPage) TextButton(onClick = { webView?.reload() },
                    enabled = !model.youtubeAccountBusy && !capturingSession) { Text("Reload") }
                TextButton(onClick = onClose, enabled = !model.youtubeAccountBusy) { Text("Close") }
            }
            Text("Sign in on Google's own page. Vesper will use this device-only YouTube Music session for browsing and playback.",
                color = Muted, fontSize = 12.sp)
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                val allowed = allowedLoginNavigation(request.url.toString())
                                if (!allowed) {
                                    navigationError = "Blocked sign-in destination: " + visibleBlockedDestination(request.url)
                                }
                                return !allowed
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                onMusicPage = false
                                val address = url.orEmpty()
                                val uri = Uri.parse(address)
                                if (address == "about:blank") return
                                if (!allowedLoginPage(address)) {
                                    view.stopLoading()
                                    navigationError = "Blocked sign-in destination: " + visibleBlockedDestination(uri)
                                } else {
                                    host = uri.host.orEmpty()
                                    navigationError = null
                                }
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                                if (request.isForMainFrame) ErrorReporter.report("account", "login_page_error", code=error.errorCode)
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                                if (request.isForMainFrame) ErrorReporter.report("account", "login_http_error", code=response.statusCode)
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                val address = url.orEmpty()
                                val uri = Uri.parse(address)
                                if (allowedLoginPage(address)) {
                                    host = uri.host.orEmpty()
                                    onMusicPage = host == "music.youtube.com"
                                    if (onMusicPage) CookieManager.getInstance().flush()
                                } else {
                                    onMusicPage = false
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                val address = url.orEmpty()
                                if (allowedLoginPage(address)) {
                                    host = Uri.parse(address).host.orEmpty()
                                    onMusicPage = host == "music.youtube.com"
                                }
                            }
                        }
                        // Standard Android WebView user agent; no password interception,
                        // changed security checks or OAuth user-agent spoofing.
                        webView = this
                        loadUrl(MUSIC_LOGIN_URL)
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)),
                onReset = null,
                onRelease = { view -> webView = null; view.stopLoading(); view.destroy() }
            )
            (navigationError ?: model.youtubeAccountError)?.let {
                Text(it, color = Accent, fontSize = 13.sp)
            }
            Button(
                onClick = {
                    val view = webView
                    if (view != null && onMusicPage && isMusicSessionPage(view.url.orEmpty())) {
                        capturingSession = true
                        // Read only the provider's page configuration after the explicit confirmation.
                        // No JS bridge, credential capture, or modification of provider checks.
                        view.evaluateJavascript(MUSIC_SESSION_CONFIG_JS) { raw ->
                            capturingSession = false
                            val candidate = if (webView === view && isMusicSessionPage(view.url.orEmpty()))
                                MusicPageSession.parse(raw) else null
                            if (candidate == null) model.reportYoutubeSessionMissing()
                            else model.verifyYoutubeAccount(candidate)
                        }
                    } else model.reportYoutubeSessionMissing()
                },
                enabled = onMusicPage && !model.youtubeAccountBusy && !capturingSession,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(25.dp)
            ) {
                if (model.youtubeAccountBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text("Use this account")
            }
            Text(if (host in setOf("www.youtube.com", "youtube.com", "m.youtube.com"))
                "If sign-in leaves you on YouTube, tap Music above to finish the handoff."
                else "If Google rejects embedded sign-in, close this window. Vesper does not override Google's verification.",
                color = Muted, fontSize = 11.sp)
        }
    }
}
