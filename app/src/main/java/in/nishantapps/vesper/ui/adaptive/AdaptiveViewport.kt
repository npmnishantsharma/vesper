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
