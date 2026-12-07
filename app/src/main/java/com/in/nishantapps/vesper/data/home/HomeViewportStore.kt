package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.playback.*

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

internal data class HomeAnchor(val index: Int = 0,val offset: Int = 0,val key: String = "") {
    fun encode() = JSONObject().put("index",index).put("offset",offset).put("key",key)
    companion object {
        fun decode(obj: JSONObject?) = HomeAnchor(
            (obj?.optInt("index") ?: 0).coerceIn(0,100_000),
            (obj?.optInt("offset") ?: 0).coerceIn(0,100_000),
            obj?.optString("key").orEmpty().take(1200))
    }
}

/** Scroll state is device-only and never restored to a different account. */
internal class HomeViewportStore(context: Context,private val scope: String) {
    private val app=context.applicationContext
    private val file=AtomicFile(File(app.noBackupFilesDir,"home_viewport_v1.json"))
    private val loaded=runCatching {
        if(file.baseFile.length() !in 1L..256_000L) null
        else JSONObject(file.readFully().toString(Charsets.UTF_8)).takeIf { it.optString("scope")==scope }
    }.getOrNull()
    var vertical=HomeAnchor.decode(loaded?.optJSONObject("vertical")); private set
    var headerCollapsed=loaded?.optBoolean("headerCollapsed") ?: false; private set
    private val rows=linkedMapOf<String,HomeAnchor>().apply {
        loaded?.optJSONObject("rows")?.let { doc ->
            doc.keys().asSequence().take(400).forEach { key -> put(key,HomeAnchor.decode(doc.optJSONObject(key))) }
        }
    }
    private var dirty=false
    fun setVertical(value: HomeAnchor) { if(vertical!=value) { vertical=value; dirty=true } }
    fun setHeaderCollapsed(value: Boolean) { if(headerCollapsed!=value) { headerCollapsed=value; dirty=true } }
    fun row(key: String): HomeAnchor=rows[key] ?: HomeAnchor()
    fun setRow(key: String,value: HomeAnchor) {
        if(rows[key]==value) return
        rows[key]=value
        while(rows.size>400) rows.remove(rows.keys.first())
        dirty=true
    }
    /** Called on main; small bounded writes only when the viewport changed. */
    fun flush() {
        if(!dirty || playbackScope(app)!=scope) return
        val obj=JSONObject().put("scope",scope).put("vertical",vertical.encode()).put("headerCollapsed",headerCollapsed)
            .put("rows",JSONObject().apply { rows.forEach { (k,v)->put(k,v.encode()) } })
        val bytes=obj.toString().toByteArray(Charsets.UTF_8)
        if(bytes.size>256_000) return
        runCatching {
            val out=file.startWrite()
            try { out.write(bytes); file.finishWrite(out); dirty=false }
            catch(e:Exception) { file.failWrite(out); throw e }
        }
    }
}
