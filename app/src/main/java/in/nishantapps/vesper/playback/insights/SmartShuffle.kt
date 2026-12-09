package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.playback.history.ListeningEntry
import java.time.LocalDate
import java.util.Locale
import kotlin.math.ln
import kotlin.random.Random

internal enum class ShuffleChoice(val label:String) {
    OFF("In order"), RANDOM("Shuffle"), SMART("Smart shuffle")
}

/** An ordering of the existing upcoming queue, not a recommendation service.
 * Preserve duplicate occurrences by using indices, never rebuild the current item.
 * History and favorites stay on device. Every input occurrence appears once. */
internal fun smartUpcomingOrder(
    tracks:List<Track>, current:Int, fallbackArtist:String, liked:Set<String>,
    history:List<ListeningEntry>, stats:List<InsightDelta>, today:LocalDate,
    random:Random=Random.Default
):List<Int> {
    if(current !in tracks.indices)return emptyList()
    val remaining=(current+1 until tracks.size).toMutableList()
    if(remaining.size<=1)return remaining
    val recent=history.take(15).flatMap{it.record.tracks}.map{it.id}.toSet()
    val validStats=stats.filter{!it.day.isBefore(today.minusDays(29)) && !it.day.isAfter(today)}
    val listened=validStats.groupBy{it.track.id}.mapValues{(_,v)->v.sumOf{it.ms.coerceAtLeast(0L)}}
    fun artist(t:Track)= (t.artist ?: t.origin?.artist ?: fallbackArtist).trim().lowercase(Locale.ROOT)
    fun familiar(t:Track)=t.id in liked || "yt-song-"+t.id.removePrefix("yt-track-") in liked ||
        (listened[t.id] ?: 0L)>=60_000
    fun weight(t:Track,wantFamiliar:Boolean):Double {
        val favorite=t.id in liked || "yt-song-"+t.id.removePrefix("yt-track-") in liked
        val affinity=if(favorite)1.3 else 1.0
        val recency=if(t.id in recent).28 else 1.0
        val exposure=1.0/(1.0+ln(1.0+(listened[t.id] ?: 0L)/180_000.0)*.25)
        return affinity*recency*exposure*(if(familiar(t)==wantFamiliar)2.0 else .75)
    }
    val result=mutableListOf<Int>()
    var lastId=tracks[current].id
    var lastArtist=artist(tracks[current])
    while(remaining.isNotEmpty()) {
        val differentSong=remaining.filter{tracks[it].id!=lastId}.ifEmpty{remaining}
        val differentArtist=differentSong.filter{artist(tracks[it])!=lastArtist || lastArtist.isBlank()}
            .ifEmpty{differentSong}
        val wantFamiliar=result.size%3==2
        val weights=differentArtist.map{weight(tracks[it],wantFamiliar)}
        var pick=random.nextDouble()*weights.sum()
        val index=differentArtist.zip(weights).firstOrNull{(_,w)->pick-=w;pick<0}?.first ?: differentArtist.last()
        result+=index;remaining.remove(index)
        lastId=tracks[index].id;lastArtist=artist(tracks[index])
    }
    return result
}

/** Convert desired occurrence order into stable Media3 move operations.
 * Each move targets the next upcoming position. Current and prior items are untouched. */
internal fun upcomingMoves(size:Int,current:Int,order:List<Int>):List<Pair<Int,Int>> {
    if(current !in 0 until size || order.size!=size-current-1 || order.toSet()!=(current+1 until size).toSet())
        return emptyList()
    val actual=(0 until size).toMutableList()
    return buildList {
        order.forEachIndexed { i,original ->
            val target=current+1+i
            val from=actual.indexOf(original)
            if(from!=target){add(from to target);actual.add(target,actual.removeAt(from))}
        }
    }
}
