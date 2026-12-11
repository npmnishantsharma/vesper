package `in`.nishantapps.vesper.data.updates

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

internal const val MAX_UPDATE_BYTES=200L*1024*1024
private val assetHosts=setOf("release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com")

internal fun allowedUpdateRedirect(raw:String):Boolean {
    val uri=runCatching{URI(raw)}.getOrNull() ?: return false
    return uri.scheme=="https" && uri.rawUserInfo==null && uri.port in listOf(-1,443) &&
        (uri.host in assetHosts || (uri.host=="github.com" &&
            uri.path.startsWith("/$UPDATE_REPOSITORY/releases/download/")))
}

internal fun parseUpdateChecksum(body:String,name:String):String? {
    val pattern=Regex("^([a-fA-F0-9]{64})[ \\t]+\\*?"+Regex.escape(name)+"$")
    return body.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
        .singleOrNull()?.let{pattern.matchEntire(it)?.groupValues?.get(1)?.lowercase()}
}

internal fun updateFileName(tag:String):String? =
    AppVersion.parse(tag)?.takeIf{it.preview==null}?.let{"Vesper-v"+tag.removePrefix("v")+".apk"}

internal class UpdateException(message:String):IOException(message)

private fun openAsset(url:String):HttpURLConnection {
    var address=url
    repeat(6) {
        if(!allowedUpdateRedirect(address))throw UpdateException("The release download link is not trusted.")
        val connection=URL(address).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects=false
        connection.connectTimeout=10000
        connection.readTimeout=20000
        connection.setRequestProperty("User-Agent","Vesper-Android")
        connection.setRequestProperty("Accept-Encoding","identity")
        try {
            when(connection.responseCode) {
                200 -> return connection
                301,302,303,307,308 -> {
                    val target=connection.getHeaderField("Location")
                        ?: throw UpdateException("The release download link is incomplete.")
                    address=URI(address).resolve(target).toString()
                }
                else -> throw UpdateException("GitHub couldn't provide the update file.")
            }
        } catch(e:Exception) {
            connection.disconnect()
            throw e
        }
        connection.disconnect()
    }
    throw UpdateException("Too many release download redirects.")
}

private fun digestHex(digest:ByteArray)=digest.joinToString(""){"%02x".format(it)}

private suspend fun sha256(file:File):String {
    val digest=MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer=ByteArray(64*1024)
        while(true) {
            coroutineContext.ensureActive()
            val count=input.read(buffer)
            if(count<0)break
            digest.update(buffer,0,count)
        }
    }
    return digestHex(digest.digest())
}

