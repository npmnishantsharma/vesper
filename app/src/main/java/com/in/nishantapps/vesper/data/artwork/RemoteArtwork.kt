package `in`.nishantapps.vesper.data.artwork

import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.core.diagnostics.*

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.util.Locale
import java.security.MessageDigest

/** Local debug log only. Omit URL credentials, query values, fragments and private file paths. */
internal fun artworkDiagnosticUrl(raw: String?): String {
    val value = raw?.trim().orEmpty()
    val address = when {
        value.startsWith("//") -> "https:$value"
        value.startsWith("/img/") || value.substringBefore('?') == "/image/mixart" -> "https://music.youtube.com$value"
        else -> value
    }
    val uri = runCatching { URI(address) }.getOrNull() ?: return "[invalid URL]"
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return "[relative URL]"
    if (scheme !in setOf("http","https")) return "$scheme:[private path]"
    val host = uri.host?.lowercase(Locale.ROOT) ?: return "$scheme://[invalid host]"
    val publicArtwork = host == "i.ytimg.com" || host == "yt3.ggpht.com" ||
        host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com") ||
        host.endsWith(".ytimg.com") || host == "music.youtube.com" || host == "www.gstatic.com"
    val path = if (publicArtwork && uri.userInfo == null) uri.rawPath.orEmpty().take(768)
        else "/[path redacted]"
    val port = if (uri.port != -1) ":${uri.port}" else ""
    return "$scheme://$host$port$path" + if (uri.rawQuery != null) "?[redacted]" else ""
}

internal fun logArtworkFailure(event: String, url: String?, code: Int? = null, error: Throwable? = null) {
    if (!BuildConfig.DEBUG) return
    // Unit tests use a stubbed Android Log; diagnostics must never affect image handling.
    runCatching {
        android.util.Log.w("VesperArtwork", "$event url=${artworkDiagnosticUrl(url)}" +
            (code?.let { " status=$it" } ?: "") +
            (error?.let { " error=${it.javaClass.simpleName}" } ?: ""))
    }
}

private val listeningReviewArtwork =
    Regex("""/music/listening_review/[A-Z][A-Z0-9_]*_[0-9]{4}_[0-9]{1,4}x[0-9]{1,4}\.png""")

/** Shared catalog/disk/network policy for ordinary provider artwork only. */
internal fun normalizedArtworkUrl(raw: String?): String? {
    fun blocked(reason: String): String? {
        if (!raw.isNullOrBlank()) logArtworkFailure("blocked_$reason", raw)
        return null
    }
    val value = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 4096 } ?: return blocked("invalid_url")
    val address = when {
        value.startsWith("//") -> "https:$value"
        value.startsWith("/img/") || value.substringBefore('?') == "/image/mixart" -> "https://music.youtube.com$value"
        else -> value
    }
    val uri = runCatching { URI(address).normalize() }.getOrNull() ?: return blocked("malformed_url")
    val host = uri.host?.lowercase(Locale.ROOT) ?: return blocked("missing_host")
    if (uri.scheme != "https" || uri.userInfo != null || uri.port !in listOf(-1,443) ||
        uri.rawFragment != null) return blocked("unsafe_url")
    val path = uri.path.orEmpty()
    val imageHost = host == "i.ytimg.com" || host == "yt3.ggpht.com" ||
        host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com") || host.endsWith(".ytimg.com")
    val staticPath = (host == "music.youtube.com" && path.startsWith("/img/")) ||
        (host == "www.gstatic.com" && path.startsWith("/youtube/media/ytm/"))
    // Permit these specific provider image routes, not arbitrary Music or gstatic URLs.
    val mixArtwork = host == "music.youtube.com" && uri.rawPath == "/image/mixart" &&
        URI(address).rawPath == "/image/mixart"
    val listeningReview = host == "www.gstatic.com" &&
        uri.rawPath == URI(address).rawPath &&
        listeningReviewArtwork.matches(uri.rawPath.orEmpty())
    return if (imageHost || staticPath || mixArtwork || listeningReview) address else blocked("unsupported_origin")
}

internal fun artworkRedirect(current: String, location: String?): String? {
    val next = location?.let { runCatching { URI(current).resolve(it).toString() }.getOrNull() }
    return normalizedArtworkUrl(next)
}

