package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random
import kotlin.math.pow
import java.time.temporal.ChronoUnit

internal enum class MixKind(val label:String,val description:String) {
    DAILY("Daily mix","Familiar songs and fresh picks from your library and available catalog."),
    REPEAT("On repeat","Your most-listened tracks, weighted toward recent listening."),
    DISCOVER("Explore your taste","Less-played songs from artists you listen to or save."),
    REDISCOVER("Rediscover","Songs you used to listen to that haven't been played recently."),
    FAVORITES("Favorite rotation","A daily selection of your saved music.")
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
                val track=t.withQueueOrigin(r).copy(artist=t.artist?.takeIf{it.isNotBlank()} ?: r.artist,artUri=t.artUri ?: r.artUri)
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
    val totals=recent.groupBy{it.track.id}.mapValues{it.value.sumOf{r->r.ms.coerceAtLeast(0)}}
    val lastPlayed=recent.filter{it.ms>0}.groupBy{it.track.id}.mapValues{(_,v)->v.maxOf{it.day}}
    fun weighted(row:InsightDelta):Double {
        val age=ChronoUnit.DAYS.between(row.day,today).coerceAtLeast(0)
        return row.ms.coerceAtLeast(0)*0.5.pow(age/30.0)
    }
    val trackScores=recent.groupBy{it.track.id}.mapValues{(_,v)->v.sumOf(::weighted)}
    val artistTotals=recent.filter{it.track.artist.isNotBlank()}.groupBy{it.track.artist.artistKey()}
        .mapValues{(_,v)->v.sumOf(::weighted)}
    fun artist(t:Track)=t.artist.orEmpty().artistKey()
    val savedArtists=candidates.values.filter{it.id in saved}.map{artist(it)}.filter{it.isNotBlank()}.toSet()
    val fav=candidates.values.filter{(totals[it.id]?:0)>0}
        .sortedWith(compareByDescending<Track>{trackScores[it.id]?:0.0}.thenBy{it.id})
    val seed=today.toEpochDay()
    val rotation=candidates.values.sortedBy{it.id}.shuffled(Random(seed))
    // Stable randomized tie breaks per day; recent listening counts more than old plays.
    val rotationRank=rotation.mapIndexed{i,t->t.id to i}.toMap()
    val discover=rotation.filter{t->
        (totals[t.id]?:0L)<10000L && t.id !in saved && artist(t).isNotBlank() &&
            ((artistTotals[artist(t)]?:0.0)>0 || artist(t) in savedArtists)
    }.sortedWith(compareByDescending<Track>{artistTotals[artist(it)]?:0.0}
        .thenBy{rotationRank[it.id]?:Int.MAX_VALUE}).take(60)
    val familiar=(fav+rotation.filter{it.id in saved}).distinctBy{it.id}.take(60)
    val varied=rotation.filter{(totals[it.id]?:0L)<10000L && it.id !in saved}
    val fresh=(discover+varied).distinctBy{it.id}
    val old=fav.filter{t->lastPlayed[t.id]?.isBefore(today.minusDays(13))==true}
        .sortedWith(compareBy<Track>{lastPlayed[it.id]}.thenByDescending{totals[it.id]?:0})
    val daily=mutableListOf<Track>()
    val used=mutableSetOf<String>()
    val artists=mutableMapOf<String,Int>()
    fun pick(pool:List<Track>,allowRepeat:Boolean=false):Track? {
        val available=pool.filter{it.id !in used}
        val last= daily.lastOrNull()?.let(::artist)
        val diverse=if(allowRepeat)available else available.filter{artist(it).isBlank() || artist(it)!=last}
        return diverse.minByOrNull{(artists[artist(it)]?:0).coerceAtMost(4)}
    }
    repeat(minOf(30,rotation.size)) { i ->
        val primary=when(i%5){0,3->familiar;1,4->fresh;else->old}
        val alternate=if(primary===familiar)fresh else familiar
        val t=pick(primary) ?: pick(alternate) ?: pick(rotation) ?: pick(primary,true) ?: pick(alternate,true) ?: pick(rotation,true) ?: return@repeat
        daily+=t;used+=t.id
        val a=artist(t);if(a.isNotBlank())artists[a]=(artists[a]?:0)+1
    }
    fun diversify(pool:List<Track>,limit:Int):List<Track> {
        val remaining=pool.distinctBy{it.id}.toMutableList()
        val out=mutableListOf<Track>()
        while(out.size<limit && remaining.isNotEmpty()) {
            val last=out.lastOrNull()?.let(::artist)
            val next=remaining.firstOrNull{artist(it).isBlank() || artist(it)!=last} ?: remaining.first()
            out+=next;remaining.remove(next)
        }
        return out
    }
    return listOf(PersonalMix(MixKind.DAILY,daily),PersonalMix(MixKind.REPEAT,fav.take(30)),
        PersonalMix(MixKind.DISCOVER,diversify(discover,25)),PersonalMix(MixKind.REDISCOVER,diversify(old,25)),
        PersonalMix(MixKind.FAVORITES,diversify(rotation.filter{it.id in saved},30)))
}
