package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AudioDspTest {
    @Test fun disabledAndFlatAreBitExact() {
        val disabled=PcmToneEngine(48000,2,AudioPreferences())
        val flat=PcmToneEngine(48000,2,AudioPreferences(equalizer=true))
        for(x in -32768..32767 step 113) {
            assertEquals(x.toShort(),disabled.sample(x.toShort()))
            assertEquals(x.toShort(),flat.sample(x.toShort()))
        }
    }
    @Test fun levelingReducesLoudAudioAndDoesNotBoostQuietAudio() {
        val dsp=PcmToneEngine(48000,1,AudioPreferences(normalization=true))
        var out:Short=0
        repeat(48000*3){out=dsp.sample(30000)}
        assertTrue(out.toInt() in 1..15000)
        val quiet=PcmToneEngine(48000,1,AudioPreferences(normalization=true))
        repeat(48000) { assertEquals(400.toShort(),quiet.sample(400)) }
    }
    @Test fun equalizerKeepsChannelsIndependentAndPreservesSilence() {
        val dsp=PcmToneEngine(48000,2,AudioPreferences(equalizer=true,bands=listOf(3,0,0,-3,0)))
        repeat(4800) { i ->
            dsp.sample((sin(i*2*PI*60/48000)*15000).toInt().toShort())
            assertEquals(0.toShort(),dsp.sample(0))
        }
    }
    @Test fun bassCutChangesFrequencyResponse() {
        val dsp=PcmToneEngine(48000,1,AudioPreferences(equalizer=true,bands=listOf(-6,0,0,0,0)))
        var before=0.0;var after=0.0
        repeat(48000) { i ->
            val x=(sin(i*2*PI*60/48000)*10000).toInt().toShort()
            val y=dsp.sample(x)
            if(i>24000){before+=x.toDouble()*x;after+=y.toDouble()*y}
        }
        assertTrue(sqrt(after/before) in .45.. .56)
    }
    @Test fun stereoBalanceAttenuatesOnlyOppositeChannel() {
        val left=PcmToneEngine(48000,2,AudioPreferences(balance=-100))
        val right=PcmToneEngine(48000,2,AudioPreferences(balance=100))
        repeat(100) {
            assertEquals(12000.toShort(),left.sample(12000))
            assertEquals(0.toShort(),left.sample(-12000))
            assertEquals(0.toShort(),right.sample(12000))
            assertEquals((-12000).toShort(),right.sample(-12000))
        }
        val partial=PcmToneEngine(48000,2,AudioPreferences(balance=25))
        assertEquals(9000.toShort(),partial.sample(12000))
        assertEquals(12000.toShort(),partial.sample(12000))
    }

    @Test fun monoAndMultichannelRemainUnchanged() {
        for(channels in listOf(1,6,8)) {
            val dsp=PcmToneEngine(48000,channels,AudioPreferences(balance=-100))
            repeat(100) { assertEquals(12345.toShort(),dsp.sample(12345)) }
        }
    }

    @Test fun balanceUpdatesRampAndReturnToCenter() {
        val dsp=PcmToneEngine(48000,2,AudioPreferences())
        dsp.setBalance(100)
        val first=dsp.sample(10000).toInt()
        assertTrue(first in 1..9999)
        assertEquals(10000.toShort(),dsp.sample(10000))
        repeat(720) { dsp.sample(10000);dsp.sample(10000) }
        assertEquals(0.toShort(),dsp.sample(10000))
        assertEquals(10000.toShort(),dsp.sample(10000))
        dsp.setBalance(0)
        repeat(720) { dsp.sample(10000);dsp.sample(10000) }
        assertEquals(10000.toShort(),dsp.sample(10000))
        assertEquals(10000.toShort(),dsp.sample(10000))
    }
}
