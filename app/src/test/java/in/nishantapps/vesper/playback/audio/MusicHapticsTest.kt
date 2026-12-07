package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class MusicHapticsTest {
    @Test fun sustainedAudioProducesContinuousWindowsAndSilenceDoesNot() {
        val frames=mutableListOf<TactileFrame>()
        val analyzer=TactileAnalyzer(48000,1){frames+=it}
        repeat(48000){i->analyzer.sample((sin(2*PI*440*i/48000)*6000).toInt().toShort())}
        assertEquals(50,frames.size)
        assertTrue(frames.all{tactileSlot(it).amplitude>0})
        repeat(4800){analyzer.sample(0)}
        assertEquals(0,tactileSlot(frames.last()).amplitude)
    }
    @Test fun bassAndTrebleProduceDifferentTexturesAndAmplitudeFollowsVolume() {
        fun tone(hz:Int,amplitude:Int):TactileSlot {
            var last=TactileFrame(0.0,0.0,0.0,0.0,0.0)
            val analyzer=TactileAnalyzer(48000,1){last=it}
            repeat(4800){i->analyzer.sample((sin(2*PI*hz*i/48000)*amplitude).toInt().toShort())}
            return tactileSlot(last)
        }
        assertTrue(tone(70,8000).onMs>tone(6000,8000).onMs)
        assertTrue(tone(440,15000).amplitude>tone(440,3000).amplitude)
        assertTrue(tone(440,32767).amplitude<=89)
    }
    @Test fun stereoOppositePhaseDoesNotCancel() {
        var last:TactileFrame?=null
        val analyzer=TactileAnalyzer(48000,2){last=it}
        repeat(960){i->
            val x=(sin(i*2*PI*200/48000)*8000).toInt().toShort()
            analyzer.sample(x);analyzer.sample((-x).toShort())
        }
        assertTrue(tactileSlot(last!!).amplitude>0)
    }
    @Test fun mailboxBoundsAndDiscardsStaleAudio() {
        val mailbox=TactileMailbox(4)
        val frame=TactileFrame(.2,.1,.05,.05,.0)
        mailbox.offer(frame,100)
        assertTrue(mailbox.take(100).isEmpty())
        mailbox.setEnabled(true)
        repeat(10){mailbox.offer(frame,100)}
        assertEquals(4,mailbox.take(120,10).size)
        mailbox.offer(frame,100)
        assertTrue(mailbox.take(500).isEmpty())
        mailbox.offer(frame,500)
        mailbox.setEnabled(false)
        assertTrue(mailbox.take(500).isEmpty())
    }
    @Test fun waveformHasFiniteDurationAndNoUnsafeAmplitudeBoost() {
        val slots=listOf(TactileSlot(16,89),TactileSlot(0,0),TactileSlot(5,28))
        val wave=tactileWaveform(slots,true)
        assertEquals(60L,wave.timings.sum())
        assertArrayEquals(intArrayOf(89,0,0,0,28,0),wave.amplitudes)
        val fallback=tactileWaveform(slots,false)
        assertEquals(60L,fallback.timings.sum())
        assertTrue(fallback.timings[0]<=6)
    }
}
