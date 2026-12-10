package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow

internal object QualityCatalogCodec {
    private fun tierJson(tier:QualityTier)=JSONObject().put("q",tier.quality.name).put("k",tier.kbps).put("c",tier.codec).put("sr",tier.sampleRateHz).put("ch",tier.channelCount).put("bytes",tier.contentBytes).put("mime",tier.mimeType)

    fun encode(entries:Map<String,TrackQualityProfile>):String=JSONObject().put("v",1).put("items",
        JSONArray().apply {
            entries.entries.take(MAX_ENTRIES).forEach { (key,profile) ->
                put(JSONObject().put("key",key.take(160)).put("verified",profile.verified)
                    .put("at",profile.updatedAt).put("b",JSONArray(profile.bitrates.take(4)))
                    .put("t",JSONArray().apply { profile.tiers.take(3).forEach{put(tierJson(it))} }))
            }
        }).toString()

    fun decode(raw:String?):Map<String,TrackQualityProfile> = runCatching {
        if(raw==null || raw.length>512*1024)return emptyMap()
        val doc=JSONObject(raw)
        if(doc.optInt("v",1)!=1)return emptyMap()
        val items=doc.optJSONArray("items") ?: return emptyMap()
        val result=LinkedHashMap<String,TrackQualityProfile>()
        (0 until minOf(items.length(),MAX_ENTRIES)).forEach { i ->
            val o=items.optJSONObject(i) ?: return@forEach
            val key=o.optString("key").takeIf{it.isBlank().not()} ?: return@forEach
            val tiers=o.optJSONArray("t")?.let { array ->
                (0 until minOf(array.length(),3)).mapNotNull { index ->
                    val tier=array.optJSONObject(index) ?: return@mapNotNull null
                    val quality=DownloadQuality.entries.firstOrNull{it.name==tier.optString("q")} ?: return@mapNotNull null
                    val kbps=tier.optInt("k",0)
                    if(kbps !in 8..MAX_QUALITY_KBPS)return@mapNotNull null
                    QualityTier(quality,kbps,tier.optString("c").take(40),
                        tier.optInt("sr").takeIf{it in 8000..768000},
                        tier.optInt("ch").takeIf{it in 1..32},
                        tier.optLong("bytes").takeIf{it>0},
                        tier.optString("mime").take(80))
                }
            }.orEmpty()
            if(tiers.isEmpty())return@forEach
            val bitrates=o.optJSONArray("b")?.let { array ->
                (0 until minOf(array.length(),4)).mapNotNull{array.optInt(it,0).takeIf{k->k in 8..MAX_QUALITY_KBPS}}
            }.orEmpty().sorted()
            result[key]=TrackQualityProfile(tiers,bitrates,o.optBoolean("verified",true),
                o.optLong("at",0).coerceAtLeast(0))
        }
        result
    }.getOrDefault(emptyMap())

    const val MAX_ENTRIES=800
}

/**
 * Remembers the real audio formats every track was resolved with, so album and playlist rows
 * can show the qualities that are actually available instead of a guess. Bounded and
 * process-cached; only bitrate/codec data is stored, never media URLs.
 */
internal object QualityCatalog {
    private val entries=LinkedHashMap<String,TrackQualityProfile>()
    private var prefs:android.content.SharedPreferences?=null
    private var loaded=false
    val revision=MutableStateFlow(0L)

    @Synchronized fun init(context:Context) {
        if(loaded)return
        loaded=true
        prefs=context.getSharedPreferences("download_qualities",Context.MODE_PRIVATE)
        val saved=QualityCatalogCodec.decode(runCatching{prefs?.getString("catalog",null)}.getOrNull())
        entries.clear()
        entries.putAll(saved)
        revision.value++
    }

    @Synchronized fun profile(key:String?):TrackQualityProfile?=key?.let{entries[it]?.takeIf{p->p.tiers.isNotEmpty()}}

    @Synchronized fun record(key:String?,formats:List<AudioFormatInfo>) {
        val profile=qualityProfile(formats,System.currentTimeMillis()) ?: return
        put(key,profile)
    }

    @Synchronized fun recordProfile(key:String,profile:TrackQualityProfile){if(profile.verified && profile.tiers.isNotEmpty())put(key,profile)}

    @Synchronized fun recordSingle(key:String?,kbps:Int,mimeType:String?,now:Long=System.currentTimeMillis()) {
        if(kbps !in 8..MAX_QUALITY_KBPS)return
        if(key?.startsWith("yt:")==true && (entries[key]?.tiers?.size ?: 0)>1)return
        val codec=codecLabel(mimeType.orEmpty())
        val quality=DownloadQuality.nearest(kbps)
        put(key,TrackQualityProfile(listOf(QualityTier(quality,kbps,codec)),listOf(kbps),true,now))
    }

    @Synchronized fun forget(key:String?) {
        if(key==null)return
        if(entries.remove(key)!=null){persist();revision.value++}
    }

    fun snapshot():Map<String,TrackQualityProfile> = synchronized(this) { LinkedHashMap(entries) }

    private fun put(key:String?,profile:TrackQualityProfile) {
        val clean=key?.trim()?.takeIf{it.isNotBlank()}?.take(160) ?: return
        val previous=entries[clean]
        if(previous!=null && previous.matches(profile) &&
            profile.updatedAt-previous.updatedAt in 0 until QUALITY_CACHE_TTL_MS)return
        entries.remove(clean)
        entries[clean]=profile
        while(entries.size>QualityCatalogCodec.MAX_ENTRIES) {
            val oldest=entries.entries.minByOrNull{it.value.updatedAt}?.key ?: break
            entries.remove(oldest)
        }
        persist()
        revision.value++
    }

    private fun persist() {
        val store=prefs ?: return
        runCatching {
            store.edit().putString("catalog",QualityCatalogCodec.encode(LinkedHashMap(entries))).apply()
        }
    }
}
