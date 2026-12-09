package `in`.nishantapps.vesper.playback.audio

import `in`.nishantapps.vesper.playback.debugPlayback

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Mixing gains for the overlap. Different songs crossfade with equal power; identical content hands off linearly. */
internal object FadeMath {
    fun fadeOut(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
    fun fadeIn(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
    /** Both decks play the same content during the handoff, so gains must sum to one. */
    fun handoff(progress: Float): Float = progress.coerceIn(0f, 1f)
}

internal enum class DeckPhase { IDLE, ARMING, READY, PLAYING, HANDOFF }
internal enum class FadeAction { NONE, ARM, START_FADE }

/** Pure scheduling decisions for the crossfade deck; the engine supplies the player side effects. */
internal object CrossfadePlanner {
    /** Next-track loading starts this long before the boundary so remote URL resolution can finish. */
    const val PREPARE_AHEAD_MS = 12_000L

    fun fadeProgress(remainingMs: Long, crossfadeMs: Long): Float =
        if (crossfadeMs <= 0L) 0f else (1f - remainingMs.toFloat() / crossfadeMs).coerceIn(0f, 1f)

    fun crossfading(crossfadeMs: Long, durationMs: Long, hasNext: Boolean, repeatOne: Boolean, live: Boolean): Boolean =
        crossfadeMs > 0L && durationMs > 0L && hasNext && !repeatOne && !live

    fun tick(phase: DeckPhase, remainingMs: Long, crossfadeMs: Long, deckReady: Boolean): FadeAction {
        if (crossfadeMs <= 0L) return FadeAction.NONE
        return when {
            phase == DeckPhase.IDLE && remainingMs <= maxOf(crossfadeMs, PREPARE_AHEAD_MS) -> FadeAction.ARM
            phase == DeckPhase.READY && deckReady && remainingMs <= crossfadeMs -> FadeAction.START_FADE
            else -> FadeAction.NONE
        }
    }
}

/**
 * True crossfade and gapless transitions on top of a normal Media3 playlist.
 *
 * The primary [ExoPlayer] keeps its queue, shuffle order, auto-advance and the MediaSession,
 * so with crossfade off nothing changes: transitions stay native and fully gapless. With
 * crossfade on, a second "deck" player loads the upcoming item early, fades in over the tail
 * of the current one, and at the boundary the primary player continues the deck's audio from
 * the exact deck position with a short identical-content handoff — one seamless stream.
 *
 * Everything degrades to a native transition if the deck is not ready in time (for example a
 * remote stream that is still resolving), so playback never stalls on the crossfade machinery.
 */
@UnstableApi
internal class CrossfadeEngine(
    private val deckFactory: () -> ExoPlayer,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private var primary: ExoPlayer? = null
    private var deck: ExoPlayer? = null
    private var crossfadeMs = 0L
    private var phase = DeckPhase.IDLE
    private var handoffDeadline = 0L
    private var internalSeek = false
    private var released = false
    private val handler = Handler(Looper.getMainLooper())

    fun attach(player: ExoPlayer) {
        primary = player
        player.addListener(listener)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    /** Seconds of overlap; zero restores pure gapless playlist transitions. */
    fun updateCrossfade(seconds: Int) {
        val next = seconds.coerceIn(0, MAX_CROSSFADE_SECONDS) * 1000L
        if (next == crossfadeMs) return
        crossfadeMs = next
        if (crossfadeMs <= 0L && phase != DeckPhase.IDLE) cancelFade("disabled")
    }

    fun release() {
        released = true
        handler.removeCallbacks(tick)
        primary?.let { it.removeListener(listener); it.volume = 1f }
        primary = null
        deck?.let { it.pause(); it.stop(); it.clearMediaItems(); it.release() }
        deck = null
    }

    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            runCatching { step() }
            handler.postDelayed(this, if (phase == DeckPhase.PLAYING || phase == DeckPhase.HANDOFF) TICK_FAST_MS else TICK_MS)
        }
    }

    private fun step() {
        val player = primary ?: return
        if (crossfadeMs <= 0L) {
            if (phase != DeckPhase.IDLE) cancelFade("disabled")
            return
        }
        if (phase != DeckPhase.IDLE && deck?.playerError != null) {
            cancelFade("deck_error")
            return
        }
        // The handoff always completes; eligibility is only re-checked before an overlap starts.
        if (phase != DeckPhase.IDLE && phase != DeckPhase.HANDOFF && !CrossfadePlanner.crossfading(
                crossfadeMs, player.duration, player.hasNextMediaItem(),
                player.repeatMode == Player.REPEAT_MODE_ONE, player.isCurrentMediaItemLive
            )
        ) {
            cancelFade("not_eligible")
            return
        }
        if (phase == DeckPhase.ARMING && deck?.playbackState == Player.STATE_READY) {
            phase = DeckPhase.READY
            debugPlayback("crossfade_deck_ready")
        }
        val remaining = player.duration - player.currentPosition
        when (CrossfadePlanner.tick(phase, remaining, crossfadeMs, deck?.playbackState == Player.STATE_READY)) {
            FadeAction.ARM -> arm(player)
            FadeAction.START_FADE -> startFade(player)
            FadeAction.NONE -> Unit
        }
        if (phase == DeckPhase.PLAYING) {
            if (!player.isPlaying) return
            val progress = CrossfadePlanner.fadeProgress(remaining, crossfadeMs)
            player.volume = FadeMath.fadeOut(progress)
            deck?.volume = FadeMath.fadeIn(progress)
        } else if (phase == DeckPhase.HANDOFF) {
            val current = deck ?: return cancelFade("no_deck")
            val left = handoffDeadline - clock()
            val progress = 1f - (left.toFloat() / HANDOFF_MS).coerceIn(0f, 1f)
            player.volume = FadeMath.handoff(progress)
            current.volume = FadeMath.handoff(1f - progress)
            if (left <= 0L) finishHandoff()
        }
    }

    private fun arm(player: ExoPlayer) {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until player.mediaItemCount) return
        val item: MediaItem = player.getMediaItemAt(nextIndex)
        val current = deck ?: deckFactory().also { created ->
            deck = created
            created.addListener(deckListener)
        }
        current.playWhenReady = false
        current.volume = 0f
        current.playbackParameters = player.playbackParameters
        current.skipSilenceEnabled = player.skipSilenceEnabled
        current.setMediaItems(listOf(item))
        current.prepare()
        phase = DeckPhase.ARMING
        debugPlayback("crossfade_deck_armed")
    }

