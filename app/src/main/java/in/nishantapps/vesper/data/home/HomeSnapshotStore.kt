package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.home.*

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Bounded, device-only catalog snapshots. No cookies, stream URLs or continuation tokens. */
internal class HomeSnapshotStore(directory: File, private val currentScope: () -> String) {
    private val home = AtomicFile(File(directory, "home_feed_v1.json"))
    private val explore = AtomicFile(File(directory, "home_explore_v1.json"))

    @Synchronized fun readHome(scope: String): YouTubePage =
        read(home, scope)?.let(HomeSnapshotCodec::decodeHome) ?: YouTubePage(emptyList())

    @Synchronized fun readExplore(scope: String): YouTubeExplorePage? =
        read(explore, scope)?.let(HomeSnapshotCodec::decodeExplore)

    @Synchronized fun saveHome(scope: String, page: YouTubePage) {
        if (page.records.isNotEmpty() || page.sections.isNotEmpty()) write(home, scope, HomeSnapshotCodec.encodeHome(page))
    }

    @Synchronized fun saveExplore(scope: String, page: YouTubeExplorePage) {
        if (page.newReleaseAlbums.isNotEmpty() || page.moodsAndGenres.isNotEmpty())
            write(explore, scope, HomeSnapshotCodec.encodeExplore(page))
    }

    @Synchronized fun clear() { home.delete(); explore.delete() }

    private fun read(file: AtomicFile, scope: String): JSONObject? = runCatching {
        if (scope != currentScope() || !file.baseFile.exists() || file.baseFile.length() > MAX_BYTES) return null
        val doc = JSONObject(file.readFully().toString(Charsets.UTF_8))
        if (doc.optString("scope") != scope || doc.optInt("schema") != 1 ||
            System.currentTimeMillis() - doc.optLong("savedAt") !in 0L..RETAIN_MS) return null
        doc.optJSONObject("payload")
    }.getOrNull()

    private fun write(file: AtomicFile, scope: String, payload: JSONObject) {
        if (scope != currentScope()) return
        val bytes = JSONObject().put("schema", 1).put("scope", scope)
            .put("savedAt", System.currentTimeMillis()).put("payload", payload)
            .toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return
        runCatching {
            val out = file.startWrite()
            try {
                out.write(bytes)
                if (scope == currentScope()) file.finishWrite(out) else file.failWrite(out)
            } catch (e: Exception) { file.failWrite(out); throw e }
        }
    }

    private companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        const val RETAIN_MS = 30 * 24 * 60 * 60 * 1000L
    }
}

internal object HomeSnapshotCodec {
    private const val MAX_RECORDS = 160
    private const val HOME_RECORDS = 4000
    private const val HOME_SECTIONS = 300
    private const val HOME_SHELF_RECORDS = 400
    private fun JSONObject.text(key: String, max: Int = 512): String? =
        optString(key).takeIf { it.isNotBlank() && it.length <= max }
    private fun safeArtwork(value: String?): String? = normalizedArtworkUrl(value)

    fun encodeRecords(records: List<Record>, limit: Int = MAX_RECORDS): JSONArray = JSONArray().apply {
        records.asSequence().filter { it.source == Source.YOUTUBE && it.remoteKind != null && !it.isDemo }
            .distinctBy { it.id }.take(limit).forEach { record ->
                put(JSONObject().put("id", record.id).put("title", record.title)
                    .put("artist", record.artist).put("genre", record.genre)
                    .put("kind", record.remoteKind!!.name).put("remoteId", record.remoteId)
                    .put("art", safeArtwork(record.artUri)).put("params", record.remoteParams)
                    .put("destinations",record.tracks.firstOrNull()?.destinations?.encode())
                    .put("seconds", record.tracks.firstOrNull()?.seconds ?: 0))
            }
    }

    fun decodeRecords(array: JSONArray?, limit: Int = MAX_RECORDS): List<Record> =
        (0 until minOf(array?.length() ?: 0, limit)).mapNotNull { i ->
            val obj = array?.optJSONObject(i) ?: return@mapNotNull null
            val id = obj.text("id") ?: return@mapNotNull null
            val title = obj.text("title") ?: return@mapNotNull null
            val kind = runCatching { YouTubeKind.valueOf(obj.optString("kind")) }.getOrNull() ?: return@mapNotNull null
            val remoteId = obj.text("remoteId") ?: return@mapNotNull null
            if (kind == YouTubeKind.SONG && !remoteId.matches(Regex("[A-Za-z0-9_-]{11}"))) return@mapNotNull null
            val tracks = if (kind == YouTubeKind.SONG) listOf(Track(title, obj.optInt("seconds").coerceAtLeast(0),
                "https://music.youtube.com/watch?v=$remoteId", "yt-track-$remoteId",destinations=SongDestinations.decode(obj.optJSONObject("destinations")))) else emptyList()
            Record(id, title, obj.text("artist") ?: "", Source.YOUTUBE, obj.text("genre") ?: "",
                artUri = safeArtwork(obj.text("art", 4096)), tracks = tracks, remoteKind = kind,
                remoteId = remoteId, remoteParams = obj.text("params", 4096))
        }.distinctBy { it.id }

