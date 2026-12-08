package `in`.nishantapps.vesper.ui.onboarding

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class OnboardingTest {
    @Test fun newUsersGetAllContextualTours() {
        val fresh=TourProgress.decode(null)
        assertTrue(TourGroup.entries.all(fresh::canShow))
        assertEquals(3,tourSteps(TourGroup.HOME).size)
        assertEquals(1,tourSteps(TourGroup.MINI).size)
        assertEquals(3,tourSteps(TourGroup.PLAYER).size)
    }
    @Test fun completedHomeDoesNotSuppressPlayerTips() {
        val saved=TourProgress().finish(TourGroup.HOME)
        val restored=TourProgress.decode(saved.encode())
        assertEquals(saved,restored)
        assertFalse(restored.canShow(TourGroup.HOME))
        assertTrue(restored.canShow(TourGroup.MINI))
        assertTrue(restored.canShow(TourGroup.PLAYER))
    }
    @Test fun skipPersistsAcrossAllGroups() {
        val skipped=TourProgress().finish(TourGroup.HOME).skip()
        val restored=TourProgress.decode(skipped.encode())
        assertEquals(skipped,restored)
        assertTrue(TourGroup.entries.none(restored::canShow))
    }
    @Test fun unknownFlagsDoNotPreventTour() {
        assertEquals(TourProgress(),TourProgress.decode("old_invalid_flag"))
    }
    @Test fun cardUsesSpaceAboveBottomNavigation() {
        assertEquals(562f,tourCardY(Rect(150f,780f,220f,836f),20f,850f,200f,18f),.001f)
    }
    @Test fun cardUsesSpaceBelowHeader() {
        assertEquals(98f,tourCardY(Rect(10f,30f,60f,80f),20f,850f,200f,18f),.001f)
    }
    @Test fun cardStaysInSafeAreaOnSmallScreen() {
        val y=tourCardY(Rect(100f,120f,150f,170f),12f,300f,280f,18f)
        assertTrue(y>=12f)
        assertTrue(y+280f<=300f)
    }
}
