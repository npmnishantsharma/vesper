package `in`.nishantapps.vesper.data.artwork

internal val artworkSizeBuckets=listOf(128,256,512,1024)
internal fun artworkSizeBucket(edge:Int):Int =
    artworkSizeBuckets.firstOrNull { it>=edge } ?: artworkSizeBuckets.last()
