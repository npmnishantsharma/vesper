package `in`.nishantapps.vesper.playback

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DebugHapticRecordingTest {
    @Test fun exportPreservesSubmittedWaveformAndTiming() {
        val command=HapticCommand(105,1234,1.25f,"vibrate",
            listOf(10L,10L,10L),listOf(0,82,165),"submitted",true)
        val root=JSONObject(HapticRecordingSnapshot("track","Test",3000,200,false,false,
            listOf(command)).toJson())
        assertEquals("haptictune-playback-trace",root.getString("format"))
        assertFalse(root.getBoolean("physicalMotorMeasured"))
        assertFalse(root.getBoolean("sharpnessRendered"))
        val event=root.getJSONArray("commands").getJSONObject(0)
        assertEquals(105L,event.getLong("elapsedMs"))
        assertEquals(1234L,event.getLong("positionMs"))
        assertEquals(1.25,event.getDouble("playbackSpeed"),0.0)
        assertEquals(165,event.getJSONArray("amplitudes").getInt(2))
        assertEquals(10L,event.getJSONArray("timingsMs").getLong(0))
        assertTrue(event.getBoolean("hasAmplitudeControl"))
    }
}
