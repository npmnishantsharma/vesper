package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.*
import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.playback.history.*
import `in`.nishantapps.vesper.playback.audio.*
import `in`.nishantapps.vesper.playback.insights.PlaybackInsights
import `in`.nishantapps.vesper.playback.lyrics.LiveLyricsBridge
import `in`.nishantapps.vesper.playback.lyrics.LyricsAudioSink

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/** PCM observer: reads decoded playback only; no microphone or recording permission. */
object AudioPulse {
    @Volatile var energy: Float = 0f
    @Volatile var bass: Float = 0f
    @Volatile var beat: Float = 0f
    internal val tactileMailbox=TactileMailbox()
}

@UnstableApi
internal class PulseProcessor : BaseAudioProcessor() {
    private var low = 0f
    private var baseline = .02f
    private var envelope = 0f
    private var tactileAnalyzer:TactileAnalyzer?=null
    private var scratch: ByteBuffer = ByteBuffer.allocate(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat
        else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val byteCount = inputBuffer.remaining()
        if (byteCount == 0) return

        // Media3 may hand back the exact ByteBuffer instance returned by getOutput(). Because
        // replaceOutputBuffer() clears and reuses BaseAudioProcessor's internal buffer, writing
        // inputBuffer straight into it throws "The source buffer is this buffer" when both
        // references point to that same buffer. Stage through a private scratch buffer that is
        // never exposed via getOutput() so reading and forwarding are always alias-safe.
        if (scratch.capacity() < byteCount) {
            scratch = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        } else {
            scratch.clear()
        }
        scratch.put(inputBuffer).flip()

        val read = scratch.duplicate().order(ByteOrder.nativeOrder())
        var total = 0.0
        var bassTotal = 0.0
        var n = 0
        val tactile=if(AudioPulse.tactileMailbox.enabled) {
            tactileAnalyzer ?: TactileAnalyzer(inputAudioFormat.sampleRate,inputAudioFormat.channelCount) {
                AudioPulse.tactileMailbox.offer(it,android.os.SystemClock.elapsedRealtime())
            }.also { tactileAnalyzer=it }
        } else { tactileAnalyzer=null;null }
        while (read.remaining() >= 2) {
            val sample=read.short
            tactile?.sample(sample)
            val x = sample / 32768f
            low += .025f * (x - low)
            total += (x * x).toDouble()
            bassTotal += abs(low).toDouble()
            n++
        }
        if (n > 0) {
            val rms = sqrt(total / n).toFloat()
            val b = (bassTotal / n).toFloat()
            baseline = baseline * .96f + b * .04f
            val hit = ((b - baseline * 1.18f) * 30f).coerceIn(0f, 1f)
            envelope = maxOf(hit, envelope * .86f)
            AudioPulse.energy = (rms * 3.8f).coerceIn(0f, 1f)
            AudioPulse.bass = (b * 7f).coerceIn(0f, 1f)
            AudioPulse.beat = envelope
        }
        replaceOutputBuffer(byteCount).put(scratch).flip()
    }

    override fun onFlush() {
        low = 0f
        baseline = .02f
        envelope = 0f
        AudioPulse.energy = 0f
        AudioPulse.bass = 0f
        AudioPulse.beat = 0f
        AudioPulse.tactileMailbox.clear()
        tactileAnalyzer=null
    }

