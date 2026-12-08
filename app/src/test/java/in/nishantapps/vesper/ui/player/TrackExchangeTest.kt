package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import org.junit.Test

class TrackExchangeTest {
    @Test fun discReturnsToCenter() {
        val motion=discMotion(0f,300f,300f,true)
        assertEquals(0f,motion.x,0f)
        assertEquals(0f,motion.y,0f)
        assertEquals(0f,motion.rotation,0f)
    }
    @Test fun vinylRollsDownwardInBothDirections() {
        val left=discMotion(-1f,300f,300f,true)
        val right=discMotion(1f,300f,300f,true)
        assertEquals(-left.x,right.x,.001f)
        assertEquals(left.y,right.y,.001f)
        assertEquals(-left.rotation,right.rotation,.001f)
        assertTrue(right.y>0f)
        assertTrue(left.rotation<0f)
        assertTrue(right.rotation>0f)
        assertTrue(discMotion(.5f,300f,300f,true).y<right.y)
    }
    @Test fun classicSlidesWithoutRotation() {
        val motion=discMotion(1f,300f,300f,false)
        assertTrue(motion.x>300f)
        assertEquals(0f,motion.y,0f)
        assertEquals(0f,motion.rotation,0f)
    }
}
