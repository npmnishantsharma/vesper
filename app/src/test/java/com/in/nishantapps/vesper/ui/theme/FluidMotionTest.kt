package `in`.nishantapps.vesper.ui.theme



import org.junit.Assert.*
import org.junit.Test

class FluidMotionTest {
    @Test fun startsNeutralAtAnyRestingAngleAndSettlesAfterATilt() {
        val motion=FluidMotion()
        motion.sample(3f,7f,.02f,false)
        assertEquals(0f,motion.x,0f)
        assertEquals(0f,motion.y,0f)
        repeat(50) { motion.sample(7f,4f,.02f,false) }
        assertTrue(motion.x > .15f)
        assertTrue(motion.y < -.10f)
        repeat(1500) { motion.sample(7f,4f,.02f,false) }
        assertTrue(kotlin.math.abs(motion.x) < .02f)
        assertTrue(kotlin.math.abs(motion.y) < .02f)
    }

    @Test fun motionIsBoundedAndResetClearsSensorHistory() {
        val motion=FluidMotion()
        motion.sample(0f,0f,.02f,true)
        repeat(40) { motion.sample(40f,-40f,.02f,true) }
        assertTrue(motion.x in .9f..1f)
        assertTrue(motion.y in -1f..-.9f)
        motion.sample(Float.NaN,1f,.02f,true)
        assertTrue(motion.x.isFinite())
        motion.reset()
        motion.sample(-7f,4f,.02f,true)
        assertEquals(0f,motion.x,0f)
        assertEquals(0f,motion.y,0f)
    }

    @Test fun tiltMovesFluidWithoutChangingPigmentOrRestartingMix() {
        val red=0xffff0000.toInt()
        val blue=0xff0000ff.toInt()
        val warm=FluidPigment(intArrayOf(red),IntArray(144){red})
        val cool=FluidPigment(intArrayOf(blue),IntArray(144){blue})
        val still=InkFluid(24,40)
        val tilted=InkFluid(24,40)
        still.change(warm); tilted.change(warm)
        repeat(40) { still.advance(.04f,0f); tilted.advance(.04f,0f,1f,-.5f) }
        assertFalse(still.pixels().contentEquals(tilted.pixels()))
        assertTrue(tilted.pixels().all { it and 0xffff == 0 })
        val before=tilted.pixels()
        tilted.change(cool)
        assertArrayEquals(before,tilted.pixels())
        repeat(56) { tilted.advance(.04f,.3f,-.6f,.5f) }
        assertTrue(tilted.transitioning)
        assertTrue(tilted.pixels().any { (it shr 16 and 255)>10 && (it and 255)>10 })
        repeat(60) { tilted.advance(.04f,.3f,.2f,-.8f) }
        assertFalse(tilted.transitioning)
        assertTrue(tilted.pixels().all { (it and 0xffff00)==0 && (it and 255)>0 })
    }
}
