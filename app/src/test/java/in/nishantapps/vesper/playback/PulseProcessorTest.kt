package `in`.nishantapps.vesper.playback



import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class PulseProcessorTest {
    @After
    fun tearDown() {
        AudioPulse.energy = 0f
        AudioPulse.bass = 0f
        AudioPulse.beat = 0f
    }

    @Test
    fun reusedOutputBufferPassedBackAsInputDoesNotCrashOrCorruptPcm() {
        val processor = PulseProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        assertTrue(processor.isActive)

        // First call allocates BaseAudioProcessor's reusable direct buffer (8 bytes).
        processor.queueInput(pcm16(1000, -1000, 2000, -2000))
        val reused = processor.getOutput()
        assertEquals(8, reused.remaining())

        // Overwrite its backing memory with new PCM and leave it partially consumed at offset 4,
        // matching an AudioTrack back-pressure cycle.
        val backing = reused.duplicate().order(ByteOrder.nativeOrder())
        backing.clear()
        backing.putShort(3000).putShort(-3000).putShort(4000).putShort(-4000)
        reused.position(4)
        val expectedRemaining = ByteArray(reused.remaining()).also { reused.duplicate().get(it) }

        // Old code: replaceOutputBuffer(4) returned `reused` itself and .put(reused) threw
        // IllegalArgumentException("The source buffer is this buffer").
        processor.queueInput(reused)

        val output = processor.getOutput()
        assertEquals(expectedRemaining.size, output.remaining())
        val actual = ByteArray(output.remaining()).also { output.get(it) }
        assertArrayEquals(expectedRemaining, actual)
        assertFalse(processor.getOutput().hasRemaining())
    }

    @Test
    fun emptyInputProducesNoOutputAndLeavesPipelineIdle() {
        val processor = PulseProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        processor.queueInput(AudioProcessor.EMPTY_BUFFER)

        assertFalse(processor.getOutput().hasRemaining())
    }

    @Test
    fun pcmIsConsumedObservedWithoutModificationAndResetOnFlush() {
        val processor = PulseProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val samples = ShortArray(480) { index -> if (index % 2 == 0) 16_000 else -16_000 }
        val input = pcm16(*samples)
        val expected = ByteArray(input.remaining()).also { input.duplicate().get(it) }

        processor.queueInput(input)

        assertFalse("Input must be fully consumed", input.hasRemaining())
        assertTrue(AudioPulse.energy > 0f)
        val output = processor.getOutput()
        val actual = ByteArray(output.remaining()).also { output.get(it) }
        assertArrayEquals(expected, actual)

        processor.flush()

        assertEquals(0f, AudioPulse.energy, 0f)
        assertEquals(0f, AudioPulse.bass, 0f)
        assertEquals(0f, AudioPulse.beat, 0f)
    }

    @Test
    fun nonPcm16EncodingIsRejected() {
        val processor = PulseProcessor()
        val result = processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))

        assertEquals(AudioProcessor.AudioFormat.NOT_SET, result)
        assertFalse(processor.isActive)
    }

    @Test fun mutedDeckAndItsFlushCannotOverrideThePrimaryVisuals() {
        var observed=PulseFrame()
        val mixer=AudiblePulseMixer { observed=it }
        val main=PulseFrame(.5f,.4f,.3f)
        mixer.gains(1f,0f)
        mixer.sample(false,main)
        mixer.sample(true,PulseFrame(1f,1f,1f))
        assertEquals(main,observed)
        mixer.sample(true,PulseFrame())
        assertEquals(main,observed)
    }

    @Test fun pulseMixerFollowsAudibleDeckGainsAndStopsWhenMuted() {
        var observed=PulseFrame()
        val mixer=AudiblePulseMixer { observed=it }
        mixer.sample(false,PulseFrame(.6f,.5f,.4f))
        mixer.sample(true,PulseFrame(.8f,.7f,.9f))
        mixer.gains(0f,1f)
        assertEquals(.8f,observed.energy,1e-5f)
        assertEquals(.9f,observed.beat,1e-5f)
        mixer.gains(.70710678f,.70710678f)
        assertEquals(kotlin.math.sqrt(.5f),observed.energy,1e-5f)
        mixer.gains(0f,0f)
        assertEquals(PulseFrame(),observed)
    }

    private fun pcm16(vararg samples: Short): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { buffer.putShort(it) }
        buffer.flip()
        return buffer
    }
}