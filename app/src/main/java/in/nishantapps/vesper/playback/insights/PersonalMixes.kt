package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random

internal enum class MixKind(val label:String,val description:String) {
    DAILY("Daily mix","Familiar songs and fresh picks from your library and available catalog."),
    REPEAT("On repeat","Tracks you have spent the most time listening to."),
    DISCOVER("Explore your taste","Less-played songs from artists you listen to or save.")
}
internal data class PersonalMix(val kind:MixKind,val tracks:List<Track>) {
    fun record(day:LocalDate)=Record("vesper-mix-${kind.name.lowercase(Locale.ROOT)}-$day",kind.label,
        "Made for you",Source.LOCAL,"Mix",artUri=tracks.firstNotNullOfOrNull{it.artUri},tracks=tracks)
}
private fun String.artistKey()=trim().lowercase(Locale.ROOT)
private fun Track.validMusicId()=if(isRemoteTrack)id.removePrefix("yt-track-").matches(Regex("[A-Za-z0-9_-]{11}"))
    else id.startsWith("local-") && (uri.startsWith("content://") || uri.startsWith("file://"))

/** No provider calls, private listening data upload or invented recommendations.
 * Historical online IDs are playable catalog references; missing local files
 * are never reconstructed from statistics. */
internal fun personalMixes(catalog:List<Record>,liked:Set<String>,rows:List<InsightDelta>,today:LocalDate):List<PersonalMix> {
    val candidates=linkedMapOf<String,Track>()
    val saved=mutableSetOf<String>()
    catalog.filterNot { it.isDemo }.forEach { r ->
        r.tracks.forEach { t ->
            if(t.validMusicId()) {
                val track=t.withQueueOrigin(r)
                candidates.putIfAbsent(t.id,track)
                if(r.id in liked || t.id in liked || "yt-song-"+t.id.removePrefix("yt-track-") in liked)saved+=t.id
            }
        }
    }
    val recent=rows.filter{!it.day.isAfter(today) && !it.day.isBefore(today.minusDays(364))}
    recent.groupBy{it.track.id}.values.forEach { group ->
        val t=group.maxByOrNull{it.day}!!.track
        if(t.online && t.id.startsWith("yt-track-") && t.id.removePrefix("yt-track-").matches(Regex("[A-Za-z0-9_-]{11}"))) {
            val video=t.id.removePrefix("yt-track-")
            candidates.putIfAbsent(t.id,Track(t.title,0,"https://music.youtube.com/watch?v=$video",t.id,
                artist=t.artist,origin=QueueTrackOrigin("yt-song-$video",t.title,t.artist,null,YouTubeKind.SONG,video)))
        }
    }
    val totals=recent.groupBy{it.track.id}.mapValues{it.value.sumOf{r->r.ms}}
    val artistTotals=recent.filter{it.track.artist.isNotBlank()}.groupBy{it.track.artist.artistKey()}
        .mapValues{it.value.sumOf{r->r.ms}}
    val savedArtists=candidates.values.filter{it.id in saved}.mapNotNull{it.artist?.artistKey()?.takeIf(String::isNotBlank)}.toSet()
    val fav=candidates.values.filter{(totals[it.id]?:0)>0}
        .sortedWith(compareByDescending<Track>{totals[it.id]?:0}.thenBy{it.id})
    val seed=today.toEpochDay()
    val rotation=candidates.values.sortedBy{it.id}.shuffled(Random(seed))
    val discover=rotation.filter{t->
        val artist=t.artist.orEmpty().artistKey()
        (totals[t.id]?:0L)<10000L && t.id !in saved && artist.isNotBlank() &&
            ((artistTotals[artist]?:0L)>0 || artist in savedArtists)
    }.sortedByDescending{artistTotals[it.artist.orEmpty().artistKey()]?:0L}.take(25)
    val familiar=(fav.take(20)+rotation.filter{it.id in saved}).distinctBy{it.id}.take(20)
    val varied=rotation.filter{(totals[it.id]?:0L)<10000L}
    val daily=buildList {
        val fresh=(discover+varied).distinctBy{it.id}
        for(i in 0 until 30) {
            familiar.getOrNull(i)?.let{add(it)}
            fresh.getOrNull(i)?.let{add(it)}
        }
        addAll(rotation)
    }.distinctBy{it.id}.take(30)
    return listOf(PersonalMix(MixKind.DAILY,daily),PersonalMix(MixKind.REPEAT,fav.take(30)),
        PersonalMix(MixKind.DISCOVER,discover))
}
