package `in`.nishantapps.vesper.ui.player.share

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Prepare only the selected, authorized clip, in private cache.
 * Using the existing asset loader preserves account and transport validation. */
@UnstableApi
internal suspend fun prepareClipAudio(context:Context,item:MediaItem,remote:ClipRemoteAudio?,
                                     output:File):ExportResult =
    suspendCancellableCoroutine { continuation ->
        val builder=Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
        if(remote!=null)builder.setAssetLoaderFactory(remote.assetLoaderFactory(context))
        val transformer=builder.addListener(object:Transformer.Listener {
            override fun onCompleted(composition:Composition,exportResult:ExportResult) {
                if(continuation.isActive)continuation.resume(exportResult)
            }
            override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException) {
                if(continuation.isActive)continuation.resumeWithException(exportException)
            }
        }).build()
        // Called from the main looper; cancellation may arrive from another thread.
        continuation.invokeOnCancellation {
            if(android.os.Looper.myLooper()==transformer.applicationLooper) transformer.cancel()
            else android.os.Handler(transformer.applicationLooper).post { transformer.cancel() }
        }
        try {
            if(continuation.isActive)
                transformer.start(EditedMediaItem.Builder(item).setRemoveVideo(true).build(),output.absolutePath)
        } catch(e:Exception) {
            runCatching { transformer.cancel() }
            if(continuation.isActive)continuation.resumeWithException(e)
        }
    }


internal fun isExpectedClipDuration(requestedMs:Long,actualMs:Long):Boolean =
    requestedMs in 1L..30_000L && actualMs>0 && kotlin.math.abs(actualMs-requestedMs)<=350L
