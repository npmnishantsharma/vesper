package `in`.nishantapps.vesper.ui.navigation

internal enum class MiniPlayerStyle(val label:String,val description:String,val height:Int,val radius:Int,val margin:Int) {
    CAPSULE("Floating capsule","Original glass player with play and next",64,32,18),
    COMPACT("Compact bar","Smaller player with artwork and play / pause",52,18,12),
    ARTWORK("Artwork card","Larger cover, full transport controls and progress",100,26,18);

    val albumClearance get()=height+14
    companion object {
        fun decode(saved:String?):MiniPlayerStyle=entries.firstOrNull{it.name==saved} ?: CAPSULE
    }
}