@Suppress("DEPRECATION")
private fun verifyArchive(context:Context,file:File,release:GitHubRelease) {
    val pm=context.packageManager
    val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val installed=pm.getPackageInfo(context.packageName,flags)
    val archive=pm.getPackageArchiveInfo(file.absolutePath,flags)
        ?: throw UpdateException("The downloaded file is not a valid APK.")
    if(archive.packageName!=context.packageName ||
        AppVersion.parse(archive.versionName.orEmpty())!=release.version)
        throw UpdateException("The APK does not match the advertised Vesper release.")
    val newCode=if(Build.VERSION.SDK_INT>=28)archive.longVersionCode else archive.versionCode.toLong()
    val oldCode=if(Build.VERSION.SDK_INT>=28)installed.longVersionCode else installed.versionCode.toLong()
    if(newCode<=oldCode)throw UpdateException("The APK is not newer than the installed version.")
    fun signatures(info:android.content.pm.PackageInfo):Set<String> {
        val values=if(Build.VERSION.SDK_INT>=28)info.signingInfo?.apkContentsSigners else info.signatures
        return values.orEmpty().map { digestHex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()
    }
    val current=signatures(installed)
    if(current.isEmpty() || current!=signatures(archive))
        throw UpdateException("This APK uses a different signing key. It cannot update the installed build.")
}

internal data class VerifiedUpdate(val release:GitHubRelease,val file:File,val checksum:String)

internal suspend fun cleanOldUpdates(context:Context)=withContext(Dispatchers.IO) {
    val directory=File(context.filesDir,"updates")
    directory.listFiles()?.forEach { file ->
        val version=AppVersion.parse(file.name.removePrefix("Vesper-").removeSuffix(".apk"))
        val current=AppVersion.parse(`in`.nishantapps.vesper.BuildConfig.VERSION_NAME)
        if(file.name.endsWith(".part") || (version!=null && current!=null && version<=current))file.delete()
    }
}

internal suspend fun downloadUpdate(context:Context,release:GitHubRelease,onProgress:(Long,Long)->Unit):VerifiedUpdate =
    withContext(Dispatchers.IO) {
        val name=updateFileName(release.tag) ?: throw UpdateException("Invalid release version.")
        val apk=release.apkUrl?.takeIf{it=="$UPDATE_RELEASES/download/${release.tag}/$name"}
            ?: throw UpdateException("The release APK is not available.")
        val checksumUrl=release.checksumUrl?.takeIf{it=="$UPDATE_RELEASES/download/${release.tag}/$name.sha256"}
            ?: throw UpdateException("The release has no verification checksum.")
        val checksumConnection=openAsset(checksumUrl)
        val checksum=try {
            val bytes=checksumConnection.inputStream.use { input ->
                val output=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(1024)
                while(true) {
                    val n=input.read(buffer)
                    if(n<0)break
                    if(output.size()+n>4096)throw UpdateException("The release checksum is invalid.")
                    output.write(buffer,0,n)
                }
                output.toByteArray()
            }
            if(bytes.size>4096)throw UpdateException("The release checksum is invalid.")
            parseUpdateChecksum(bytes.toString(Charsets.UTF_8),name)
                ?: throw UpdateException("The release checksum is invalid.")
        } finally {checksumConnection.disconnect()}
        val dir=File(context.filesDir,"updates")
        if(!dir.isDirectory && !dir.mkdirs())throw UpdateException("Couldn't create update storage.")
        val final=File(dir,name)
        val partial=File(dir,"$name.part")
        if(final.isFile) {
            if(final.length() in 1..MAX_UPDATE_BYTES && sha256(final)==checksum) {
                try {verifyArchive(context,final,release)}
                catch(e:Exception){final.delete();throw e}
                return@withContext VerifiedUpdate(release,final,checksum)
            }
            final.delete()
        }
        try {
            val connection=openAsset(apk)
            try {
                val total=connection.contentLengthLong
                if(total>MAX_UPDATE_BYTES || total==0L)throw UpdateException("The release APK size is invalid.")
                if(total>0 && dir.usableSpace<total+8*1024*1024)throw UpdateException("Not enough space for the update.")
                val digest=MessageDigest.getInstance("SHA-256")
                var downloaded=0L
                var lastReport=0L
                onProgress(0,total)
                connection.inputStream.buffered().use { input ->
                    partial.outputStream().buffered().use { output ->
                        val buffer=ByteArray(64*1024)
                        while(true) {
                            coroutineContext.ensureActive()
                            val count=input.read(buffer)
                            if(count<0)break
                            downloaded+=count
                            if(downloaded>MAX_UPDATE_BYTES)throw UpdateException("The release APK is too large.")
                            output.write(buffer,0,count)
                            digest.update(buffer,0,count)
                            val now=android.os.SystemClock.elapsedRealtime()
                            if(now-lastReport>=250){onProgress(downloaded,total);lastReport=now}
                        }
                    }
                }
                if(downloaded==0L || (total>0 && downloaded!=total) || digestHex(digest.digest())!=checksum)
                    throw UpdateException("The download failed its integrity check. Please retry.")
                onProgress(downloaded,total)
                // PackageManager expects an APK path. Only expose the final name
                // after checksum verification, and delete it if package validation fails.
                if(!partial.renameTo(final))throw UpdateException("Couldn't save the update.")
                try {verifyArchive(context,final,release)}
                catch(e:Exception){final.delete();throw e}
                dir.listFiles()?.filter { it!=final && it.name.endsWith(".apk") }?.forEach { it.delete() }
                VerifiedUpdate(release,final,checksum)
            } finally {connection.disconnect()}
        } finally {partial.delete()}
    }

internal suspend fun reverifyUpdate(context:Context,update:VerifiedUpdate)=withContext(Dispatchers.IO) {
    if(!update.file.isFile || update.file.length() !in 1..MAX_UPDATE_BYTES || sha256(update.file)!=update.checksum)
        throw UpdateException("The saved update is no longer valid. Download it again.")
    verifyArchive(context,update.file,update.release)
}