    private fun startFade(player: Player) {
        val current = deck ?: return cancelFade("no_deck")
        phase = DeckPhase.PLAYING
        current.playbackParameters = player.playbackParameters
        current.play()
        debugPlayback("crossfade_fade_started")
    }

    /**
     * The primary player just auto-advanced into the item the deck has been playing. Continue
     * the deck's audio on the primary player from the deck position and blend the two identical
     * streams over [HANDOFF_MS] so the swap of output tracks is inaudible.
     */
    private fun handoff(player: Player, current: ExoPlayer) {
        val position = current.currentPosition.coerceAtLeast(0L)
        internalSeek = true
        player.seekTo(position)
        player.volume = 0f
        current.volume = 1f
        phase = DeckPhase.HANDOFF
        handoffDeadline = clock() + HANDOFF_MS
        debugPlayback("crossfade_handoff")
    }

    private fun finishHandoff() {
        primary?.volume = 1f
        deck?.let { it.pause(); it.playWhenReady = false; it.stop(); it.clearMediaItems() }
        phase = DeckPhase.IDLE
        debugPlayback("crossfade_handoff_done")
    }

    private fun cancelFade(reason: String) {
        if (phase == DeckPhase.IDLE) return
        if (phase == DeckPhase.PLAYING || phase == DeckPhase.HANDOFF) primary?.volume = 1f
        deck?.let { it.pause(); it.playWhenReady = false; it.volume = 0f; it.stop(); it.clearMediaItems() }
        phase = DeckPhase.IDLE
        debugPlayback("crossfade_cancel_" + reason)
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) &&
                (phase == DeckPhase.PLAYING || phase == DeckPhase.HANDOFF)
            ) deck?.playWhenReady = player.playWhenReady
            if (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) && phase != DeckPhase.IDLE)
                deck?.playbackParameters = player.playbackParameters
            // Queue, shuffle or repeat changes can retarget what plays next; drop a primed deck.
            if ((events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                        events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) ||
                        events.contains(Player.EVENT_REPEAT_MODE_CHANGED)) &&
                (phase == DeckPhase.ARMING || phase == DeckPhase.READY || phase == DeckPhase.PLAYING)
            ) cancelFade("queue_changed")
            if (events.contains(Player.EVENT_PLAYER_ERROR)) cancelFade("player_error")
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (phase != DeckPhase.PLAYING && phase != DeckPhase.HANDOFF) return
            val current = deck
            val player = primary
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && player != null && current != null &&
                current.playWhenReady && current.mediaItemCount == 1 &&
                current.currentMediaItem?.mediaId == mediaItem?.mediaId
            ) {
                handoff(player, current)
                return
            }
            cancelFade("transition_" + reason)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
        ) {
            if (internalSeek) {
                internalSeek = false
                return
            }
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                reason == Player.DISCONTINUITY_REASON_INTERNAL
            ) return
            if (phase == DeckPhase.PLAYING || phase == DeckPhase.HANDOFF) cancelFade("discontinuity_" + reason)
        }
    }

    private val deckListener = object : Player.Listener {
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            cancelFade("deck_error")
        }
    }

    companion object {
        const val MAX_CROSSFADE_SECONDS = 12
        private const val HANDOFF_MS = 150L
        private const val TICK_MS = 250L
        private const val TICK_FAST_MS = 50L
    }
}
