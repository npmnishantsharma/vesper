package `in`.nishantapps.vesper.data.downloads

import android.util.Log
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.playback.MediaHttpFailure

/** Structured diagnostics: only fixed event labels, numeric values, enums and task UUIDs.
 * Never pass a URL, header, validator, account scope, title or raw exception message. */
internal object DownloadLog {
    const val TAG="VesperDownload"
    fun task(id:String?)=id?.removePrefix("local-")?.takeIf{it.matches(Regex("[a-fA-F0-9-]{36}"))} ?: "unknown"
    fun info(event:String,fields:String="") { if(BuildConfig.DEBUG)Log.i(TAG,"$event $fields") }
    fun warn(event:String,fields:String="") { if(BuildConfig.DEBUG)Log.w(TAG,"$event $fields") }
    fun failure(event:String,error:Throwable,fields:String="") {
        if(BuildConfig.DEBUG)Log.e(TAG,"$event $fields "+safeDownloadFailure(error))
    }
}
/** Preserve exception classes, numeric HTTP statuses and code locations, not messages or URLs. */
internal fun safeDownloadFailure(error:Throwable):String=buildString {
    val seen=java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable,Boolean>())
    var next:Throwable?=error
    repeat(4) {
        val e=next ?: return@buildString
        if(!seen.add(e))return@buildString
        if(it>0)append(" caused_by=") else append("exception=")
        append(e.javaClass.name)
        val status=if(e is MediaHttpFailure)e.status else Regex("""(?i)\bHTTP\s+([1-5][0-9]{2})\b""")
            .find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        if(status!=null)append(" http=").append(status)
        e.stackTrace.take(8).forEach{frame->append("\n  at ").append(frame.className).append(".").append(frame.methodName).append(":").append(frame.lineNumber)}
        next=e.cause
    }
}
