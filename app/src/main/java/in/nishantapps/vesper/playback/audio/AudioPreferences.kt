package `in`.nishantapps.vesper.playback.audio

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import com.metrolist.innertubex.extraction.AudioQuality

internal enum class QualityPreference(val label:String) { AUTO("Automatic"), LOW("Data saver"), HIGH("High") }
internal enum class EqPreset(val label:String,val bands:List<Int>) {
    FLAT("Flat",listOf(0,0,0,0,0)),
    WARM("Warm",listOf(3,2,0,-1,-2)),
    VOCALS("Vocals",listOf(-3,-1,3,2,-1)),
    CLEAR("Clear",listOf(-2,-1,0,2,3)),
    BALANCED("Balanced",listOf(2,0,-1,0,2)),
    CUSTOM("Custom",listOf(0,0,0,0,0))
}
internal data class AudioPreferences(
    val quality:QualityPreference=QualityPreference.HIGH,
    val equalizer:Boolean=false,val preset:EqPreset=EqPreset.FLAT,
    val bands:List<Int> = EqPreset.FLAT.bands,
    val normalization:Boolean=false,val skipSilence:Boolean=false,
    val balance:Int=0,
    /** Seconds of overlap between tracks; 0 uses native Media3 playlist transitions. */
    val crossfadeSeconds:Int=0,
    val adaptiveCrossfade:Boolean=false,
    val levelingTarget:LevelingTarget=LevelingTarget.BALANCED
) {
    companion object {
        fun read(prefs:SharedPreferences):AudioPreferences {
            val preset=runCatching{EqPreset.valueOf(prefs.getString("eq_preset","FLAT")!!)}.getOrDefault(EqPreset.FLAT)
            val bands=prefs.getString("eq_bands",null)?.split(',')?.mapNotNull{it.toIntOrNull()?.coerceIn(-6,6)}
                ?.takeIf{it.size==5} ?: preset.bands
            return AudioPreferences(runCatching{QualityPreference.valueOf(prefs.getString("quality","HIGH")!!)}.getOrDefault(QualityPreference.HIGH),
                prefs.getBoolean("eq_enabled",false),preset,bands,prefs.getBoolean("normalize",false),prefs.getBoolean("skip_silence",false),
                prefs.getInt("stereo_balance",0).coerceIn(-100,100),
                prefs.getInt("crossfade_seconds",0).coerceIn(0,MAX_CROSSFADE_SECONDS),prefs.getBoolean("adaptive_crossfade",false),
                runCatching{LevelingTarget.valueOf(prefs.getString("leveling_target","BALANCED")!!)}.getOrDefault(LevelingTarget.BALANCED))
        }
    }
    fun save(prefs:SharedPreferences) {
        prefs.edit().putString("quality",quality.name).putBoolean("eq_enabled",equalizer)
            .putString("eq_preset",preset.name).putString("eq_bands",bands.joinToString(","))
            .putBoolean("normalize",normalization).putBoolean("skip_silence",skipSilence)
            .putInt("stereo_balance",balance.coerceIn(-100,100))
            .putInt("crossfade_seconds",crossfadeSeconds.coerceIn(0,MAX_CROSSFADE_SECONDS))
            .putBoolean("adaptive_crossfade",adaptiveCrossfade)
            .putString("leveling_target",levelingTarget.name)
            .apply()
    }
}
internal fun audioPreferences(context:Context)=context.getSharedPreferences("audio_preferences",Context.MODE_PRIVATE)
internal fun resolvedQuality(context:Context):AudioQuality {
    val preference=AudioPreferences.read(audioPreferences(context)).quality
    return when(preference) {
        QualityPreference.HIGH->AudioQuality.HIGH
        QualityPreference.LOW->AudioQuality.LOW
        QualityPreference.AUTO->if(runCatching {
            (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
        }.getOrDefault(true))AudioQuality.LOW else AudioQuality.HIGH
    }
}
