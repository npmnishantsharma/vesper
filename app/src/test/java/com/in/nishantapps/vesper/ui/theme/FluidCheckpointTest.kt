package `in`.nishantapps.vesper.ui.theme



import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class FluidCheckpointTest {
    private fun pigment(color: Int)=FluidPigment(intArrayOf(color),IntArray(144){color})
    @Test fun resumesExactFrameAndMotionDuringColorMix() {
        val a=InkFluid(24,40)
        val red=pigment(0xffff0000.toInt())
        val blue=pigment(0xff0000ff.toInt())
        a.change(red)
        repeat(30){a.advance(.04f,.3f,.5f,-.2f)}
        a.change(blue)
        repeat(35){a.advance(.04f,.4f,-.2f,.6f)}
        val encoded=ByteArrayOutputStream().also { FluidCheckpointCodec.write(it,"scope-art",a.checkpoint()!!) }.toByteArray()
        assertNull(FluidCheckpointCodec.read(ByteArrayInputStream(encoded),"other-art",24,40))
        val saved=FluidCheckpointCodec.read(ByteArrayInputStream(encoded),"scope-art",24,40)!!
        val b=InkFluid(24,40)
        assertTrue(b.restore(saved))
        assertArrayEquals(a.pixels(),b.pixels())
        b.change(pigment(0xff0000ff.toInt()))
        assertArrayEquals(a.pixels(),b.pixels())
        repeat(100) {
            a.advance(.04f,.2f,.3f,-.4f)
            b.advance(.04f,.2f,.3f,-.4f)
            assertArrayEquals(a.pixels(),b.pixels())
        }
    }

    @Test fun rejectsTruncatedOrWrongSizedCheckpoints() {
        val a=InkFluid(24,40)
        a.change(pigment(0xff337799.toInt()))
        val bytes=ByteArrayOutputStream().also { FluidCheckpointCodec.write(it,"a",a.checkpoint()!!) }.toByteArray()
        assertNull(FluidCheckpointCodec.read(ByteArrayInputStream(bytes.copyOf(80)),"a",24,40))
        assertNull(FluidCheckpointCodec.read(ByteArrayInputStream(bytes),"a",80,144))
    }
}
