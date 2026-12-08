package `in`.nishantapps.vesper.playback.lyrics

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Download only the four verified INT8 files from the public upstream model.
 * Never send account information, lyrics or audio to the model host. */
internal object LyricModelPack {
    private const val BASE="https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17/resolve/main/"
    private data class Asset(val name:String,val remote:String,val size:Long,val sha256:String)
    private val assets=listOf(
        Asset("encoder.onnx","encoder-epoch-99-avg-1.int8.onnx",42845182L,"3810755ce7c3ab26b42a8bcf39d191308fa27fb0f53358823ba46141d03b7eb3"),
        Asset("decoder.onnx","decoder-epoch-99-avg-1.int8.onnx",539499L,"21e2a2acd961b3ac72f55be2f10f1a285e1b0b0ba010d7c0b6eab141411b163c"),
        Asset("joiner.onnx","joiner-epoch-99-avg-1.int8.onnx",259572L,"e085d73b593cf9b0707f370dbd656d58327d3fe36d80d849202ef81df02cb01e"),
        Asset("tokens.txt","tokens.txt",5048L,"49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"))
    val totalBytes=assets.sumOf{it.size}
    fun directory(context:Context)=File(context.noBackupFilesDir,"lyrics-en-20m-v1")
    fun installed(context:Context)=File(directory(context),"verified").isFile &&
        assets.all{File(directory(context),it.name).let{f->f.isFile && f.length()==it.size}}

    private fun connectionFor(start:URL):HttpURLConnection {
        var url=start
        repeat(6) {
            // The public model uses Hugging Face's HTTPS CDN redirects.
            check(url.protocol=="https" && url.userInfo==null &&
                (url.host=="huggingface.co" || url.host.endsWith(".huggingface.co") ||
                    url.host=="hf.co" || url.host.endsWith(".hf.co"))) { "Unexpected model host" }
            val conn=url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects=false
            conn.connectTimeout=15000
            conn.readTimeout=15000
            conn.setRequestProperty("Accept-Encoding","identity")
            conn.setRequestProperty("User-Agent","Vesper/0.1.0 (model download)")
            var handedOff=false
            try {
                val code=conn.responseCode
                if(code==HttpURLConnection.HTTP_OK) {
                    handedOff=true
                    return conn
                }
                if(code in setOf(301,302,303,307,308)) {
                    val location=conn.getHeaderField("Location") ?: error("Missing redirect")
                    url=URL(url,location)
                } else error("Model server returned HTTP $code")
            } finally {
                // A successful response is handed to the caller for streaming.
                if(!handedOff)conn.disconnect()
            }
        }
        error("Too many model redirects")
    }

    suspend fun download(context:Context,onProgress:(Long)->Unit)=withContext(Dispatchers.IO) {
        if(installed(context)) { onProgress(totalBytes);return@withContext }
        val dest=directory(context)
        val staging=File(context.noBackupFilesDir,"lyrics-en-download")
        check(staging.parentFile!!.usableSpace>=totalBytes+16L*1024*1024) { "Not enough storage" }
        staging.deleteRecursively()
        check(staging.mkdirs())
        try {
            var completed=0L
            onProgress(0L)
            for(asset in assets) {
                coroutineContext.ensureActive()
                val digest=MessageDigest.getInstance("SHA-256")
                val conn=connectionFor(URL(BASE+asset.remote))
                try {
                    val declared=conn.contentLengthLong
                    check(declared<0L || declared==asset.size) { "Unexpected model size" }
                    var written=0L
                    var reported=0L
                    conn.inputStream.use { input ->
                        File(staging,asset.name).outputStream().use { out ->
                            val buffer=ByteArray(32768)
                            while(true) {
                                coroutineContext.ensureActive()
                                val n=input.read(buffer)
                                if(n<0)break
                                written+=n
                                check(written<=asset.size) { "Model exceeds expected size" }
                                digest.update(buffer,0,n);out.write(buffer,0,n)
                                if(written-reported>=256*1024) {
                                    reported=written
                                    onProgress(completed+written)
                                }
                            }
                        }
                    }
                    check(written==asset.size && digest.digest().joinToString(""){"%02x".format(it)}==asset.sha256) {
                        "Model integrity verification failed"
                    }
                    completed+=written
                    onProgress(completed)
                } finally {conn.disconnect()}
            }
            coroutineContext.ensureActive()
            File(staging,"verified").writeText("en-20m-2023-02-17")
            if(!installed(context)) {
                dest.deleteRecursively()
                check(staging.renameTo(dest)) { "Could not install model" }
            }
        } finally {staging.deleteRecursively()}
    }
}

internal data class LyricModelDownloadState(
    val active:Boolean=false,
    val received:Long=0L,
    val message:String?=null
)
