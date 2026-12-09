package `in`.nishantapps.vesper.playback.audio

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

internal data class DeviceEqRoute(val key:String,val label:String,val shared:Boolean)
internal data class EqRouteSnapshot(val automatic:DeviceEqRoute?=null,val connected:List<DeviceEqRoute> = emptyList())
internal data class DeviceEqProfile(val enabled:Boolean,val preset:EqPreset,val bands:List<Int>) {
    fun applyTo(base:AudioPreferences)=base.copy(equalizer=enabled,preset=preset,bands=bands)
    companion object {
        fun from(audio:AudioPreferences)=DeviceEqProfile(audio.equalizer,audio.preset,audio.bands.map{it.coerceIn(-6,6)})
    }
}
internal const val DEFAULT_EQ_ROUTE="default"
internal const val AUTO_EQ_ROUTE="auto"
internal const val DEVICE_EQ_LIMIT=64
/** No raw Bluetooth address is saved. When Android withholds an address, use a shared
 * device-type profile rather than treating an ephemeral audio port ID as stable. */
internal fun deviceEqKey(type:Int,address:String):String {
    val clean=address.trim().lowercase(Locale.ROOT)
    if(clean.isBlank() || clean=="00:00:00:00:00:00" || clean=="02:00:00:00:00:00")return "type-$type"
    val digest=MessageDigest.getInstance("SHA-256").digest(clean.toByteArray()).take(16)
        .joinToString(""){"%02x".format(it)}
    return "type-$type-$digest"
}
internal object DeviceEqCodec {
    private val keyPattern=Regex("type-[0-9]{1,4}(-[a-f0-9]{32})?")
    fun encode(profiles:Map<String,DeviceEqProfile>):String=JSONObject().apply {
        profiles.entries.take(DEVICE_EQ_LIMIT).forEach{(k,v)->
            if(keyPattern.matches(k) && v.bands.size==5)put(k,JSONObject().put("enabled",v.enabled)
                .put("preset",v.preset.name).put("bands",v.bands.joinToString(",")))
        }
    }.toString()
    fun decode(raw:String?):Map<String,DeviceEqProfile> = runCatching {
        if(raw==null || raw.length>65536)return emptyMap()
        val root=JSONObject(raw)
        root.keys().asSequence().take(DEVICE_EQ_LIMIT).mapNotNull{k->
            if(!keyPattern.matches(k))return@mapNotNull null
            val obj=root.optJSONObject(k) ?: return@mapNotNull null
            val preset=runCatching{EqPreset.valueOf(obj.optString("preset"))}.getOrNull() ?: return@mapNotNull null
            val parts=obj.optString("bands").split(',')
            if(parts.size!=5)return@mapNotNull null
            val bands=parts.map{it.toIntOrNull()?.coerceIn(-6,6) ?: return@mapNotNull null}
            k to DeviceEqProfile(obj.optBoolean("enabled",false),preset,bands)
        }.toMap()
    }.getOrDefault(emptyMap())
}
internal fun selectedEqRoute(enabled:Boolean,selection:String,snapshot:EqRouteSnapshot):DeviceEqRoute? =
    if(!enabled || selection==DEFAULT_EQ_ROUTE)null
    else if(selection==AUTO_EQ_ROUTE)snapshot.automatic
    else snapshot.connected.firstOrNull{it.key==selection}
internal class DeviceEqStore(private val prefs:SharedPreferences) {
    val enabled get()=prefs.getBoolean("device_eq_enabled",false)
    val selection get()=prefs.getString("device_eq_selection",AUTO_EQ_ROUTE) ?: AUTO_EQ_ROUTE
    val profiles get()=DeviceEqCodec.decode(prefs.getString("device_eq_profiles",null))
    fun setEnabled(value:Boolean){prefs.edit().putBoolean("device_eq_enabled",value).apply()}
    fun select(key:String){prefs.edit().putString("device_eq_selection",key).apply()}
    fun route(snapshot:EqRouteSnapshot)=selectedEqRoute(enabled,selection,snapshot)
    fun effective(snapshot:EqRouteSnapshot):AudioPreferences {
        val base=AudioPreferences.read(prefs)
        return route(snapshot)?.let{profiles[it.key]?.applyTo(base)} ?: base
    }
    fun saveSettings(next:AudioPreferences,snapshot:EqRouteSnapshot):Boolean {
        val base=AudioPreferences.read(prefs)
        val route=route(snapshot)
        if(route==null){next.save(prefs);return true}
        val before=effective(snapshot)
        val changed=DeviceEqProfile.from(next)!=DeviceEqProfile.from(before)
        if(changed) {
            val all=profiles
            if(route.key !in all && all.size>=DEVICE_EQ_LIMIT)return false
            prefs.edit().putString("device_eq_profiles",DeviceEqCodec.encode(all+(route.key to DeviceEqProfile.from(next)))).apply()
        }
        // Non-EQ settings are global. Never overwrite default EQ with an active device's bands.
        DeviceEqProfile.from(base).applyTo(next).save(prefs)
        return true
    }
    fun reset(route:DeviceEqRoute) {
        prefs.edit().putString("device_eq_profiles",DeviceEqCodec.encode(profiles-route.key)).apply()
    }
}

