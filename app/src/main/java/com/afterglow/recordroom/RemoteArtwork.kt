package com.afterglow.recordroom

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
    val host = uri.host.orEmpty().lowercase()
    if (!(host == "i.ytimg.com" || host == "yt3.ggpht.com" || host.endsWith(".googleusercontent.com") ||
        host.endsWith(".ggpht.com") || host.endsWith(".ytimg.com"))) return null
    val key = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
        .joinToString("") { "%02x".format(it) }
    val directory = File(context.cacheDir, "youtube_covers").apply { mkdirs() }
    return synchronized(artworkLocks[(key.hashCode() and Int.MAX_VALUE) % artworkLocks.size]) {
        cachedRemoteCover(uri, directory, key)
    }
}

private fun cachedRemoteCover(uri: Uri, directory: File, key: String): InputStream? {
    val saved = File(directory, key)
    if (saved.isFile && saved.length() > 0) { saved.setLastModified(System.currentTimeMillis()); return saved.inputStream() }
    val temp = File.createTempFile("cover-", ".tmp", directory)
    val conn = URL(uri.toString()).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 8000; conn.readTimeout = 10000
        conn.instanceFollowRedirects = false
        val status = conn.responseCode
        if (status != 200 || conn.contentType?.startsWith("image/") != true) {
            ErrorReporter.report("artwork", "http_cover_failed", code=status)
            return null
        }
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
    } finally { conn.disconnect(); temp.delete() }
}
