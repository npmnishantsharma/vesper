package `in`.nishantapps.vesper.ui.player

/** The original vinyl design remains the default for existing installations. */
internal enum class PlayerLayout(val label:String,val description:String) {
    VINYL("Vinyl","Spinning record with a circular seek wheel"),
    CLASSIC("Classic","Square cover artwork and a linear seek bar"),
    IMMERSIVE("Immersive","Soft full-screen cover background with a focused current lyric")
    ;
    companion object {
        fun decode(saved:String?):PlayerLayout=entries.firstOrNull{it.name==saved} ?: VINYL
    }
}