/** Shared main-thread route observation for the player service and settings UI.
 * Android 13+ exposes the expected media route. Multiple/unknown routes use the default;
 * older Android can explicitly select an attached device. No Bluetooth permissions. */
internal class DeviceEqMonitor private constructor(context:Context) {
    private val audio=context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler=Handler(Looper.getMainLooper())
    private val observers=linkedSetOf<(EqRouteSnapshot)->Unit>()
    var snapshot=EqRouteSnapshot();private set
    private var lastRefresh=0L
    private val callback=object:AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices:Array<out AudioDeviceInfo>){refresh(true)}
        override fun onAudioDevicesRemoved(removedDevices:Array<out AudioDeviceInfo>){refresh(true)}
    }
    private fun route(device:AudioDeviceInfo):DeviceEqRoute? {
        if(!device.isSink)return null
        val type=device.type
        val category=when(type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE->"Phone speaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE->"Earpiece"
            AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES->"Wired headphones"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLUETOOTH_SCO->"Bluetooth audio"
            AudioDeviceInfo.TYPE_BLE_HEADSET->"Bluetooth LE headphones"
            AudioDeviceInfo.TYPE_BLE_SPEAKER->"Bluetooth LE speaker"
            AudioDeviceInfo.TYPE_USB_DEVICE,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_ACCESSORY->"USB audio"
            AudioDeviceInfo.TYPE_HDMI,AudioDeviceInfo.TYPE_HDMI_ARC,AudioDeviceInfo.TYPE_HDMI_EARC->"HDMI audio"
            AudioDeviceInfo.TYPE_HEARING_AID->"Hearing device"
            else->return null
        }
        val builtIn=type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE || type==AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        val address=if(!builtIn && Build.VERSION.SDK_INT>=28)runCatching{device.address}.getOrDefault("") else ""
        val key=deviceEqKey(if(type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE)AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else type,address)
        val name=if(builtIn)category else runCatching{device.productName.toString().trim().take(80)}.getOrDefault("")
            .takeIf{it.isNotBlank() && it!="null"} ?: category
        return DeviceEqRoute(key,name,!builtIn && key.count{it=='-'}==1)
    }
    fun observe(observer:(EqRouteSnapshot)->Unit) {
        val first=observers.isEmpty()
        observers+=observer
        if(first)runCatching{audio.registerAudioDeviceCallback(callback,handler)}
        val before=snapshot
        refresh(true)
        if(snapshot==before)observer(snapshot)
    }
    fun unobserve(observer:(EqRouteSnapshot)->Unit) {
        observers-=observer
        if(observers.isEmpty())runCatching{audio.unregisterAudioDeviceCallback(callback)}
    }
    fun refresh(force:Boolean=false) {
        val now=SystemClock.elapsedRealtime()
        if(!force && now-lastRefresh<1000)return
        lastRefresh=now
        val connected=runCatching{audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull(::route).distinctBy{it.key}}.getOrDefault(emptyList())
        val automatic=if(Build.VERSION.SDK_INT>=33)runCatching{
            val attributes=android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_UNKNOWN).build()
            val devices=audio.getAudioDevicesForAttributes(attributes)
            if(devices.size==1)route(devices.single()) else null
        }.getOrNull() else null
        val next=EqRouteSnapshot(automatic, (connected+listOfNotNull(automatic)).distinctBy{it.key})
        if(next!=snapshot){snapshot=next;observers.toList().forEach{it(next)}}
    }
    companion object {
        @Volatile private var instance:DeviceEqMonitor?=null
        fun get(context:Context)=instance ?: synchronized(this){instance ?: DeviceEqMonitor(context).also{instance=it}}
    }
}
