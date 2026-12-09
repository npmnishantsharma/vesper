package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class CrossfadeEngineTest {
    @Test fun fadeGainsReachFullScaleAtBothEnds() {
        assertEquals(1f, FadeMath.fadeOut(0f), 1e-4f)
        assertEquals(0f, FadeMath.fadeIn(0f), 1e-4f)
        assertEquals(0f, FadeMath.fadeOut(1f), 1e-4f)
        assertEquals(1f, FadeMath.fadeIn(1f), 1e-4f)
    }

    @Test fun equalPowerKeepsMixEnergyStable() {
        listOf(0f, .25f, .5f, .75f, 1f).forEach { p ->
            val energy = FadeMath.fadeOut(p).toDouble().pow(2) + FadeMath.fadeIn(p).toDouble().pow(2)
            assertEquals("at $p", 1.0, energy, 1e-4)
        }
    }

    @Test fun fadesAreMonotonic() {
        var previousOut = 2f
        var previousIn = -1f
        for (step in 0..20) {
            val p = step / 20f
            val out = FadeMath.fadeOut(p)
            val into = FadeMath.fadeIn(p)
            assertTrue(out <= previousOut + 1e-5f)
            assertTrue(into >= previousIn - 1e-5f)
            previousOut = out
            previousIn = into
        }
    }

    @Test fun handoffBlendIsLinearSoIdenticalAudioSumsToOne() {
        assertEquals(0f, FadeMath.handoff(0f), 1e-5f)
        assertEquals(.5f, FadeMath.handoff(.5f), 1e-5f)
        assertEquals(1f, FadeMath.handoff(1f), 1e-5f)
        listOf(0f, .3f, .5f, .8f, 1f).forEach { p ->
            assertEquals(1f, FadeMath.handoff(p) + FadeMath.handoff(1f - p), 1e-5f)
        }
    }

    @Test fun progressClampsOutsideTheFadeWindow() {
        assertEquals(0f, CrossfadePlanner.fadeProgress(60_000, 6_000), 1e-4f)
        assertEquals(0f, CrossfadePlanner.fadeProgress(6_000, 6_000), 1e-4f)
        assertEquals(.5f, CrossfadePlanner.fadeProgress(3_000, 6_000), 1e-4f)
        assertEquals(1f, CrossfadePlanner.fadeProgress(0, 6_000), 1e-4f)
        assertEquals(1f, CrossfadePlanner.fadeProgress(-2_000, 6_000), 1e-4f)
        assertEquals(0f, CrossfadePlanner.fadeProgress(3_000, 0), 1e-4f)
    }

    @Test fun crossfadeNeedsDurationNextTrackAndNoSelfRepeat() {
        assertTrue(CrossfadePlanner.crossfading(6_000, 180_000, hasNext = true, repeatOne = false, live = false))
        assertFalse(CrossfadePlanner.crossfading(0, 180_000, hasNext = true, repeatOne = false, live = false))
        assertFalse(CrossfadePlanner.crossfading(6_000, 0, hasNext = true, repeatOne = false, live = false))
        assertFalse(CrossfadePlanner.crossfading(6_000, 180_000, hasNext = false, repeatOne = false, live = false))
        assertFalse(CrossfadePlanner.crossfading(6_000, 180_000, hasNext = true, repeatOne = true, live = false))
        assertFalse(CrossfadePlanner.crossfading(6_000, 180_000, hasNext = true, repeatOne = false, live = true))
    }

    @Test fun plannerArmsInsideThePrepareWindow() {
        assertEquals(FadeAction.ARM, CrossfadePlanner.tick(DeckPhase.IDLE, 11_000, 6_000, deckReady = false))
        assertEquals(FadeAction.ARM, CrossfadePlanner.tick(DeckPhase.IDLE, 6_000, 6_000, deckReady = false))
        assertEquals(FadeAction.NONE, CrossfadePlanner.tick(DeckPhase.IDLE, 19_000, 6_000, deckReady = false))
    }

    @Test fun plannerStartsTheFadeOnlyWithAReadyDeck() {
        assertEquals(FadeAction.START_FADE, CrossfadePlanner.tick(DeckPhase.READY, 5_000, 6_000, deckReady = true))
        assertEquals(FadeAction.NONE, CrossfadePlanner.tick(DeckPhase.READY, 0, 6_000, deckReady = true))
        assertEquals(FadeAction.NONE, CrossfadePlanner.tick(DeckPhase.READY, 5_000, 6_000, deckReady = false))
        assertEquals(FadeAction.NONE, CrossfadePlanner.tick(DeckPhase.READY, 7_000, 6_000, deckReady = true))
    }

    @Test fun plannerIsSilentWhenCrossfadeIsOff() {
        DeckPhase.entries.forEach { phase ->
            assertEquals(phase.name, FadeAction.NONE, CrossfadePlanner.tick(phase, 100, 0, deckReady = true))
        }
    }

    @Test fun neitherPreloadNorOverlapStartsWhenPausedOrIneligible() {
        for(phase in listOf(DeckPhase.IDLE,DeckPhase.READY)) {
            assertEquals(FadeAction.NONE,CrossfadePlanner.tick(phase,5000,6000,true,playing=false))
            assertEquals(FadeAction.NONE,CrossfadePlanner.tick(phase,5000,6000,true,eligible=false))
        }
    }

    @Test fun maximumOverlapStillHasExtraPreparationTime() {
        assertEquals(24000L,CrossfadePlanner.prepareWindow(12000))
        assertEquals(36000L,CrossfadePlanner.prepareWindow(12000,2f))
        assertEquals(FadeAction.ARM,CrossfadePlanner.tick(DeckPhase.IDLE,23000,12000,false))
        assertEquals(FadeAction.NONE,CrossfadePlanner.tick(DeckPhase.IDLE,25000,12000,false))
    }

    @Test fun shortTracksCannotBeConsumedByTheOverlap() {
        assertEquals(2000L,CrossfadePlanner.overlap(12000,4000,180000))
        assertEquals(1500L,CrossfadePlanner.overlap(12000,180000,3000))
        assertEquals(0L,CrossfadePlanner.overlap(12000,180000,-1))
        assertFalse(CrossfadePlanner.crossfading(6000,1000,true,false,false))
    }

    @Test fun lateStartBeginsAtFullOutgoingGain() {
        val actualWindow=2100L
        assertEquals(1f,FadeMath.fadeOut(CrossfadePlanner.fadeProgress(actualWindow,actualWindow)),1e-4f)
        assertEquals(0f,FadeMath.fadeIn(CrossfadePlanner.fadeProgress(actualWindow,actualWindow)),1e-4f)
        assertEquals(FadeAction.NONE,CrossfadePlanner.tick(DeckPhase.READY,500,6000,true))
    }

    @Test fun handoffWaitsForPrimaryReadinessAndPendingSeek() {
        assertEquals(HandoffAction.WAIT,CrossfadePlanner.handoff(false,true,0,100,0,false))
        assertEquals(HandoffAction.WAIT,CrossfadePlanner.handoff(true,true,0,100,0,true))
        assertEquals(HandoffAction.BLEND,CrossfadePlanner.handoff(true,true,25,400,0,false))
    }

    @Test fun handoffDoesNotBlendMisalignedAudio() {
        assertEquals(HandoffAction.ALIGN,CrossfadePlanner.handoff(true,true,35,400,0,false))
    }

    @Test fun misalignedHandoffCorrectsOnceRatherThanMixingDifferentPositions() {
        assertEquals(HandoffAction.ALIGN,CrossfadePlanner.handoff(true,true,-250,200,0,false))
        assertEquals(HandoffAction.SWITCH,CrossfadePlanner.handoff(true,true,-250,800,1,false))
    }

    @Test fun stalledHandoffHasBoundedFallback() {
        assertEquals(HandoffAction.FALLBACK,CrossfadePlanner.handoff(false,true,0,3000,0,false))
        assertEquals(HandoffAction.FALLBACK,CrossfadePlanner.handoff(true,false,0,100,0,false))
    }
    @Test fun overlapRequiresEnoughBufferedAudio() {
        assertFalse(CrossfadePlanner.bufferedForOverlap(0,1000,6000,180000))
        assertTrue(CrossfadePlanner.bufferedForOverlap(0,6500,6000,180000))
        assertTrue(CrossfadePlanner.bufferedForOverlap(0,3000,1500,3000))
        assertFalse(CrossfadePlanner.bufferedForOverlap(0,10000,6000,-1))
        assertFalse(CrossfadePlanner.bufferedForOverlap(0,10000,500,180000))
    }
}
