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
    if (uri.scheme != "https") return context.contentResolver.openInputStream(uri)
    val host = uri.host.orEmpty().lowercase()
    if (!(host == "i.ytimg.com" || host == "yt3.ggpht.com" || host.endsWith(".googleusercontent.com") ||
        host.endsWith(".ggpht.com") || host.endsWith(".ytimg.com"))) return null
    val key = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
        .joinToString("") { "%02x".format(it) }
    val directory = File(context.cacheDir, "youtube_covers").apply { mkdirs() }
    val saved = File(directory, key)
    if (saved.isFile && saved.length() > 0) return saved.inputStream()
    val temp = File.createTempFile("cover-", ".tmp", directory)
    val conn = URL(uri.toString()).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 8000; conn.readTimeout = 10000
        conn.instanceFollowRedirects = false
        if (conn.responseCode != 200 || conn.contentType?.startsWith("image/") != true) return null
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
        if (files.size > 180) files.sortedBy { it.lastModified() }.take(files.size - 140)
            .filter { it != saved }.forEach { it.delete() }
        return saved.inputStream()
    } finally { conn.disconnect(); temp.delete() }
}
