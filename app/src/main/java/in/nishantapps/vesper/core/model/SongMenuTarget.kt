package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.data.catalog.YouTubeKind

internal data class SongMenuTarget(val record:Record,val track:Track) {
    val song:Record get() {
        val remote=track.isRemoteTrack
        val parent=record.forQueueTrack(track)
        val videoId=track.id.removePrefix("yt-track-")
        return Record(if(remote)"yt-song-$videoId" else track.id,track.title,track.artist ?: parent.artist,
            parent.source,"Song",art=parent.art,
            artUri=track.artUri ?: parent.artUri,
            tracks=listOf(track.copy(artist=track.artist ?: parent.artist,artUri=track.artUri ?: parent.artUri,destinations=track.destinationsIn(record))),
            colors=record.colors,remoteKind=if(remote)YouTubeKind.SONG else null,remoteId=if(remote)videoId else null)
    }
}
