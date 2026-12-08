package `in`.nishantapps.vesper.widget

import org.junit.Assert.*
import org.junit.Test

class WidgetProgressTest {
    @Test fun boundsAndUnknownDuration() {
        assertEquals(0,widgetProgress(1000,0))
        assertEquals(0,widgetProgress(1000,-1))
        assertEquals(0,widgetProgress(-1,1000))
        assertEquals(100,widgetProgress(1500,1000))
    }
    @Test fun percentageUsesLongDurations() {
        assertEquals(42,widgetProgress(4200,10000))
        assertEquals(50,widgetProgress(Long.MAX_VALUE/2,Long.MAX_VALUE))
    }
}