    fun encodeHome(page: YouTubePage): JSONObject {
        // Store records once and refer to them by index from each shelf.
        val dictionary = JSONArray()
        val indices = linkedMapOf<String,Int>()
        var budget = 0
        fun index(record: Record): Int? {
            indices[record.id]?.let { return it }
            if (indices.size >= HOME_RECORDS) return null
            val obj = encodeRecords(listOf(record),1).optJSONObject(0) ?: return null
            val bytes = obj.toString().toByteArray(Charsets.UTF_8).size + 8
            if (budget + bytes > 3_500_000) return null
            budget += bytes
            return dictionary.length().also { indices[record.id]=it; dictionary.put(obj) }
        }
        val sections=JSONArray()
        for (section in page.sections.take(HOME_SECTIONS)) {
            val refs=JSONArray()
            section.records.take(HOME_SHELF_RECORDS).forEach { index(it)?.let(refs::put) }
            val obj=JSONObject().put("title",section.title).put("subtitle",section.subtitle)
                .put("layout",section.layout.name).put("refs",refs)
                .put("moreId",section.more?.browseId).put("moreParams",section.more?.params)
                .put("destinations",encodeExplore(YouTubeExplorePage(emptyList(),section.destinations)).optJSONArray("moods"))
            val bytes=obj.toString().toByteArray(Charsets.UTF_8).size + 8
            if(budget+bytes>3_900_000) break
            budget+=bytes
            sections.put(obj)
        }
        val top=JSONArray()
        page.records.take(HOME_RECORDS).forEach { index(it)?.let(top::put) }
        return JSONObject().put("catalog",dictionary).put("recordRefs",top).put("sections",sections)
    }

    fun decodeHome(doc: JSONObject): YouTubePage {
        val dictionary = doc.optJSONArray("catalog")
        // Preserve the original dictionary indices even if an individual record is invalid.
        val catalog = (0 until minOf(dictionary?.length() ?: 0, HOME_RECORDS)).map { i ->
            dictionary?.optJSONObject(i)?.let { decodeRecords(JSONArray().put(it),1).firstOrNull() }
        }
        fun refs(array: JSONArray?,limit: Int): List<Record> =
            (0 until minOf(array?.length() ?: 0,limit)).mapNotNull { i ->
                catalog.getOrNull(array?.optInt(i,-1) ?: -1)
            }.distinctBy { it.id }
        val sections = doc.optJSONArray("sections")
        val restored = (0 until minOf(sections?.length() ?: 0, HOME_SECTIONS)).mapNotNull { i ->
            val item = sections?.optJSONObject(i) ?: return@mapNotNull null
            val title = item.text("title") ?: return@mapNotNull null
            val records = if(dictionary != null) refs(item.optJSONArray("refs"),HOME_SHELF_RECORDS)
                else decodeRecords(item.optJSONArray("records"),HOME_SHELF_RECORDS)
            val destinations = decodeExplore(JSONObject().put("moods", item.optJSONArray("destinations"))).moodsAndGenres
            if (records.isEmpty() && destinations.isEmpty()) return@mapNotNull null
            YouTubeSection(title, records, item.text("moreId")?.let { YouTubeEndpoint(it, item.text("moreParams", 4096)) },
                item.text("subtitle") ?: "", runCatching { HomeLayout.valueOf(item.optString("layout")) }.getOrDefault(HomeLayout.AUTO), destinations)
        }
        val top=if(dictionary != null) refs(doc.optJSONArray("recordRefs"),HOME_RECORDS)
            else decodeRecords(doc.optJSONArray("records"),HOME_RECORDS)
        return YouTubePage((top + restored.flatMap { it.records }).distinctBy { it.id },
            sections = restored)
    }

    fun encodeExplore(page: YouTubeExplorePage): JSONObject = JSONObject()
        .put("releases", encodeRecords(page.newReleaseAlbums))
        .put("moods", JSONArray().apply {
            page.moodsAndGenres.take(80).forEach {
                put(JSONObject().put("title", it.title).put("id", it.endpoint.browseId)
                    .put("params", it.endpoint.params).put("art", safeArtwork(it.artUri)))
            }
        })

    fun decodeExplore(doc: JSONObject): YouTubeExplorePage {
        val moods = doc.optJSONArray("moods")
        return YouTubeExplorePage(decodeRecords(doc.optJSONArray("releases")),
            (0 until minOf(moods?.length() ?: 0, 80)).mapNotNull { i ->
                val item = moods?.optJSONObject(i) ?: return@mapNotNull null
                val title = item.text("title") ?: return@mapNotNull null
                val id = item.text("id") ?: return@mapNotNull null
                YouTubeMoodGenre(title, YouTubeEndpoint(id, item.text("params", 4096)),
                    safeArtwork(item.text("art", 4096)))
            })
    }
}
