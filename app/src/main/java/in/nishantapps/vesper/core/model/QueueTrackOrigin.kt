package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.data.catalog.YouTubeKind

/** Queue entries retain their own catalog origin even when played in another collection. */
data class QueueTrackOrigin(
    val id:String,val title:String,val artist:String,val artUri:String?,
    val kind:YouTubeKind?=null,val remoteId:String?=null,val params:String?=null
)

internal val Track.isRemoteTrack get()=id.startsWith("yt-track-")
internal val Record.hasRemoteTracks get()=tracks.any { it.isRemoteTrack }
internal val Record.isMixedQueue get()=hasRemoteTracks && tracks.any { !it.isRemoteTrack }

internal fun Track.queueOrigin(record:Record):QueueTrackOrigin {
    origin?.takeIf { (it.kind!=null)==isRemoteTrack }?.let { return it }
    if((record.remoteKind!=null)==isRemoteTrack) return QueueTrackOrigin(
        record.id,record.title,record.artist,record.artUri,record.remoteKind,record.remoteId,record.remoteParams)
    val video=id.removePrefix("yt-track-")
    return QueueTrackOrigin(if(isRemoteTrack)"yt-song-$video" else id,title,artist.orEmpty(),artUri,
        if(isRemoteTrack)YouTubeKind.SONG else null,if(isRemoteTrack)video else null)
}

internal fun Track.withQueueOrigin(record:Record):Track {
    val o=queueOrigin(record)
    return copy(artist=artist ?: o.artist,artUri=artUri ?: o.artUri,origin=o,destinations=destinationsIn(record))
}

internal fun Record.forQueueTrack(track:Track):Record {
    val o=track.queueOrigin(this)
    return Record(o.id,o.title,track.artist ?: o.artist,if(track.isRemoteTrack)Source.YOUTUBE else Source.LOCAL,
        genre,art=if(o.id==id && track.artUri==null && o.artUri==null)art else 0,
        artUri=track.artUri ?: o.artUri,tracks=listOf(track),colors=colors,
        remoteKind=o.kind,remoteId=o.remoteId,remoteParams=o.params)
}
