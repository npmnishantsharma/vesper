package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test

class MusicHapticsTest {
    @Test fun onlyFreshDistinctStrongBeatsTrigger() {
        val gate=BeatHapticGate()
        assertNull(gate.accept(null,1000))
        assertNull(gate.accept(MusicBeat(1000,.2f),1000))
        assertNull(gate.accept(MusicBeat(800,.8f),1000))
        val beat=MusicBeat(1000,.8f)
        assertNotNull(gate.accept(beat,1010))
        assertNull(gate.accept(beat,1020))
        assertNull(gate.accept(MusicBeat(1100,1f),1100))
        assertNotNull(gate.accept(MusicBeat(1250,1f),1250))
    }
    @Test fun resetDiscardsPreviouslyDecodedBeat() {
        val gate=BeatHapticGate()
        val beat=MusicBeat(1000,.8f)
        gate.reset(beat)
        assertNull(gate.accept(beat,1020))
        assertNotNull(gate.accept(MusicBeat(1250,.8f),1250))
    }
    @Test fun pulsesAreShortAndBounded() {
        val gate=BeatHapticGate()
        val soft=gate.accept(MusicBeat(1000,.45f),1000)!!
        val strong=gate.accept(MusicBeat(1300,1f),1300)!!
        assertTrue(soft.amplitude<strong.amplitude)
        assertTrue(strong.amplitude<=86)
        assertTrue(strong.durationMs<=18)
        assertNull(gate.accept(MusicBeat(1600,Float.NaN),1600))
    }
}
