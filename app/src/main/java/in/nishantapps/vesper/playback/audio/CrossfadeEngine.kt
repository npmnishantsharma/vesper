package `in`.nishantapps.vesper.playback.audio

import `in`.nishantapps.vesper.playback.debugPlayback
import `in`.nishantapps.vesper.core.diagnostics.ErrorReporter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.*

internal const val MAX_CROSSFADE_SECONDS=12

internal object FadeMath {
    fun fadeOut(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
    fun fadeIn(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
    fun handoff(progress: Float): Float = progress.coerceIn(0f, 1f)
}

internal enum class DeckPhase { IDLE, ARMING, READY, STARTING, PLAYING, HANDOFF, BLENDING }
internal enum class FadeAction { NONE, ARM, START_FADE }
internal enum class HandoffAction { WAIT, ALIGN, BLEND, SWITCH, FALLBACK }

/** Scheduling is deliberately separate from Android player side effects. */
internal object CrossfadePlanner {
    const val PREPARE_AHEAD_MS = 12_000L
    const val MIN_OVERLAP_MS = 750L
    const val HANDOFF_MS = 120L
    const val HANDOFF_TIMEOUT_MS = 3_000L
    const val ALIGN_TOLERANCE_MS = 30L
    const val MAX_CORRECTIONS = 1

    fun bufferedForOverlap(positionMs:Long,bufferedPositionMs:Long,overlapMs:Long,durationMs:Long):Boolean {
        if(durationMs<=0 || overlapMs<MIN_OVERLAP_MS)return false
        return bufferedPositionMs>=minOf(durationMs,positionMs+overlapMs+500L)
    }

    fun fadeProgress(remainingMs: Long, crossfadeMs: Long): Float =
        if (crossfadeMs <= 0L) 0f else (1f - remainingMs.toFloat() / crossfadeMs).coerceIn(0f, 1f)

    fun crossfading(crossfadeMs: Long, durationMs: Long, hasNext: Boolean, repeatOne: Boolean, live: Boolean): Boolean =
        crossfadeMs > 0L && durationMs >= MIN_OVERLAP_MS * 2 && hasNext && !repeatOne && !live

    /** Leave room at both ends, particularly for unusually short queue items. */
    fun overlap(requestedMs:Long, outgoingMs:Long, incomingMs:Long):Long =
        minOf(requestedMs, outgoingMs / 2, incomingMs / 2).coerceAtLeast(0L)

    fun prepareWindow(crossfadeMs:Long,speed:Float=1f):Long =
        crossfadeMs + (PREPARE_AHEAD_MS * speed.coerceIn(.5f,2f)).toLong()

    fun tick(phase: DeckPhase, remainingMs: Long, crossfadeMs: Long, deckReady: Boolean,
        eligible:Boolean=true, playing:Boolean=true, speed:Float=1f): FadeAction {
        if (!eligible || !playing || crossfadeMs <= 0L || remainingMs < MIN_OVERLAP_MS) return FadeAction.NONE
        return when {
            phase == DeckPhase.IDLE && remainingMs <= prepareWindow(crossfadeMs,speed) -> FadeAction.ARM
            phase == DeckPhase.READY && deckReady && remainingMs <= crossfadeMs -> FadeAction.START_FADE
            else -> FadeAction.NONE
        }
    }

    fun handoff(primaryPlaying:Boolean, deckPlaying:Boolean, driftMs:Long, elapsedMs:Long,
        corrections:Int, seekPending:Boolean):HandoffAction {
        if (!deckPlaying) return HandoffAction.FALLBACK
        if (!primaryPlaying || seekPending) {
            return if(elapsedMs >= HANDOFF_TIMEOUT_MS)HandoffAction.FALLBACK else HandoffAction.WAIT
        }
        if (abs(driftMs)<=ALIGN_TOLERANCE_MS) return HandoffAction.BLEND
        if (elapsedMs>=HANDOFF_TIMEOUT_MS || corrections>=MAX_CORRECTIONS) return HandoffAction.SWITCH
        return HandoffAction.ALIGN
    }
}

/**
 * Two-player overlap on an otherwise native Media3 playlist. The primary remains the sole
 * MediaSession / audio-focus owner. A prepared deck never plays while the primary is paused.
 * In an interrupted overlap prefer ordinary playback over an out-of-sync second song.
 * Native transitions with overlap disabled are untouched (actual gaplessness depends on media).
 */
@UnstableApi
internal class CrossfadeEngine(
    private val deckFactory: () -> ExoPlayer,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val onAudibleGains:(Float,Float)->Unit={_,_->},
    private val analyze:suspend (MediaItem,MediaItem,Long,Long)->AdaptiveFadePlan={_,_,_,max->AdaptiveFadePlanner.plan(max,null,null)},
    /** Both edges decode from saved copies, so an adaptive fade is always accurate. */
    private val downloadedEdge:(MediaItem,MediaItem)->Boolean={_,_->false}
) {
    private data class Target(val fromIndex:Int,val from:MediaItem,val toIndex:Int,val to:MediaItem)
    private var primary: ExoPlayer? = null
    private var deck: ExoPlayer? = null
    private val analysisScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var analysisJob:Job?=null
    private var adaptive=false
    private var activeAdaptive=false
    private var adaptivePlan:AdaptiveFadePlan?=null
    private var planApplied=false
    private var blendLinear=0f
    private var requestedMs = 0L
    private var activeMs = 0L
    private var phase = DeckPhase.IDLE
    private var target:Target?=null
    private var blocked:Pair<Int,MediaItem?>?=null
    private var fadeWindowMs=0L
    private var startedAt=0L
    private var handoffElapsed=0L
    private var blendElapsed=0L
    private var corrections=0
    private var seekAt=0L
    private var expectedSeek:Long?=null
    private var seeking=false
    private var lastTick=0L
    private var released=false
    private var primaryGain=1f
    private var deckGain=0f
    private val handler = Handler(Looper.getMainLooper())

    fun attach(player: ExoPlayer) {
        primary=player
        lastTick=clock()
        player.addListener(listener)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    /** Freeze an audible overlap's duration; changes apply to the next transition. */
    fun updateCrossfade(seconds: Int, adaptiveMode:Boolean=false) {
        val next=seconds.coerceIn(0,MAX_CROSSFADE_SECONDS)*1000L
        if(next==requestedMs && adaptive==adaptiveMode)return
        requestedMs=next;adaptive=adaptiveMode
        if(phase==DeckPhase.ARMING || phase==DeckPhase.READY)cancelFade("setting_changed",false)
        blocked=null
    }

    fun release() {
        released=true
        analysisScope.cancel()
        handler.removeCallbacks(tick)
        primary?.removeListener(listener)
        cancelFade("release",false)
        deck?.let { it.removeListener(deckListener);it.release() }
        deck=null;primary=null
        onAudibleGains(0f,0f)
    }

    private val tick=object:Runnable {
        override fun run() {
            if(released)return
            val now=clock()
            val elapsed=(now-lastTick).coerceIn(0L,250L)
            lastTick=now
            try { step(now,elapsed) }
            catch(e:Exception) {
                ErrorReporter.report("playback","crossfade",e)
                cancelFade("exception")
            }
            if(!released)handler.postDelayed(this,if(phase==DeckPhase.IDLE)200L else 20L)
        }
    }

    private fun intended(player:Player)=player.playWhenReady &&
        player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
        player.playbackState!=Player.STATE_IDLE && player.playbackState!=Player.STATE_ENDED

    private fun gains(out:Float,incoming:Float) {
        val a=out.coerceIn(0f,1f);val b=incoming.coerceIn(0f,1f)
        if(primaryGain!=a){primaryGain=a;primary?.volume=a}
        if(deckGain!=b){deckGain=b;deck?.volume=b}
        publishGains()
    }

    private fun publishGains()=onAudibleGains(
        if(primary?.isPlaying==true)primaryGain else 0f,
        if(deck?.isPlaying==true)deckGain else 0f)

    private fun nextTarget(player:Player):Target? {
        val from=player.currentMediaItem ?: return null
        val next=player.nextMediaItemIndex
        if(next==C.INDEX_UNSET || next==player.currentMediaItemIndex || next !in 0 until player.mediaItemCount)return null
        return Target(player.currentMediaItemIndex,from,next,player.getMediaItemAt(next))
    }

    private fun isHandoff()=phase==DeckPhase.HANDOFF || phase==DeckPhase.BLENDING

    private fun step(now:Long,elapsed:Long) {
        val player=primary ?: return
        val current=deck
        if(isHandoff()) {
            handoffStep(player,current,elapsed,now)
            return
        }
        val candidate=nextTarget(player)
        val remaining=player.duration-player.currentPosition
        val duration=if(phase==DeckPhase.IDLE)requestedMs else activeMs
        val eligible=CrossfadePlanner.crossfading(duration,player.duration,candidate!=null,
            player.repeatMode==Player.REPEAT_MODE_ONE,player.isCurrentMediaItemLive)
        if(phase!=DeckPhase.IDLE && (!eligible || candidate!=target || current?.playerError!=null || (activeAdaptive && player.skipSilenceEnabled))) {
            cancelFade("target_changed")
            return
        }
        if(!player.isPlaying) {
            if(phase==DeckPhase.ARMING || phase==DeckPhase.READY) {
                if(!intended(player))cancelFade("primary_paused",false)
            } else if(phase!=DeckPhase.IDLE)cancelFade("primary_interrupted")
            publishGains()
            return
        }
        if(phase==DeckPhase.IDLE && (blocked==(player.currentMediaItemIndex to player.currentMediaItem)))return
        if(phase==DeckPhase.ARMING && current?.playbackState==Player.STATE_READY) {
            phase=DeckPhase.READY
            debugPlayback("crossfade_deck_ready")
        }
        if(phase==DeckPhase.IDLE) {
            if(adaptive && eligible && (player.skipSilenceEnabled || (candidate!=null &&
                (adaptiveAlbumBoundary(candidate.from,candidate.to,!player.shuffleModeEnabled && candidate.toIndex==candidate.fromIndex+1) ||
                    downloadedEdge(candidate.from,candidate.to))))) {
                return
            }
            if(CrossfadePlanner.tick(phase,remaining,duration,false,eligible,true,
                    player.playbackParameters.speed)==FadeAction.ARM && candidate!=null)arm(player,candidate)
            return
        }
        if(current==null){cancelFade("missing_deck");return}
        if(phase==DeckPhase.ARMING || phase==DeckPhase.READY) {
            if(remaining<CrossfadePlanner.MIN_OVERLAP_MS){cancelFade("not_ready_in_time");return}
            if(phase==DeckPhase.READY) {
                if(activeAdaptive && !planApplied) {
                    val plan=adaptivePlan ?: if(remaining<=AdaptiveFadePlanner.FALLBACK_MS)
                        AdaptiveFadePlanner.plan(activeMs,null,null) else return
                    if(plan.overlapMs<CrossfadePlanner.MIN_OVERLAP_MS){cancelFade("adaptive_native_"+plan.reason);return}
                    activeMs=plan.overlapMs;blendLinear=plan.linearBlend;planApplied=true
                    analysisJob?.cancel();analysisJob=null
                    debugPlayback("adaptive_crossfade_"+plan.reason+"_"+activeMs)
                }
                val window=CrossfadePlanner.overlap(activeMs,player.duration,current.duration)
                if(current.isCurrentMediaItemLive || window<CrossfadePlanner.MIN_OVERLAP_MS) {
                    cancelFade("incoming_ineligible");return
                }
                val ready=current.playbackState==Player.STATE_READY &&
                    CrossfadePlanner.bufferedForOverlap(current.currentPosition,current.bufferedPosition,
                        minOf(window,remaining),current.duration)
                if(CrossfadePlanner.tick(phase,remaining,window,ready,
                        eligible,true)==FadeAction.START_FADE)startFade(player,current,now)
            }
            return
        }
        if(phase==DeckPhase.STARTING) {
            if(current.isPlaying && remaining>=CrossfadePlanner.MIN_OVERLAP_MS) {
                // Start at full outgoing gain, even if the decoder became ready late.
                fadeWindowMs=minOf(remaining,CrossfadePlanner.overlap(activeMs,player.duration,current.duration))
                phase=DeckPhase.PLAYING
                debugPlayback("crossfade_fade_started")
            } else if(remaining<CrossfadePlanner.MIN_OVERLAP_MS || now-startedAt>1_000L) {
                cancelFade("deck_start_timeout");return
            }
        }
        if(phase==DeckPhase.PLAYING) {
            if(!current.isPlaying || current.playbackParameters!=player.playbackParameters ||
                current.skipSilenceEnabled!=player.skipSilenceEnabled) {
                cancelFade("deck_interrupted");return
            }
            val progress=CrossfadePlanner.fadeProgress(remaining,fadeWindowMs)
            val (out,incoming)=adaptiveFadeGains(progress,blendLinear)
            gains(out,incoming)
        }
    }

    private fun arm(player:ExoPlayer,candidate:Target) {
        activeMs=requestedMs
        activeAdaptive=adaptive
        adaptivePlan=null;planApplied=false;blendLinear=0f
        target=candidate
        if(activeAdaptive) {
            val duration=player.duration
            val max=activeMs
            analysisJob=analysisScope.launch {
                val plan=try{withContext(Dispatchers.IO){analyze(candidate.from,candidate.to,duration,max)}}
                catch(e:CancellationException){throw e}
                catch(_:Exception){AdaptiveFadePlanner.plan(max,null,null)}
                if(target==candidate && !planApplied)adaptivePlan=plan
            }
        }
        phase=DeckPhase.ARMING
        val current=deck ?: deckFactory().also { deck=it;it.addListener(deckListener) }
        current.playWhenReady=false
        current.volume=0f;deckGain=0f
        current.playbackParameters=player.playbackParameters
        current.skipSilenceEnabled=player.skipSilenceEnabled
        current.setMediaItems(listOf(candidate.to),0,0L)
        current.prepare()
        debugPlayback("crossfade_deck_armed")
    }

    private fun startFade(player:ExoPlayer,current:ExoPlayer,now:Long) {
        phase=DeckPhase.STARTING
        startedAt=now
        current.playbackParameters=player.playbackParameters
        current.skipSilenceEnabled=player.skipSilenceEnabled
        gains(1f,0f)
        current.play()
    }

    /** Keep the already-playing next track audible while the primary seeks into it. */
    private fun beginHandoff(player:Player,current:ExoPlayer) {
        phase=DeckPhase.HANDOFF
        handoffElapsed=0;blendElapsed=0;corrections=0
        gains(0f,1f)
        alignPrimary(player,current,0L)
        debugPlayback("crossfade_handoff_wait")
    }

    private fun alignPrimary(player:Player,current:ExoPlayer,lead:Long) {
        val duration=player.duration.takeIf{it>0} ?: current.duration.takeIf{it>0}
        val wanted=(current.currentPosition+lead).coerceAtLeast(0L)
        val position=if(duration!=null)wanted.coerceAtMost(duration-1) else wanted
        expectedSeek=position
        seekAt=clock()
        seeking=true
        try { player.seekTo(position) } finally { seeking=false }
    }

    private fun handoffStep(player:ExoPlayer,current:ExoPlayer?,elapsed:Long,now:Long) {
        val expected=target
        if(current==null || expected==null || player.currentMediaItem!=expected.to ||
            player.currentMediaItemIndex!=expected.toIndex || current.playerError!=null ||
            player.playbackState==Player.STATE_IDLE || player.playbackState==Player.STATE_ENDED) {
            cancelFade("handoff_invalid");return
        }
        if(!intended(player)) {
            current.pause()
            // Align the paused session to the deck's last position before releasing it.
            alignPrimary(player,current,0L)
            clearDeck()
            return
        }
        if(!current.playWhenReady)current.play()
        handoffElapsed+=elapsed
        // A pending seek can clear synchronously; do not trust isPlaying until at least one tick.
        val pending=now-seekAt<120L
        val drift=player.currentPosition-current.currentPosition
        if(handoffElapsed>=CrossfadePlanner.HANDOFF_TIMEOUT_MS) {
            if(player.isPlaying && !pending)finishHandoff()
            else cancelFade("handoff_timeout")
            return
        }
        if(phase==DeckPhase.BLENDING) {
            if(!player.isPlaying || pending || abs(drift)>CrossfadePlanner.ALIGN_TOLERANCE_MS*2) {
                phase=DeckPhase.HANDOFF;blendElapsed=0;gains(0f,1f)
            } else if(!current.isPlaying) {
                finishHandoff();return
            } else {
                blendElapsed+=elapsed
                val p=(blendElapsed.toFloat()/CrossfadePlanner.HANDOFF_MS).coerceIn(0f,1f)
                gains(FadeMath.handoff(p),FadeMath.handoff(1f-p))
                if(p>=1f)finishHandoff()
                return
            }
        }
        // Allow a resumed or briefly buffering deck to become audible before abandoning it,
        // but never wait indefinitely on a muted primary.
        if(!current.isPlaying && !player.isPlaying && handoffElapsed<CrossfadePlanner.HANDOFF_TIMEOUT_MS)return
        when(CrossfadePlanner.handoff(player.isPlaying,current.isPlaying,drift,handoffElapsed,corrections,pending)) {
            HandoffAction.WAIT->gains(0f,1f)
            HandoffAction.ALIGN->{
                corrections++
                val lead=((now-seekAt).coerceIn(0L,150L)*player.playbackParameters.speed).toLong()
                alignPrimary(player,current,lead)
            }
            HandoffAction.BLEND->{phase=DeckPhase.BLENDING;blendElapsed=0;gains(0f,1f)}
            HandoffAction.SWITCH->{debugPlayback("crossfade_handoff_unaligned");finishHandoff()}
            HandoffAction.FALLBACK->cancelFade("handoff_timeout_or_deck_stall")
        }
    }

    private fun finishHandoff() {
        clearDeck()
        debugPlayback("crossfade_handoff_done")
    }

    private fun clearDeck() {
        // Reset state before calling player APIs that can deliver reentrant callbacks.
        phase=DeckPhase.IDLE;target=null;expectedSeek=null
        analysisJob?.cancel();analysisJob=null;adaptivePlan=null;planApplied=false;activeAdaptive=false;blendLinear=0f
        activeMs=0;fadeWindowMs=0;handoffElapsed=0;blendElapsed=0;corrections=0
        gains(1f,0f)
        deck?.let { it.pause();it.stop();it.clearMediaItems() }
        publishGains()
    }

    private fun cancelFade(reason:String,block:Boolean=true) {
        if(phase==DeckPhase.IDLE)return
        if(block)primary?.let{blocked=it.currentMediaItemIndex to it.currentMediaItem}
        clearDeck()
        debugPlayback("crossfade_cancel_"+reason)
    }

    private val listener=object:Player.Listener {
        override fun onEvents(player:Player,events:Player.Events) {
            if(phase!=DeckPhase.IDLE) {
                if(!intended(player)) {
                    if(isHandoff()){deck?.pause();publishGains()}
                    else cancelFade("pause_or_focus",phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)
                } else if(!player.isPlaying && (phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)) {
                    cancelFade("primary_buffering")
                }
                if(events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                    if(phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)cancelFade("speed_changed")
                    else deck?.playbackParameters=player.playbackParameters
                }
                if(!isHandoff() && phase!=DeckPhase.IDLE &&
                    (nextTarget(player)!=target || player.repeatMode==Player.REPEAT_MODE_ONE))
                    cancelFade("queue_changed",false)
                if(events.contains(Player.EVENT_PLAYER_ERROR))cancelFade("primary_error")
                if((phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING) &&
                    deck?.skipSilenceEnabled!=primary?.skipSilenceEnabled)cancelFade("silence_setting_changed")
            }
            publishGains()
        }

        override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int) {
            blocked=null
            if(phase==DeckPhase.IDLE)return
            val current=deck
            val player=primary
            val expected=target
            if(phase==DeckPhase.PLAYING && reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                player!=null && current!=null && expected!=null && intended(player) && current.isPlaying &&
                player.currentMediaItemIndex==expected.toIndex && mediaItem==expected.to &&
                current.currentMediaItem==expected.to) {
                beginHandoff(player,current)
            } else cancelFade("transition_"+reason,false)
        }

        override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int) {
            if(reason==Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason==Player.DISCONTINUITY_REASON_INTERNAL)return
            val expected=expectedSeek
            if(isHandoff() && reason==Player.DISCONTINUITY_REASON_SEEK &&
                (seeking || (expected!=null && clock()-seekAt<500L &&
                    abs(newPosition.positionMs-expected)<=CrossfadePlanner.ALIGN_TOLERANCE_MS))) {
                expectedSeek=null
                return
            }
            blocked=null
            cancelFade("discontinuity_"+reason,false)
        }
    }

    private val deckListener=object:Player.Listener {
        override fun onIsPlayingChanged(isPlaying:Boolean) {
            if(!isPlaying && phase==DeckPhase.PLAYING)cancelFade("deck_buffering")
            publishGains()
        }
        override fun onPlayerError(error:androidx.media3.common.PlaybackException) {
            cancelFade("deck_error")
        }
    }


}
