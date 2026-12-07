package `in`.nishantapps.vesper.ui.home



import org.junit.Assert.*
import org.junit.Test

class HomeStartupTest {
    @Test fun neverDisplaysPartialLocalHomeWhileReadingCache() {
        assertTrue(showHomeSkeleton(false,false,false))
        assertTrue(showHomeSkeleton(false,true,false))
    }
    @Test fun cachedFeedWinsImmediatelyWhileNetworkRefreshRuns() {
        assertFalse(showHomeSkeleton(true,true,false))
        assertFalse(showHomeSkeleton(true,true,true))
    }
    @Test fun firstLaunchUsesSkeletonUntilInitialRequestsFinish() {
        assertTrue(showHomeSkeleton(true,false,false))
        assertFalse(showHomeSkeleton(true,false,true))
    }
}
