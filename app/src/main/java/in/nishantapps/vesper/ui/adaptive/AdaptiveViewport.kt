package `in`.nishantapps.vesper.ui.adaptive

/** A window, not a device model, selects the layout. Device inputs take priority. */
internal enum class VesperViewport { COMPACT, STANDARD, EXPANDED, SHORT_WIDE, WATCH, TELEVISION }

internal fun vesperViewport(widthDp: Float, heightDp: Float, watch: Boolean = false,
    television: Boolean = false): VesperViewport = when {
    watch -> VesperViewport.WATCH
    television -> VesperViewport.TELEVISION
    widthDp >= 600f && heightDp < 520f -> VesperViewport.SHORT_WIDE
    widthDp < 320f || heightDp < 520f -> VesperViewport.COMPACT
    widthDp >= 840f -> VesperViewport.EXPANDED
    else -> VesperViewport.STANDARD
}

/** Rounded displays need a safe inset without penalizing rectangular watches. */
internal fun adaptiveHorizontalInset(widthDp: Float, round: Boolean, television: Boolean): Float =
    when {
        television -> (widthDp * .045f).coerceIn(16f, 48f)
        round -> (widthDp * .11f).coerceIn(8f, 28f)
        else -> (widthDp * .04f).coerceIn(8f, 24f)
    }

/** The full app responds to available space rather than replacing its routes. */
internal data class FullRoomPane(
    val twoPane:Boolean=false,
    val compact:Boolean=false,
    val short:Boolean=false,
    val verySmall:Boolean=false,
    val remoteInput:Boolean=false
)
internal fun fullRoomPane(widthDp:Float,heightDp:Float,watch:Boolean=false,
    television:Boolean=false,round:Boolean=false):FullRoomPane {
    val usable=widthDp-if(television)2*adaptiveHorizontalInset(widthDp,false,true) else 0f
    val twoPane=!watch && usable>=840f && heightDp>=520f
    val mainWidth=if(twoPane)usable*1.35f/2.35f else usable
    return FullRoomPane(twoPane,mainWidth<340f || watch, heightDp<560f || watch,
        watch || widthDp<280f || heightDp<280f,television)
}
/** Only extreme viewports need a compatibility density adjustment. */
internal fun compatibilityDensityScale(widthDp:Float):Float =
    (widthDp/280f).coerceIn(.55f,1f)
