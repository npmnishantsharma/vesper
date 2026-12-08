package `in`.nishantapps.vesper.data.updates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

internal const val UPDATE_REPOSITORY="npmnishantsharma/vesper"
internal const val UPDATE_RELEASES="https://github.com/$UPDATE_REPOSITORY/releases"
private const val API="https://api.github.com/repos/$UPDATE_REPOSITORY/releases/latest"

internal data class AppVersion(val major:Int,val minor:Int,val patch:Int,val preview:String?):Comparable<AppVersion> {
    override fun compareTo(other:AppVersion):Int {
        compareValues(major,other.major).takeIf{it!=0}?.let{return it}
        compareValues(minor,other.minor).takeIf{it!=0}?.let{return it}
        compareValues(patch,other.patch).takeIf{it!=0}?.let{return it}
        if(preview==other.preview)return 0
        if(preview==null)return 1
        if(other.preview==null)return -1
        val a=preview.split('.');val b=other.preview.split('.')
        for(i in 0 until minOf(a.size,b.size)) {
            val x=a[i];val y=b[i]
            if(x==y)continue
            val xn=x.toLongOrNull();val yn=y.toLongOrNull()
            return when{
                xn!=null && yn!=null -> xn.compareTo(yn)
                xn!=null -> -1
                yn!=null -> 1
                else -> x.compareTo(y)
            }
        }
        return a.size.compareTo(b.size)
    }
    companion object {
        private val pattern=Regex("^v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*))?$")
        fun parse(raw:String):AppVersion? {
            val match=pattern.matchEntire(raw) ?: return null
            val (a,b,c,p)=match.destructured
            return AppVersion(a.toIntOrNull() ?: return null,b.toIntOrNull() ?: return null,
                c.toIntOrNull() ?: return null,p.ifBlank{null})
        }
    }
}

internal data class GitHubRelease(val tag:String,val version:AppVersion,val notes:String,
    val apkUrl:String?,val checksumUrl:String?,val releaseUrl:String)
internal sealed interface UpdateResult {
    data class Available(val release:GitHubRelease):UpdateResult
    data class Current(val release:GitHubRelease):UpdateResult
    data object NoRelease:UpdateResult
    data class Failed(val message:String):UpdateResult
}

/** Only accept exact paths in the configured repository, never links supplied in release prose. */
internal fun parseGitHubRelease(json:JSONObject):GitHubRelease? {
    if(json.optBoolean("draft") || json.optBoolean("prerelease"))return null
    val tag=json.optString("tag_name")
    val version=AppVersion.parse(tag)?.takeIf{it.preview==null} ?: return null
    val assetName="Vesper-v${tag.removePrefix("v")}.apk"
    fun asset(name:String):String? {
        val assets=json.optJSONArray("assets") ?: return null
        val expected="$UPDATE_RELEASES/download/$tag/$name"
        for(i in 0 until assets.length()) {
            val a=assets.optJSONObject(i) ?: continue
            if(a.optString("name")==name && a.optString("browser_download_url")==expected)return expected
        }
        return null
    }
    return GitHubRelease(tag,version,json.optString("body").take(16_000),
        asset(assetName),asset("$assetName.sha256"),"$UPDATE_RELEASES/tag/$tag")
}

internal fun compareRelease(installed:String,release:GitHubRelease):UpdateResult {
    val version=AppVersion.parse(installed) ?: return UpdateResult.Failed("Couldn't read the installed version.")
    return if(release.version>version)UpdateResult.Available(release) else UpdateResult.Current(release)
}

internal suspend fun checkGitHubUpdate(installed:String):UpdateResult=withContext(Dispatchers.IO) {
    try {
        val connection=URL(API).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.connectTimeout=8000
            connection.readTimeout=8000
            connection.setRequestProperty("User-Agent","Vesper-Android")
            connection.setRequestProperty("Accept","application/vnd.github+json")
            when(connection.responseCode) {
                404->UpdateResult.NoRelease
                403,429->UpdateResult.Failed("GitHub is limiting requests. Try again later.")
                200-> {
                    val bytes=ByteArrayOutputStream()
                    connection.inputStream.use { input ->
                        val buffer=ByteArray(8192)
                        while(true) {
                            val count=input.read(buffer)
                            if(count<0)break
                            if(bytes.size()+count>1024*1024)return@withContext UpdateResult.Failed("Release information is too large.")
                            bytes.write(buffer,0,count)
                        }
                    }
                    val release=parseGitHubRelease(JSONObject(bytes.toString("UTF-8")))
                        ?: return@withContext UpdateResult.Failed("GitHub returned an unsupported release.")
                    compareRelease(installed,release)
                }
                else->UpdateResult.Failed("Couldn't check GitHub releases. Try again later.")
            }
        } finally { connection.disconnect() }
    } catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
    catch(_:Exception){UpdateResult.Failed("Couldn't connect to GitHub. Check your connection and try again.")}
}
