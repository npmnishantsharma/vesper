package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class DebugHapticWaveformsTest {
    private fun track(levels:FloatArray, sharpness:Float=.5f) =
        ImportedHapticTrack("test","Test",levels.size*10L,1,levels,FloatArray(levels.size){sharpness})

    @Test fun higherIntensityIncreasesOnTimeOnBinaryMotor() {
        val soft=track(FloatArray(200){.2f})
        val strong=track(FloatArray(200){.9f})
        val quiet=HapticWaveforms.plan(soft,0,1f,false)
        val loud=HapticWaveforms.plan(strong,0,1f,false)
        fun on(w:HapticWaveforms.Waveform)=w.times.indices.sumOf { if(w.amplitudes[it]>0)w.times[it] else 0L }
        assertTrue(on(quiet)>0)
        assertTrue(on(loud)>on(quiet))
        assertTrue(on(loud)<loud.duration)
        assertEquals(2000L,loud.duration)
        assertTrue(loud.amplitudes.all { it==0 || it==255 })
    }

    @Test fun binaryPreservesShortAccentsAndSilence() {
        val levels=FloatArray(200)
        for(i in 100..103)levels[i]=.4f
        val waveform=HapticWaveforms.plan(track(levels),0,1f,false)
        assertArrayEquals(longArrayOf(1000,20,980),waveform.times)
        assertArrayEquals(intArrayOf(0,255,0),waveform.amplitudes)
    }

    @Test fun amplitudePathUsesOriginalEnvelopeAndStrength() {
        val levels=FloatArray(200){.5f}
        val waveform=HapticWaveforms.plan(track(levels),0,1f,true)
        assertArrayEquals(longArrayOf(2000),waveform.times)
        assertArrayEquals(intArrayOf(83),waveform.amplitudes)
    }

    @Test fun seekingAndSpeedUseMediaPositionRatherThanResettingPattern() {
        val levels=FloatArray(400){if(it<200)0f else .8f}
        val t=track(levels)
        val fast=HapticWaveforms.plan(t,1000,2f,true)
        assertArrayEquals(longArrayOf(500,1000),fast.times)
        assertEquals(0,fast.amplitudes[0])
        assertEquals(133,fast.amplitudes[1])
        val seek=HapticWaveforms.plan(t,2050,1f,true)
        assertEquals(1950L,seek.duration)
        assertEquals(133,seek.amplitudes[0])
    }

    @Test fun binaryTextureChangesPulseSpacingAndIsDeterministic() {
        val low=track(FloatArray(300){.6f},0f)
        val high=track(FloatArray(300){.6f},1f)
        val soft=HapticWaveforms.plan(low,0,1f,false)
        val sharp=HapticWaveforms.plan(high,0,1f,false)
        assertTrue(sharp.times.size>soft.times.size)
        val a=HapticWaveforms.plan(high,500,1f,false,1000)
        val b=HapticWaveforms.plan(high,500,1f,false,1000)
        assertArrayEquals(a.times,b.times)
        assertArrayEquals(a.amplitudes,b.amplitudes)
    }
}
