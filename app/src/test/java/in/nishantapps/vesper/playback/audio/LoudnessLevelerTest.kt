package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LoudnessLevelerTest {
    private fun settled(amplitude:Double,target:LevelingTarget):Double {
        val l=LoudnessLeveler(1000,1,target)
        var gain=1.0
        repeat(12000){gain=l.gainForSample(amplitude)}
        return amplitude*gain
    }
    @Test fun steadyLoudInputsConvergeToSameTarget() {
        val a=settled(.5,LevelingTarget.BALANCED)
        val b=settled(.9,LevelingTarget.BALANCED)
        assertEquals(10.0.pow(-18.0/20),a,.001)
        assertEquals(a,b,.001)
    }
    @Test fun strengthsOnlyAttenuateAndQuietInputIsUnchanged() {
        assertTrue(settled(.7,LevelingTarget.QUIET)<settled(.7,LevelingTarget.BALANCED))
        assertTrue(settled(.7,LevelingTarget.BALANCED)<settled(.7,LevelingTarget.GENTLE))
        for(t in LevelingTarget.entries)assertEquals(.01,settled(.01,t),1e-8)
    }
    @Test fun silentAndQuietPassagesDoNotCauseGainPumping() {
        val l=LoudnessLeveler(1000,1,LevelingTarget.BALANCED)
        var gain=1.0
        repeat(10000){gain=l.gainForSample(.7)}
        val before=gain
        repeat(10000){gain=l.gainForSample(.001)}
        assertEquals(before,gain,1e-5)
        repeat(10000){gain=l.gainForSample(0.0)}
        assertEquals(before,gain,1e-5)
    }
    @Test fun trackResetRelearnsQuieterTrackWithoutInstantGainJump() {
        val l=LoudnessLeveler(1000,1,LevelingTarget.BALANCED)
        var gain=1.0
        repeat(10000){gain=l.gainForSample(.8)}
        val before=gain
        l.resetMeasurement()
        assertEquals(before,l.gainForSample(.04),1e-5)
        repeat(30000){gain=l.gainForSample(.04)}
        assertTrue(gain>.99)
        assertTrue(gain<=1.0)
    }
    @Test fun gainRemainsLinkedAcrossStereoFrames() {
        val l=LoudnessLeveler(1000,2,LevelingTarget.BALANCED)
        repeat(10000) {
            val left=l.gainForSample(.9)
            val right=l.gainForSample(.1)
            assertEquals(left,right,0.0)
        }
    }
    @Test fun peakProtectionKeepsStereoRatioAndBoundsSamples() {
        val dsp=PcmToneEngine(48000,2,AudioPreferences(normalization=true))
        val input=ByteBuffer.allocate(4).order(ByteOrder.nativeOrder())
        val output=ByteBuffer.allocate(4).order(ByteOrder.nativeOrder())
        input.putShort(32767).putShort(16384).flip()
        dsp.processFrame(input,output);output.flip()
        val left=output.short.toInt();val right=output.short.toInt()
        assertTrue(left<=29205)
        assertEquals(2.0,left.toDouble()/right,.001)
    }
    @Test fun limiterReleasesGraduallyAndDoesNotAmplify() {
        val guard=LinkedPeakGuard(1000)
        val initial=guard.gainForPeak(1.2)
        assertTrue(initial<1.0)
        val first=guard.gainForPeak(.1)
        assertTrue(first>initial && first<1.0)
        var last=first
        repeat(1000){last=guard.gainForPeak(.1)}
        assertTrue(last in .99..1.0)
    }
}
