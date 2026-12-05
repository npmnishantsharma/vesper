package com.afterglow.recordroom

import android.net.Uri
import android.graphics.Bitmap
import java.net.URI
import java.util.Locale
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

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

private fun visibleBlockedDestination(uri: Uri): String {
    // Report only scheme and hostname, never parameters, paths or login secrets.
    val scheme = uri.scheme.orEmpty().take(24)
    val host = uri.host.orEmpty().take(100)
    return if (host.isNotBlank()) "$scheme://$host" else scheme.ifBlank { "unknown address" }
}

@Composable
internal fun YouTubeLoginScreen(model: RoomModel, onClose: () -> Unit) {
    var host by remember { mutableStateOf("accounts.google.com") }
    var onMusicPage by remember { mutableStateOf(false) }
    var navigationError by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(model.youtubeAccountConnected) { if (model.youtubeAccountConnected) onClose() }

    Dialog(onDismissRequest = { if (!model.youtubeAccountBusy) onClose() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = false
    )) {
        Column(
            Modifier.fillMaxSize().background(Night).windowInsetsPadding(WindowInsets.safeDrawing)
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
                TextButton(onClick = onClose, enabled = !model.youtubeAccountBusy) { Text("Close") }
            }
            Text("Sign in on Google's own page. Afterglow will use this device-only YouTube Music session for browsing and playback.",
                color = Muted, fontSize = 12.sp)
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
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
                        // Standard Android WebView user agent; no intercepted passwords,
                        // injected JavaScript, changed security checks or OAuth user-agent spoofing.
                        webView = this
                        loadUrl(MUSIC_LOGIN_URL)
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
                onReset = null,
                onRelease = { view -> webView = null; view.stopLoading(); view.destroy() }
            )
            (navigationError ?: model.youtubeAccountError)?.let {
                Text(it, color = Accent, fontSize = 13.sp)
            }
            Button(
                onClick = model::verifyYoutubeAccount,
                enabled = onMusicPage && !model.youtubeAccountBusy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(25.dp)
            ) {
                if (model.youtubeAccountBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text("Use this account")
            }
            Text(if (host in setOf("www.youtube.com", "youtube.com", "m.youtube.com"))
                "If sign-in leaves you on YouTube, tap Music above to finish the handoff."
                else "If Google rejects embedded sign-in, close this window. Afterglow does not override Google's verification.",
                color = Muted, fontSize = 11.sp)
        }
    }
}
