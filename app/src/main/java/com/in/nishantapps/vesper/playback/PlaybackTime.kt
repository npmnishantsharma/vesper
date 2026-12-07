package `in`.nishantapps.vesper.playback



internal fun time(ms:Long):String {
    val s=ms.coerceAtLeast(0)/1000
    return "${s/60}:${(s%60).toString().padStart(2,'0')}"
}
