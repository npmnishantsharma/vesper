package com.afterglow.recordroom

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.util.Locale
import java.security.MessageDigest

/** Shared catalog/disk/network policy for ordinary provider artwork only. */
internal fun normalizedArtworkUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 4096 } ?: return null
    val address = when {
        value.startsWith("//") -> "https:$value"
        value.startsWith("/img/") -> "https://music.youtube.com$value"
        else -> value
    }
    val uri = runCatching { URI(address).normalize() }.getOrNull() ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port !in listOf(-1,443) ||
        uri.rawFragment != null) return null
    val path = uri.path.orEmpty()
    val imageHost = host == "i.ytimg.com" || host == "yt3.ggpht.com" ||
        host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com") || host.endsWith(".ytimg.com")
    val staticPath = (host == "music.youtube.com" && path.startsWith("/img/")) ||
        (host == "www.gstatic.com" && path.startsWith("/youtube/media/ytm/"))
    return address.takeIf { imageHost || staticPath }
}

internal fun artworkRedirect(current: String, location: String?): String? {
    val next = location?.let { runCatching { URI(current).resolve(it).toString() }.getOrNull() }
    return normalizedArtworkUrl(next)
}

// Share a bounded thumbnail cache between the original cover, palette and album backdrop.
internal fun openCoverStream(context: Context, uri: Uri): InputStream? {
    return try {
        openCoverStreamInternal(context, uri).also {
            if (it == null) ErrorReporter.report("artwork", "open_cover_failed")
        }
    } catch (error: Exception) {
        ErrorReporter.report("artwork", "open_cover_failed", error)
        throw error
    }
}

private val artworkLocks = Array(32) { Any() }

private fun openCoverStreamInternal(context: Context, uri: Uri): InputStream? {
    if (uri.scheme != "https") return context.contentResolver.openInputStream(uri)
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
                    if (size > 8 * 1024 * 1024L) return null
                    output.write(buffer, 0, count)
                }
            }
        }
        if (temp.length() == 0L) return null
        if (!temp.renameTo(saved) && !saved.isFile) return null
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
                val next = artworkRedirect(address, conn.getHeaderField("Location"))
                if (next == null || hop == 3) {
                    ErrorReporter.report("artwork", "cover_redirect_rejected", code = status)
                    return null
                }
                address = next
            } else {
                if (status != 200 || conn.contentType?.startsWith("image/", ignoreCase = true) != true) {
                    ErrorReporter.report("artwork", "http_cover_failed", code = status)
                    return null
                }
                keep = true
                return conn
            }
        } finally { if (!keep) conn.disconnect() }
    }
    return null
}
