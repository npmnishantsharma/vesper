package `in`.nishantapps.vesper.ui.theme

import `in`.nishantapps.vesper.playback.*

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.File
import java.security.MessageDigest

/** All four pigment fields plus the animation phase, including an in-progress color mix. */
internal data class FluidCheckpoint(
    val width: Int, val height: Int, val pigment: FluidPigment,
    val dye: FloatArray, val base: FloatArray, val incoming: FloatArray, val incomingBase: FloatArray,
    val time: Float, val drive: Float, val driftX: Float, val driftY: Float, val fade: Float
) {
    fun valid(w: Int,h: Int): Boolean =
        width==w && height==h && w in 2..80 && h in 2..144 &&
            pigment.colors.size in 1..18 && pigment.map.size==144 &&
            time.isFinite() && time>=0f && drive in 0f..1f &&
            driftX in -1f..1f && driftY in -1f..1f && fade in 0f..1f &&
            listOf(dye,base,incoming,incomingBase).all { field ->
                field.size==w*h*3 && field.all { it.isFinite() && it in 0f..1f }
            }
}

internal object FluidCheckpointCodec {
    fun write(output: OutputStream, identity: String, state: FluidCheckpoint) {
        require(state.valid(state.width,state.height))
        val out=DataOutputStream(output)
        out.writeInt(0x41464731)
        out.writeUTF(identity)
        out.writeInt(state.width); out.writeInt(state.height)
        out.writeInt(state.pigment.colors.size)
        state.pigment.colors.forEach(out::writeInt)
        state.pigment.map.forEach(out::writeInt)
        listOf(state.time,state.drive,state.driftX,state.driftY,state.fade).forEach(out::writeFloat)
        listOf(state.dye,state.base,state.incoming,state.incomingBase).forEach { it.forEach(out::writeFloat) }
        out.flush()
    }

    fun read(input: InputStream, identity: String, width: Int=80,height: Int=144): FluidCheckpoint? = runCatching {
        val data=DataInputStream(input)
        if(data.readInt()!=0x41464731 || data.readUTF()!=identity ||
            data.readInt()!=width || data.readInt()!=height || width !in 2..80 || height !in 2..144) return null
        val count=data.readInt()
        if(count !in 1..18) return null
        val pigment=FluidPigment(IntArray(count){data.readInt()},IntArray(144){data.readInt()})
        val time=data.readFloat(); val drive=data.readFloat()
        val x=data.readFloat(); val y=data.readFloat(); val fade=data.readFloat()
        fun field()=FloatArray(width*height*3){data.readFloat()}
        FluidCheckpoint(width,height,pigment,field(),field(),field(),field(),time,drive,x,y,fade)
            .takeIf { it.valid(width,height) }
    }.getOrNull()
}

internal class FluidCheckpointStore(context: Context) {
    private val app=context.applicationContext
    private val file=AtomicFile(File(app.noBackupFilesDir,"fluid_state_v1.bin"))
    private fun identity(scope: String,key: String): String =
        MessageDigest.getInstance("SHA-256").digest((scope+"|"+key).toByteArray())
            .joinToString(""){"%02x".format(it)}

    @Synchronized fun read(scope: String,key: String): FluidCheckpoint? = runCatching {
        if(scope!=playbackScope(app) || file.baseFile.length() !in 1L..1_000_000L) return null
        file.openRead().use { FluidCheckpointCodec.read(it.buffered(),identity(scope,key)) }
    }.getOrNull()

    @Synchronized fun save(scope: String,key: String,state: FluidCheckpoint) {
        if(scope!=playbackScope(app)) return
        runCatching {
            val out=file.startWrite()
            try {
                FluidCheckpointCodec.write(out.buffered(),identity(scope,key),state)
                if(scope==playbackScope(app)) file.finishWrite(out) else file.failWrite(out)
            } catch(e: Exception) { file.failWrite(out); throw e }
        }
    }
}
