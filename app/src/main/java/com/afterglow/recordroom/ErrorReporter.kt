package com.afterglow.recordroom

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

class AfterglowApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ErrorReporter.install(this)
    }
}

/** Development-only diagnostics. Never serialize messages, URLs, IDs, cookies or request data. */
internal object ErrorReporter {
    private const val endpoint = "https://reimagined-broccoli-5vrr7rp5q7wp24xgx-8765.app.github.dev/v1/errors"
    private val safeToken = Regex("[A-Za-z0-9_.$<>-]{1,120}")
    private val safeFrame = Regex("com\\.afterglow\\.recordroom\\.[A-Za-z0-9_.$<>-]{1,180}:\\d{1,6}")
    private val executor by lazy { ScheduledThreadPoolExecutor(1) }
    private val slots = Semaphore(32)
    private val recent = LinkedHashMap<String,Long>()
    @Volatile private var directory: File? = null
    private var nextAttempt = 0L

    @Synchronized
    fun install(context: Context) {
        if (!BuildConfig.DEBUG || directory != null) return
        directory = File(context.noBackupFilesDir, "diagnostics").apply { mkdirs() }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { event("app", "uncaught_exception", error, null)?.let(::persist) }
            catch (_: Throwable) { /* Don't replace the original crash. */ }
            finally {
                if (previous != null) previous.uncaughtException(thread,error)
                else android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
        executor.scheduleWithFixedDelay({ runCatching { flush() } }, 0, 10, TimeUnit.SECONDS)
    }

    private fun event(component:String, operation:String, error:Throwable?, code:Int?): JSONObject? {
        if (directory == null || !safeToken.matches(operation)) return null
        if (component !in setOf("playback","artwork","catalog","account","library","app")) return null
        val causes = generateSequence(error) { it.cause }.take(5).toList()
        val type = (causes.lastOrNull()?.javaClass?.simpleName ?: "ReportedFailure").takeIf(safeToken::matches) ?: "UnknownError"
        val frames = causes.flatMap { cause ->
            cause.stackTrace.map { "${it.className}.${it.methodName}:${it.lineNumber}" }.filter(safeFrame::matches)
        }.distinct().take(8)
        return JSONObject().put("id",UUID.randomUUID().toString()).put("component",component)
            .put("operation",operation).put("error_type",type).put("frames",JSONArray(frames))
            .put("android_sdk",Build.VERSION.SDK_INT).put("app_version",BuildConfig.VERSION_NAME)
            .apply { code?.takeIf { it in -100000..100000 }?.let { put("code",it) } }
    }

    fun report(component:String, operation:String, error:Throwable?=null, code:Int?=null) {
        if (directory == null || error is java.util.concurrent.CancellationException) return
        runCatching {
            val data = event(component,operation,error,code) ?: return
            val key = "$component/$operation/${data.optString("error_type")}/$code"
            val now = SystemClock.elapsedRealtime()
            synchronized(recent) {
                if (recent[key]?.let { now-it < 60_000 } == true) return
                recent[key] = now
                while (recent.size > 256) recent.remove(recent.keys.first())
            }
            if (!slots.tryAcquire()) return
            try {
                executor.execute {
                    try { persist(data); flush() } catch (_: Exception) { }
                    finally { slots.release() }
                }
            } catch (_: Exception) { slots.release() }
        }
    }

    @Synchronized
    private fun persist(data:JSONObject) {
        val dir = directory ?: return
        val files = dir.listFiles()?.filter { it.extension=="json" }?.sortedBy { it.lastModified() }.orEmpty()
        files.take((files.size-63).coerceAtLeast(0)).forEach { it.delete() }
        val target = File(dir, data.getString("id")+".json")
        val temp = File(dir, target.name+".tmp")
        try { temp.writeText(data.toString()); temp.renameTo(target) }
        finally { temp.delete() }
    }

    private fun flush() {
        if (SystemClock.elapsedRealtime() < nextAttempt) return
        val files = directory?.listFiles()?.filter { it.extension=="json" }?.sortedBy { it.lastModified() }.orEmpty()
        for (file in files.take(12)) {
            val status = try {
                val bytes=file.readBytes()
                if(bytes.size>8192) { file.delete(); continue }
                val conn=URL(endpoint).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
                try {
                    conn.connectTimeout=2500
                    conn.readTimeout=2500
                    conn.instanceFollowRedirects=false
                    conn.requestMethod="POST"
                    conn.doOutput=true
                    conn.setRequestProperty("Content-Type","application/json")
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                    conn.responseCode
                } finally { conn.disconnect() }
            } catch (_: Exception) { -1 }
            if (status in 200..299 || status in listOf(400,413,415)) file.delete()
            else { nextAttempt=SystemClock.elapsedRealtime()+30_000; return }
        }
    }
}
