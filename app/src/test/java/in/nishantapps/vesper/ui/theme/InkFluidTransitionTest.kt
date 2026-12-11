package `in`.nishantapps.vesper.ui.theme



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
        fluid.finishTransition()
        repeat(20) { fluid.advance(.04f,.3f) }
        val before = fluid.pixels()
        fluid.change(cool)
        assertArrayEquals(before, fluid.pixels())
        assertTrue(fluid.transitioning)
        repeat(56) { fluid.advance(.04f,.3f) }
        val middle = fluid.pixels()
        assertTrue(middle.any { red(it) > 10 && blue(it) > 10 })
        assertTrue(middle.all { red(it) + blue(it) > 40 })
        repeat(60) { fluid.advance(.04f,.3f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { red(it) == 0 && blue(it) > 0 })
    }

    @Test fun rapidSongChangesContinueFromCurrentMixedFluid() {
        val fluid = InkFluid(24,40)
        fluid.change(warm)
        fluid.finishTransition()
        fluid.change(cool)
        repeat(22) { fluid.advance(.04f,.5f) }
        val mixed = fluid.pixels()
        fluid.change(pigment(0xff00ff00.toInt()))
        assertArrayEquals(mixed, fluid.pixels())
        repeat(116) { fluid.advance(.04f,0f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { (it and 0xff00ff) == 0 && (it shr 8 and 255) > 0 })
    }

    @Test fun colorSwitchDoesNotAccelerateOrResetFlow() {
        // Identical source maps in two different channels have the same moving geometry.
        val control = InkFluid(24,40)
        val switching = InkFluid(24,40)
        control.change(warm); switching.change(warm)
        control.finishTransition(); switching.finishTransition()
        repeat(30) { control.advance(.04f,.4f); switching.advance(.04f,.4f) }
        switching.change(cool)
        repeat(100) {
            control.advance(.04f,.4f); switching.advance(.04f,.4f)
            val reference = control.pixels()
            val mixed = switching.pixels()
            // The two colors retain a moving shape and never reset to a static seed.
            assertTrue(mixed.indices.all { i -> red(mixed[i])+blue(mixed[i]) > 35 })
            assertTrue(kotlin.math.abs(reference.map { red(it) }.average() -
                mixed.map { red(it)+blue(it) }.average()) < 12)
        }
        assertTrue(switching.transitioning)
    }

    @Test fun preparedFieldHasSameFirstFrameAsNormalInitialization() {
        val a=InkFluid(24,40)
        val b=InkFluid(24,40)
        a.change(warm)
        b.changePrepared(warm, InkFluid.prepareField(warm,24,40))
        assertArrayEquals(a.pixels(),b.pixels())
    }

    @Test fun reducedMotionFinishesDirectlyAndExplicitClearStillWorks() {
        val fluid = InkFluid(24,40)
        fluid.change(warm)
        fluid.finishTransition()
        fluid.change(cool)
        fluid.finishTransition()
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { red(it) == 0 && blue(it) > 0 })
        fluid.change(null)
        fluid.finishTransition()
        assertTrue(fluid.pixels().all { it == 0xff000000.toInt() })
    }

    @Test fun firstSongMixesOutOfBlackInsteadOfAppearing() {
        val fluid=InkFluid(24,40)
        val black=0xff000000.toInt()
        assertTrue(fluid.pixels().all { it==black })
        fluid.change(warm)
        assertTrue(fluid.transitioning)
        assertTrue(fluid.pixels().all { it==black })
        repeat(35) { fluid.advance(.04f,.3f) }
        val middle=fluid.pixels()
        assertTrue(middle.any { red(it)>0 })
        assertTrue(middle.map(::red).distinct().size>5)
        assertTrue(fluid.transitioning)
        repeat(90) { fluid.advance(.04f,.3f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { red(it)>0 })
    }

    @Test fun dismissalMixesBackToBlackAndNewSongStartsFromBlack() {
        val fluid=InkFluid(24,40)
        fluid.change(warm); fluid.finishTransition()
        val before=fluid.pixels()
        fluid.change(null)
        assertArrayEquals(before,fluid.pixels())
        repeat(30) { fluid.advance(.04f,0f) }
        assertTrue(fluid.transitioning)
        assertTrue(fluid.pixels().any { red(it)>0 })
        assertTrue(fluid.pixels().map(::red).average()<before.map(::red).average())
        repeat(50) { fluid.advance(.04f,0f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { it==0xff000000.toInt() })
        fluid.change(cool)
        assertTrue(fluid.transitioning)
        assertTrue(fluid.pixels().all { it==0xff000000.toInt() })
    }

    @Test fun interruptingEitherBlackTransitionNeverJumps() {
        val fluid=InkFluid(24,40)
        fluid.change(warm)
        repeat(27) { fluid.advance(.04f,.3f) }
        val appearing=fluid.pixels()
        fluid.change(null)
        assertArrayEquals(appearing,fluid.pixels())
        repeat(19) { fluid.advance(.04f,0f) }
        val dissolving=fluid.pixels()
        fluid.change(cool)
        assertArrayEquals(dissolving,fluid.pixels())
        repeat(120) { fluid.advance(.04f,.2f) }
        assertFalse(fluid.transitioning)
        assertTrue(fluid.pixels().all { red(it)==0 && blue(it)>0 })
    }
}
