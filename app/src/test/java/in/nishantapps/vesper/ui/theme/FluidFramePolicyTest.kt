package `in`.nishantapps.vesper.ui.theme

import org.junit.Assert.*
import org.junit.Test

class FluidFramePolicyTest {
    @Test fun emptyOrPausedStableFieldsDoNotRender() {
        assertFalse(shouldRenderFluid(false,true,false,false,true))
        assertFalse(shouldRenderFluid(true,false,false,false,false))
        assertFalse(shouldRenderFluid(true,false,false,true,true))
    }
    @Test fun paletteChangesAndTransitionsStillRender() {
        assertTrue(shouldRenderFluid(true,true,false,true,false))
        assertTrue(shouldRenderFluid(true,false,true,false,false))
        assertTrue(shouldRenderFluid(true,false,false,false,true))
    }
    @Test fun gestureFramesArePacedMoreSlowly() {
        assertEquals(40L,fluidFrameIntervalMs(false,true))
        assertEquals(50L,fluidFrameIntervalMs(false,false))
        assertEquals(100L,fluidFrameIntervalMs(true,true))
    }
    @Test fun originalGlassModeRemainsSelectable() {
        assertFalse(BackgroundPreferences.decode(null).fullRefraction)
        val original=BackgroundPreferences(fullRefraction=true)
        assertEquals(original,BackgroundPreferences.decode(original.encode()))
    }
}