// Share a bounded thumbnail cache between the original cover, palette and album backdrop.
internal fun openCoverStream(context: Context, uri: Uri): InputStream? {
    return try {
        openCoverStreamInternal(context, uri).also {
            if (it == null) {
                logArtworkFailure("open_failed", uri.toString())
                ErrorReporter.report("artwork", "open_cover_failed")
            }
        }
    } catch (error: Exception) {
        logArtworkFailure("open_exception", uri.toString(), error = error)
        ErrorReporter.report("artwork", "open_cover_failed", error)
        throw error
    }
}

private val artworkLocks = Array(32) { Any() }

private fun openCoverStreamInternal(context: Context, uri: Uri): InputStream? {
    if (uri.scheme != "https") {
        if (uri.scheme == "http") {
            logArtworkFailure("blocked_insecure_http", uri.toString())
            return null
        }
        return context.contentResolver.openInputStream(uri)
    }
    val address = normalizedArtworkUrl(uri.toString()) ?: run {
        ErrorReporter.report("artwork", "unsupported_cover_origin")
        return null
    }
    val key = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
        .joinToString("") { "%02x".format(it) }
    val directory = File(context.cacheDir, "youtube_covers").apply { mkdirs() }
    return synchronized(artworkLocks[(key.hashCode() and Int.MAX_VALUE) % artworkLocks.size]) {
        cachedRemoteCover(address, directory, key)
    }
}

private fun cachedRemoteCover(address: String, directory: File, key: String): InputStream? {
    val saved = File(directory, key)
    if (saved.isFile && saved.length() > 0) { saved.setLastModified(System.currentTimeMillis()); return saved.inputStream() }
    val temp = File.createTempFile("cover-", ".tmp", directory)
    try {
        val conn = openArtworkConnection(address) ?: return null
        try {
        conn.inputStream.use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(16384); var size = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    if (size > 8 * 1024 * 1024L) {
                        logArtworkFailure("image_too_large", address)
                        return null
                    }
                    output.write(buffer, 0, count)
                }
            }
        }
        if (temp.length() == 0L) {
            logArtworkFailure("empty_image", address)
            return null
        }
        if (!temp.renameTo(saved) && !saved.isFile) {
            logArtworkFailure("cache_write_failed", address)
            return null
        }
        val files = directory.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()
        // Cap both item count and disk usage, not just the number of thumbnails.
        var bytes = files.sumOf { it.length() }
        var count = files.size
        for (file in files.filter { it != saved }.sortedBy { it.lastModified() }) {
            if (count <= 180 && bytes <= 96L * 1024 * 1024) break
            val length = file.length()
            if (file.delete()) { bytes -= length; count-- }
        }
        return saved.inputStream()
        } finally { conn.disconnect() }
    } finally { temp.delete() }
}

/** Allow at most three validated HTTPS image redirects; never attach account credentials. */
private fun openArtworkConnection(initial: String): HttpURLConnection? {
    var address = initial
    repeat(4) { hop ->
        val conn = URL(address).openConnection() as HttpURLConnection
        var keep = false
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "image/*")
            val status = conn.responseCode
            if (status in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                val next = artworkRedirect(address, location)
                if (next == null || hop == 3) {
                    logArtworkFailure(if (hop == 3) "redirect_limit" else "redirect_blocked", address, status)
                    logArtworkFailure("redirect_target_rejected",
                        location?.let { runCatching { URI(address).resolve(it).toString() }.getOrNull() }, status)
                    ErrorReporter.report("artwork", "cover_redirect_rejected", code = status)
                    return null
                }
                address = next
            } else {
                if (status != 200 || conn.contentType?.startsWith("image/", ignoreCase = true) != true) {
                    logArtworkFailure(if (status != 200) "http_failed" else "not_image_content", address, status)
                    ErrorReporter.report("artwork", "http_cover_failed", code = status)
                    return null
                }
                keep = true
                return conn
            }
        } catch (error: Exception) {
            logArtworkFailure("network_exception", address, error = error)
            throw error
        } finally { if (!keep) conn.disconnect() }
    }
    return null
}
