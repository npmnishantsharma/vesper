package `in`.nishantapps.vesper.playback.audio

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class DeviceEqualizerTest {
    private val speaker=DeviceEqRoute(deviceEqKey(2,""),"Speaker",false)
    private val buds=DeviceEqRoute(deviceEqKey(8,"example-a"),"Buds",false)
    private val other=DeviceEqRoute(deviceEqKey(8,"example-b"),"Other buds",false)
    private fun route(device:DeviceEqRoute?)=EqRouteSnapshot(device,listOf(speaker,buds,other))
    private val warm=DeviceEqProfile(true,EqPreset.WARM,EqPreset.WARM.bands)
    /** In-memory preference adapter; exercise the same codec and store as the app. */
    private fun preferences():SharedPreferences {
        val data=mutableMapOf<String,Any?>()
        val editor=Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences.Editor::class.java)){proxy,method,args->
            when(method.name) {
                "putString","putBoolean","putInt"->{data[args[0] as String]=args[1];proxy}
                "apply"->null
                "commit"->true
                else->error("Unexpected editor method "+method.name)
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences::class.java)){_,method,args->
            when(method.name) {
                "getString","getBoolean","getInt"->data[args[0] as String] ?: args[1]
                "edit"->editor
                else->error("Unexpected preference method "+method.name)
            }
        } as SharedPreferences
    }
    @Test fun stableDeviceKeysDoNotContainRawAddresses() {
        assertEquals(deviceEqKey(8,"AA:BB:CC:DD:EE:FF"),deviceEqKey(8,"aa:bb:cc:dd:ee:ff"))
        assertNotEquals(buds.key,other.key)
        assertFalse(deviceEqKey(8,"AA:BB:CC:DD:EE:FF").contains("aa:bb"))
        assertEquals("type-8",deviceEqKey(8,"02:00:00:00:00:00"))
        assertEquals("type-8",deviceEqKey(8,""))
    }
    @Test fun codecRoundTripAndMalformedProfileRejection() {
        val profiles=mapOf(buds.key to warm,other.key to DeviceEqProfile(false,EqPreset.CUSTOM,listOf(-6,0,2,3,6)))
        assertEquals(profiles,DeviceEqCodec.decode(DeviceEqCodec.encode(profiles)))
        assertTrue(DeviceEqCodec.decode("bad json").isEmpty())
        assertTrue(DeviceEqCodec.decode("""{"type-8":{"enabled":true,"preset":"FLAT","bands":"0,0,bad,0,0,0"}}""").isEmpty())
    }
    @Test fun routeSelectionRespectsDefaultAndDisconnectedManualDevice() {
        assertNull(selectedEqRoute(false,AUTO_EQ_ROUTE,route(buds)))
        assertEquals(buds,selectedEqRoute(true,AUTO_EQ_ROUTE,route(buds)))
        assertNull(selectedEqRoute(true,AUTO_EQ_ROUTE,route(null)))
        assertNull(selectedEqRoute(true,DEFAULT_EQ_ROUTE,route(buds)))
        assertEquals(other,selectedEqRoute(true,other.key,route(buds)))
        assertNull(selectedEqRoute(true,other.key,EqRouteSnapshot(speaker,listOf(speaker))))
    }
    @Test fun deviceEditsDoNotOverwriteDefaultOrAnotherDevice() {
        val prefs=preferences()
        AudioPreferences(equalizer=true,preset=EqPreset.FLAT).save(prefs)
        val store=DeviceEqStore(prefs)
        store.setEnabled(true)
        assertTrue(store.saveSettings(warm.applyTo(store.effective(route(buds))).copy(crossfadeSeconds=6),route(buds)))
        assertEquals(EqPreset.WARM,store.effective(route(buds)).preset)
        assertEquals(EqPreset.FLAT,store.effective(route(other)).preset)
        assertEquals(EqPreset.FLAT,AudioPreferences.read(prefs).preset)
        assertEquals(6,store.effective(route(other)).crossfadeSeconds)
        assertTrue(store.saveSettings(store.effective(route(other)).copy(normalization=true),route(other)))
        assertFalse(other.key in store.profiles)
        val restored=DeviceEqStore(prefs)
        assertEquals(warm,DeviceEqProfile.from(restored.effective(route(buds))))
        assertTrue(restored.effective(route(buds)).normalization)
        restored.reset(buds)
        assertEquals(EqPreset.FLAT,restored.effective(route(buds)).preset)
    }
    @Test fun autoReconnectRestoresPresetAndManualSelectionSurvivesRestart() {
        val prefs=preferences()
        val store=DeviceEqStore(prefs)
        store.setEnabled(true)
        store.saveSettings(warm.applyTo(store.effective(route(buds))),route(buds))
        assertEquals(EqPreset.FLAT,store.effective(route(speaker)).preset)
        assertEquals(EqPreset.WARM,store.effective(route(buds)).preset)
        store.select(buds.key)
        val restored=DeviceEqStore(prefs)
        assertEquals(buds.key,restored.selection)
        assertEquals(EqPreset.FLAT,restored.effective(EqRouteSnapshot(speaker,listOf(speaker))).preset)
        assertEquals(EqPreset.WARM,restored.effective(route(buds)).preset)
        restored.setEnabled(false)
        assertEquals(EqPreset.FLAT,restored.effective(route(buds)).preset)
    }
    @Test fun eqChangeKeepsExistingNormalizationEnvelope() {
        val config=AudioPreferences(normalization=true)
        val first=PcmToneEngine(48000,1,config)
        var prior:Short=0
        repeat(48000*4){prior=first.sample(24000)}
        val second=PcmToneEngine(48000,1,config.copy(equalizer=true),first)
        assertEquals(prior.toDouble(),second.sample(24000).toDouble(),2.0)
    }
}
