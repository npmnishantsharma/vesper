package `in`.nishantapps.vesper.playback.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/** Public community lyrics, for personal/non-commercial or eligible open-source use.
 *  API docs: https://docs.betterlyrics.org/unison
 *  UI must credit the community and submitter. No account credentials are sent.
 */
internal class UnisonLyrics {
    private data class Cached(val etag:String?,val lyrics:RichLyrics?)
    private val cache=object:LinkedHashMap<String,Cached>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Cached>?)=size>12
    }

    suspend fun lookup(videoId:String?,title:String,artist:String,seconds:Int):RichLyrics? = withContext(Dispatchers.IO) {
        if(seconds !in 1..3600 || title.isBlank() || artist.isBlank())return@withContext null
        val video=videoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
        fun encode(text:String)=URLEncoder.encode(text.take(512),"UTF-8")
        val query=if(video!=null)"v=$video" else "song="+encode(title)+"&artist="+encode(artist)+"&duration=$seconds"
        val key="$query:$seconds"
        val saved=synchronized(cache){cache[key]}
        val connection=URL("https://unison.betterlyrics.org/lyrics?$query").openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.connectTimeout=5000
            connection.readTimeout=5000
            connection.setRequestProperty("User-Agent","Vesper/0.1.0 (Android music player)")
            connection.setRequestProperty("Accept","application/json")
            saved?.etag?.let { connection.setRequestProperty("If-None-Match",it) }
            when(connection.responseCode) {
                304 -> return@withContext saved?.lyrics
                404 -> return@withContext null
                200 -> Unit
                else -> return@withContext saved?.lyrics
            }
            val raw=connection.inputStream.bufferedReader().use { reader ->
                val out=StringBuilder()
                val buffer=CharArray(4096)
                while(true) {
                    val n=reader.read(buffer)
                    if(n<0)break
                    if(out.length+n>768*1024)return@withContext null
                    out.append(buffer,0,n)
                }
                out.toString()
            }
            val result=parseUnisonLyrics(JSONObject(raw),video,title,artist,seconds)
            synchronized(cache){cache[key]=Cached(connection.getHeaderField("ETag"),result)}
            result
        } finally { connection.disconnect() }
    }
}

internal fun parseUnisonLyrics(doc:JSONObject,video:String?,title:String,artist:String,seconds:Int):RichLyrics? {
    if(!doc.optBoolean("success"))return null
    val data=doc.optJSONObject("data") ?: return null
    val id=data.optString("videoId").takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return null
    if(video!=null && id!=video)return null
    if(video==null) {
        if(!data.optString("song").trim().equals(title.trim(),true))return null
        if(!data.optString("artist").split(',').any { it.trim().equals(artist.trim(),true) } &&
            !data.optString("artist").trim().equals(artist.trim(),true))return null
        val duration=data.optDouble("duration",Double.NaN)
        if(duration.isFinite() && abs(duration-seconds)>2.0)return null
    }
    val submitter=data.optJSONObject("submitter") ?: return null
    val name=submitter.optString("displayName").takeIf { it.isNotBlank() && it!="null" }?.take(160) ?: return null
    val curator=submitter.optString("keyId").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) } ?: return null
    val raw=data.optString("lyrics").takeIf { it.isNotBlank() && it!="null" && it.length<=512*1024 } ?: return null
    val lines=when(data.optString("format")) {
        "ttml" -> parseWordTtml(raw,seconds*1000L)
        "lrc" -> parseLrc(raw,seconds*1000L).map { WordLyricLine(it,emptyList()) }
        else -> emptyList()
    }
    if(lines.isEmpty())return null
    return RichLyrics(lines,id,name,curator)
}