    override fun onReset() {
        onFlush()
        scratch = ByteBuffer.allocate(0)
    }
}

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var audioProvider: DirectAudioProvider? = null
    private var musicHaptics:MusicHapticsController?=null
    private var lyricsAi:LiveLyricsBridge.Controller?=null
    private lateinit var lastPlayback: LastPlaybackStore
    private lateinit var insights:PlaybackInsights
    private lateinit var audioPrefs:android.content.SharedPreferences
    private var audioListener:android.content.SharedPreferences.OnSharedPreferenceChangeListener?=null
    private val checkpointHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val checkpoint = object : Runnable {
        override fun run() {
            session?.player?.let { insights.sample(it);lastPlayback.save(it) }
            checkpointHandler.postDelayed(this, 5000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioPrefs=audioPreferences(applicationContext)
        val tone=ToneProcessor(AudioPreferences.read(audioPrefs))
        val factory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = LyricsAudioSink(DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(PulseProcessor(),tone))
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(false)
                .build())
        }
        val youtube = InnerTubeClient(applicationContext)
        val provider = InnerTubeXAudioProvider(youtube)
        audioProvider = provider
        val http = DefaultHttpDataSource.Factory().setUserAgent(youtube.agent)
            .setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
        val sources = RemoteMediaSourceFactory(
            applicationContext, provider, DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)), http
        )
        val player = ExoPlayer.Builder(this, factory)
            .setMediaSourceFactory(sources.setLoadErrorHandlingPolicy(
                object : DefaultLoadErrorHandlingPolicy() {
                    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                        val causes = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }.toList()
                        if (causes.any { it is RemoteAudioUnavailable }) return C.TIME_UNSET
                        val responseCode = causes.filterIsInstance<MediaHttpFailure>().firstOrNull()?.status
                            ?: causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                        // Rebuild the source rather than retry a stale HLS manifest or SABR store.
                        if (responseCode == 403 || responseCode == 401 ||
                            responseCode == 410 || causes.any { it is MediaTransientFailure }) {
                            return C.TIME_UNSET
                        }
                        return super.getRetryDelayMsFor(loadErrorInfo)
                    }
                }
            ))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        lyricsAi=LiveLyricsBridge.Controller(applicationContext,player)
        val haptics=MusicHapticsController(applicationContext,AudioPulse.tactileMailbox,{player.isPlaying})
        musicHaptics=haptics
        fun applyAudioPreferences() {
            val settings=AudioPreferences.read(audioPrefs)
            tone.preferences=settings
            player.skipSilenceEnabled=settings.skipSilence
            haptics.setEnabled(settings.musicHaptics)
        }
        applyAudioPreferences()
        audioListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_ ->
            checkpointHandler.post { if(session!=null)applyAudioPreferences() }
        }.also(audioPrefs::registerOnSharedPreferenceChangeListener)
        lastPlayback = LastPlaybackStore(applicationContext)
        insights=PlaybackInsights(applicationContext)
        // Restore the queue but do not prepare or autoplay on launch.
        lastPlayback.read()?.let { saved ->
            val items = saved.record.tracks.mapNotNull { playbackItem(applicationContext, saved.record, it) }
            if (items.size == saved.record.tracks.size && saved.index in items.indices) {
                player.setMediaItems(items, saved.index, saved.position)
                player.shuffleModeEnabled = saved.shuffled
                player.repeatMode = saved.repeatMode
            }
        }
        val history=ListeningHistory(applicationContext)
        player.addListener(object : androidx.media3.common.Player.Listener {
            private var recordedItem: androidx.media3.common.MediaItem? = null
            private var recordedIndex = -1
            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                lyricsAi?.refresh(events.contains(androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION))
                insights.sample(player,events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION))
                if(events.contains(androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION))haptics.reset()
                else haptics.refresh()
                if(player.currentMediaItem!=recordedItem || player.currentMediaItemIndex!=recordedIndex) {
                    recordedItem=null
                    recordedIndex=-1
                }
                if(player.isPlaying && player.currentMediaItem!=null && recordedItem==null) {
                    history.record(player)
                    recordedItem=player.currentMediaItem
                    recordedIndex=player.currentMediaItemIndex
                }
                if (events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(androidx.media3.common.Player.EVENT_PLAY_WHEN_READY_CHANGED) ||
                    events.contains(androidx.media3.common.Player.EVENT_TIMELINE_CHANGED) ||
                    events.contains(androidx.media3.common.Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) ||
                    events.contains(androidx.media3.common.Player.EVENT_REPEAT_MODE_CHANGED)) lastPlayback.save(player)
            }
            private var recoveredItem: androidx.media3.common.MediaItem? = null
            private var recoveredIndex = -1
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (mediaItem != recoveredItem || player.currentMediaItemIndex != recoveredIndex) {
                    recoveredItem = null
                    recoveredIndex = -1
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                debugPlayback("state_" + when (state) {
                    androidx.media3.common.Player.STATE_IDLE -> "idle"
                    androidx.media3.common.Player.STATE_BUFFERING -> "buffering"
                    androidx.media3.common.Player.STATE_READY -> "ready"
                    androidx.media3.common.Player.STATE_ENDED -> "ended"
                    else -> "unknown"
                })
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                debugPlayback("is_playing_" + isPlaying)
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                debugPlayback("player_error_" + error.errorCode)
                ErrorReporter.report("playback", "player_error", error, error.errorCode)
                val item = player.currentMediaItem ?: return
                if (item.localConfiguration?.uri?.scheme != "vesper-yt" ||
                    !canReprepareMedia(error)) return
                val index = player.currentMediaItemIndex
                if (recoveredItem == item && recoveredIndex == index) return
                recoveredItem = item
                recoveredIndex = index
                val revision = provider.sessionRevision
                val position = player.currentPosition
                val shouldPlay = player.playWhenReady
                android.os.Handler(player.applicationLooper).post {
                    if (player.currentMediaItem != item || player.currentMediaItemIndex != index ||
                        provider.sessionRevision != revision || player.playerError !== error) return@post
                    debugPlayback("transport_recovery_reprepare")
                    sources.invalidate()
                    player.stop()
                    player.seekTo(index, position)
                    player.prepare()
                    player.playWhenReady = shouldPlay
                }
            }
        })
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(activity).build()
        checkpointHandler.postDelayed(checkpoint, 5000L)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        checkpointHandler.removeCallbacks(checkpoint)
        audioListener?.let(audioPrefs::unregisterOnSharedPreferenceChangeListener)
        audioListener=null
        musicHaptics?.close();musicHaptics=null
        lyricsAi?.close();lyricsAi=null
        session?.let { insights.sample(it.player);lastPlayback.save(it.player); it.player.release(); it.release() }
        session = null
        audioProvider?.close()
        audioProvider = null
        super.onDestroy()
    }
}