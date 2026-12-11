package `in`.nishantapps.vesper.ui.theme

/** Reduce competing work during touch and keep palette transitions responsive. */
internal fun fluidFrameIntervalMs(interacting:Boolean,playing:Boolean):Long =
    if(interacting)100L else if(playing)40L else 50L

internal fun shouldRenderFluid(hasField:Boolean,changed:Boolean,transitioning:Boolean,
    reduced:Boolean,playing:Boolean):Boolean =
    hasField && (changed || transitioning || (!reduced && playing))
