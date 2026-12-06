package com.afterglow.recordroom

import org.junit.Assert.*
import org.junit.Test

class InkFluidTransitionTest {
    private fun pigment(c: Int) = FluidPigment(intArrayOf(c), IntArray(144) { c })
    private fun red(c: Int) = c shr 16 and 255
    private fun blue(c: Int) = c and 255
    private val warm = pigment(0xffff0000.toInt())
    private val cool = pigment(0xff0000ff.toInt())

    @Test fun songChangePreservesVisibleFrameAndMixesWithoutBlackout() {
        val fluid = InkFluid(24,40)
        fluid.change(warm)
        repeat(20) { fluid.advance(.04f,.3f) }
        val before = fluid.pixels()
        fluid.change(cool)
        assertArrayEquals(before, fluid.pixels())
        assertTrue(fluid.transitioning)
        repeat(34) { fluid.advance(.04f,.3f) }
        val middle = fluid.pixels()
        assertTrue(middle.any { red(it) > 10 && blue(it) > 10 })
        assertTrue(middle.all { red(it) + blue(it) > 40 })
        repeat(40) { fluid.advance(.04f,.3f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { red(it) == 0 && blue(it) > 0 })
    }

    @Test fun rapidSongChangesContinueFromCurrentMixedFluid() {
        val fluid = InkFluid(24,40)
        fluid.change(warm)
        fluid.change(cool)
        repeat(22) { fluid.advance(.04f,.5f) }
        val mixed = fluid.pixels()
        fluid.change(pigment(0xff00ff00.toInt()))
        assertArrayEquals(mixed, fluid.pixels())
        repeat(70) { fluid.advance(.04f,0f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { (it and 0xff00ff) == 0 && (it shr 8 and 255) > 0 })
    }

    @Test fun reducedMotionFinishesDirectlyAndExplicitClearStillWorks() {
        val fluid = InkFluid(24,40)
        fluid.change(warm)
        fluid.change(cool)
        fluid.finishTransition()
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { red(it) == 0 && blue(it) > 0 })
        fluid.change(null)
        fluid.finishTransition()
        assertTrue(fluid.pixels().all { it == 0xff000000.toInt() })
    }
}
