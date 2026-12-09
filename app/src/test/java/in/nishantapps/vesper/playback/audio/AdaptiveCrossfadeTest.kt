package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test

class AdaptiveCrossfadeTest {
    private fun edge(quiet:Long=0,rms:Double=.08,bpm:Double?=null,silent:Boolean=false)=EdgeProfile(quiet,rms,bpm,silent)
    @Test fun quietEdgesAllowLongerOverlapWithinMaximum() {
        val plan=AdaptiveFadePlanner.plan(6000,edge(3000),edge(2000))
        assertEquals(6000L,plan.overlapMs)
        assertEquals(3000L,AdaptiveFadePlanner.plan(3000,edge(3000),edge(2000)).overlapMs)
    }
    @Test fun loudHardEdgesKeepNativeTransition() {
        assertEquals(0L,AdaptiveFadePlanner.plan(12000,edge(rms=.2),edge(rms=.18)).overlapMs)
        assertEquals(0L,AdaptiveFadePlanner.plan(12000,edge(silent=true),edge(silent=true)).overlapMs)
    }
    @Test fun fallbackIsConservativeAndOffRemainsOff() {
        assertEquals(1500L,AdaptiveFadePlanner.plan(12000,null,null).overlapMs)
        assertEquals(1000L,AdaptiveFadePlanner.plan(1000,null,edge()).overlapMs)
        assertEquals(0L,AdaptiveFadePlanner.plan(0,null,null).overlapMs)
    }
    @Test fun incompatibleTemposShortenOverlapWithoutChangingPlaybackSpeed() {
        assertEquals(1000L,AdaptiveFadePlanner.plan(6000,edge(bpm=120.0),edge(bpm=83.0)).overlapMs)
        assertEquals(2000L,AdaptiveFadePlanner.plan(6000,edge(bpm=120.0),edge(bpm=60.0)).overlapMs)
    }
    @Test fun energyEdgesUseCorrectDirectionAndRejectIncompleteInputs() {
        val bins=List(120){if(it<20 || it>=90).001f else .12f}
        assertEquals(1000L,edgeProfile(bins,false)!!.quietMs)
        assertEquals(1500L,edgeProfile(bins,true)!!.quietMs)
        assertNull(edgeProfile(listOf(.1f),true))
        assertNull(edgeProfile(List(120){Float.NaN},false))
    }
    @Test fun rhythmicOnsetEstimatesTempoAndFlatSignalsDoNot() {
        val pulse=List(240){if(it%10==0).22f else .04f}
        assertEquals(120.0,edgeTempo(pulse)!!,.01)
        assertNull(edgeTempo(List(240){.1f}))
    }
    @Test fun adaptiveGainsHaveStableEndpointsAndLinearModeConservesPeakSum() {
        assertEquals(1f,adaptiveFadeGains(0f,.35f).first,1e-5f)
        assertEquals(0f,adaptiveFadeGains(0f,.35f).second,1e-5f)
        assertEquals(0f,adaptiveFadeGains(1f,.35f).first,1e-5f)
        assertEquals(1f,adaptiveFadeGains(1f,.35f).second,1e-5f)
        for(i in 0..20) {
            val (a,b)=adaptiveFadeGains(i/20f,1f)
            assertEquals(1f,a+b,1e-5f)
        }
    }
    @Test fun loudnessMismatchChoosesConservativeCurve() {
        assertEquals(1f,AdaptiveFadePlanner.plan(6000,edge(1000,.025),edge(1000,.15)).linearBlend,1e-5f)
    }
}
