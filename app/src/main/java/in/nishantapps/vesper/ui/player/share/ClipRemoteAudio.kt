package `in`.nishantapps.vesper.ui.player.share

import android.content.Context
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.AssetLoader
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.TransformerUtil
import `in`.nishantapps.vesper.data.catalog.InnerTubeClient
import `in`.nishantapps.vesper.playback.InnerTubeXAudioProvider
import `in`.nishantapps.vesper.playback.RemoteMediaSourceFactory

/**
 * Streaming audio for share clips of YouTube Music tracks that have not been
 * downloaded. Reuses the exact same provider and media-source factory as
 * [in.nishantapps.vesper.playback.PlaybackService], so preview playback and
 * Transformer export resolve a fresh signed stream for `vesper-yt://track/<id>`
 * instead of requiring a saved offline copy. Nothing is written to the
 * downloads library; the signed URL stays in memory only.
 */
@UnstableApi
internal class ClipRemoteAudio(context: Context) : AutoCloseable {
    private val catalog = InnerTubeClient(context)
    private val provider = InnerTubeXAudioProvider(catalog)
    private val http = DefaultHttpDataSource.Factory().setUserAgent(catalog.agent)
        .setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
    private val baseFactory = RemoteMediaSourceFactory(
        context, provider,
        DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)), http
    )

    // The custom remote source is not DefaultMediaSourceFactory: it does not
    // automatically apply MediaItem clipping. Apply it exactly once outside it.
    val mediaSourceFactory: MediaSource.Factory = object : MediaSource.Factory by baseFactory {
        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            if(mediaItem.localConfiguration?.uri?.scheme!="vesper-yt")
                return baseFactory.createMediaSource(mediaItem)
            val clip=mediaItem.clippingConfiguration
            val source=baseFactory.createMediaSource(mediaItem.buildUpon()
                .setClippingConfiguration(MediaItem.ClippingConfiguration.UNSET).build())
            return if(clip.startPositionMs==0L && clip.endPositionMs==C.TIME_END_OF_SOURCE)source
            else ClippingMediaSource(source,clip.startPositionMs*1000,
                if(clip.endPositionMs==C.TIME_END_OF_SOURCE)C.TIME_END_OF_SOURCE else clip.endPositionMs*1000)
        }
    }

    /**
     * Asset loader that routes `vesper-yt://` audio through [mediaSourceFactory]
     * while the seed image still uses the default image loader. Media3 1.5.1
     * exposes no public DefaultAssetLoaderFactory constructor that takes a
     * custom MediaSource.Factory without a BitmapLoader, so delegate by media
     * type: images to the default factory, everything else to the ExoPlayer
     * loader backed by our remote factory.
     */
    fun assetLoaderFactory(context: Context): AssetLoader.Factory {
        val decoderFactory = DefaultDecoderFactory.Builder(context).build()
        val images = DefaultAssetLoaderFactory(context, decoderFactory, Clock.DEFAULT)
        val exo = ExoPlayerAssetLoader.Factory(context, decoderFactory, Clock.DEFAULT, mediaSourceFactory)
        return object : AssetLoader.Factory {
            override fun createAssetLoader(
                editedMediaItem: EditedMediaItem,
                looper: Looper,
                listener: AssetLoader.Listener,
                compositionSettings: AssetLoader.CompositionSettings
            ): AssetLoader =
                if (TransformerUtil.isImage(context, editedMediaItem.mediaItem)) {
                    images.createAssetLoader(editedMediaItem, looper, listener, compositionSettings)
                } else {
                    exo.createAssetLoader(editedMediaItem, looper, listener, compositionSettings)
                }
        }
    }

    override fun close() {
        provider.close()
    }
}
