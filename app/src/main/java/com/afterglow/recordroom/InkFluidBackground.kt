package com.afterglow.recordroom

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

/** Original artwork samples plus a low-resolution spatial pigment map. */
internal class FluidPigment(val colors: IntArray, val map: IntArray)

internal fun extractFluidPigment(image: ImageBitmap): FluidPigment {
    val pixels = image.toPixelMap()
    val width = min(128, image.width)
    val height = min(128, image.height)
    val counts = IntArray(4096)
    val samples = IntArray(4096)
    val mapCount = IntArray(144)
    val sums = IntArray(144 * 3)
    for (y in 0 until height) for (x in 0 until width) {
        val c = pixels[x * image.width / width, y * image.height / height].toArgb()
        if (c ushr 24 < 128) continue
        val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        val bin = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        if (counts[bin]++ == 0) samples[bin] = c or 0xff000000.toInt()
        val cell = (y * 12 / height) * 12 + x * 12 / width
        mapCount[cell]++
        sums[cell*3] += r; sums[cell*3+1] += g; sums[cell*3+2] += b
    }
    val bins = counts.indices.filter { counts[it] > 0 }.sortedByDescending { counts[it] }
    val chosen = mutableListOf<Int>()
    if (bins.isNotEmpty()) {
        chosen += samples[bins.first()]
        val distances = FloatArray(4096) { Float.POSITIVE_INFINITY }
        repeat(min(18, bins.size) - 1) {
            val last = chosen.last()
            var best = -1; var score = -1f
            for (i in bins) {
                val c = samples[i]
                val dr = (c shr 16 and 255) - (last shr 16 and 255)
                val dg = (c shr 8 and 255) - (last shr 8 and 255)
                val db = (c and 255) - (last and 255)
                distances[i] = min(distances[i], (dr*dr+dg*dg+db*db).toFloat())
                val weight = .35f + .65f * sqrt(counts[i].toFloat() / counts[bins.first()])
                val next = distances[i] * weight
                if (next > score) { score = next; best = i }
            }
            if (best >= 0 && score > 0) chosen += samples[best]
        }
    }
    val colors = chosen.ifEmpty { listOf(0xff000000.toInt()) }.toIntArray()
    val map = IntArray(144) { i ->
        val n = mapCount[i]
        if (n == 0) colors[0] else 0xff000000.toInt() or
            ((sums[i*3]/n) shl 16) or ((sums[i*3+1]/n) shl 8) or (sums[i*3+2]/n)
    }
    return FluidPigment(colors, map)
}

/** One shared, bounded semi-Lagrangian fluid simulation; beats change velocity, never pigment. */
internal class InkFluid(private val w: Int = 80, private val h: Int = 144) {
    private var dye = FloatArray(w*h*3)
    private var buffer = FloatArray(dye.size)
    private val base = FloatArray(dye.size)
    private val falloff = FloatArray(257) { exp(-it / 32f) }
    private val rowX = FloatArray(h)
    private val colY = FloatArray(w)
    private val ex = FloatArray(3); private val ey = FloatArray(3); private val er = FloatArray(3); private val spin = FloatArray(3)
    private val centersX = floatArrayOf(.22f,.72f,.45f)
    private val centersY = floatArrayOf(.25f,.36f,.61f)
    private val radii = floatArrayOf(.32f,.36f,.28f)
    private val spins = floatArrayOf(.48f,-.43f,.30f)
    private val phases = floatArrayOf(.3f,2.1f,4.3f)
    private var fieldTime = 0f
    private var drive = 0f
    // Spatially staggered pigment injection into the same advecting field.
    private val arrival = FloatArray(w*h) { i ->
        val u = (i % w).toFloat() / (w-1)
        val v = (i / w).toFloat() / (h-1)
        (.12f + .065f*sin(u*6.28f+v*3.8f) + .045f*cos(v*8f-u*4f)).coerceIn(0f,.24f)
    }
    private var fade = 1f
    private var current: FluidPigment? = null
    private var initialized = false
    private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t
    private fun channel(color: Int, k: Int) = ((color shr (16-k*8)) and 255)/255f
    private fun smooth(t: Float): Float { val x=t.coerceIn(0f,1f); return x*x*(3-2*x) }

    fun change(pigment: FluidPigment?) {
        if (initialized && current === pigment) return
        val hadPigment = initialized && (current != null || fade < 1f)
        current = pigment
        initialized = true
        fade = if (hadPigment) 0f else 1f
        // Do not reset the velocity, time or visible dye on song changes.
        if (pigment == null) {
            base.fill(0f)
            if (!hadPigment) dye.fill(0f)
            return
        }
        val colors = pigment.colors
        for (y in 0 until h) for (x in 0 until w) {
            val u = x.toFloat()/(w-1); val v = y.toFloat()/(h-1)
            val t = ((u*.56f+v*.44f)*.995f)*(colors.size-1)
            val lo = t.toInt(); val hi = min(colors.lastIndex,lo+1)
            val px=(u+.09f*sin(v*6.28f)).coerceIn(0f,1f)*11
            val py=(v+.07f*sin(u*6.28f)).coerceIn(0f,1f)*11
            val ix=px.toInt(); val iy=py.toInt(); val ix1=min(11,ix+1); val iy1=min(11,iy+1)
            for (k in 0..2) {
                val sample = mix(mix(channel(pigment.map[iy*12+ix],k),channel(pigment.map[iy*12+ix1],k),px-ix),
                    mix(channel(pigment.map[iy1*12+ix],k),channel(pigment.map[iy1*12+ix1],k),px-ix),py-iy)
                base[(y*w+x)*3+k] = mix(mix(channel(colors[lo],k),channel(colors[hi],k),t-lo),sample,.32f)*mix(.65f,.30f,v)
            }
        }
        // Seed the incoming pigment map using the existing golden-angle placement.
        for (i in 0 until max(12,colors.size)) {
            val phase=i*2.399963f
            val cx=(.5f+cos(phase)*(.18f+i%3*.09f))*(w-1)
            val cy=(.33f+sin(phase)*(.12f+i%3*.065f))*(h-1)
            val r=(.15f+i%4*.025f)*min(w,h)
            val color=colors[i%colors.size]
            for (y in max(0,(cy-r*2.3f).toInt())..min(h-1,(cy+r*2.3f).toInt()))
                for (x in max(0,(cx-r*2.3f).toInt())..min(w-1,(cx+r*2.3f).toInt())) {
                    val dx=(x-cx)/r; val dy=(y-cy)/r
                    val a=atan2(dy,dx)
                    val lobes=1+.24f*sin(a*3+phase)+.16f*sin(a*5-phase*1.7f)
                    val weight=exp(-(dx*dx+dy*dy)/(lobes*lobes)*2f)*.38f
                    val j=(y*w+x)*3
                    for(k in 0..2) base[j+k]=mix(base[j+k],channel(color,k),weight)
                }
        }
        if (!hadPigment) base.copyInto(dye)
    }

    fun advance(dt: Float, beat: Float) {
        val before = fade
        fade=(fade+dt/2.7f).coerceAtMost(1f)
        if(current==null && before>=1f) return
        val target=beat.coerceIn(0f,1f)
        drive=mix(drive,target,1-exp(-dt/if(target>drive).20f else 1.15f))
        fieldTime+=dt*(1+drive*.30f)
        val minSide=min(w,h).toFloat()
        // A gentle pulse of motion helps the incoming colors unfurl into the old ones.
        val bloom = if (before < 1f && current != null) sin(PI.toFloat()*fade)*.45f else 0f
        val motion=(1+drive*.65f+bloom)*dt*minSide
        val slow=fieldTime*.18f
        for(i in 0..2) {
            ex[i]=(centersX[i]+sin(slow*.80f+phases[i])*.11f)*(w-1)
            ey[i]=(centersY[i]+cos(slow*.64f+phases[i])*.085f)*(h-1)
            er[i]=(radii[i]*minSide).pow(2)
            spin[i]=spins[i]*(.88f+.12f*sin(slow+phases[i]))*(1+drive*2.9f)
        }
        for(y in 0 until h) rowX[y]=sin(y.toFloat()/h*6.3f+slow)*.019f+sin(y.toFloat()/h*12.6f-slow*.55f)*.008f
        for(x in 0 until w) colY[x]=cos(x.toFloat()/w*6.3f-slow*.75f)*.018f+cos(x.toFloat()/w*9.4f+slow*.5f)*.007f
        val relax=1-exp(-dt*.024f)
        for(y in 0 until h) for(x in 0 until w) {
            var vx=rowX[y]; var vy=colY[x]
            for(e in 0..2) {
                val dx=x-ex[e]; val dy=y-ey[e]
                val q=(dx*dx+dy*dy)/er[e]
                if(q<=8f) {
                    val a=spin[e]*falloff[(q*32).toInt().coerceIn(0,256)]
                    vx-=dy/minSide*a; vy+=dx/minSide*a
                }
            }
            val sx=(x-vx*motion).coerceIn(0f,w-1.001f); val sy=(y-vy*motion).coerceIn(0f,h-1.001f)
            val ix=sx.toInt(); val iy=sy.toInt(); val fx=sx-ix; val fy=sy-iy
            val a=(iy*w+ix)*3; val b=a+3; val c=a+w*3; val d=c+3; val j=(y*w+x)*3
            // Progress varies across the canvas, so the colors arrive in soft currents.
            // Convert cumulative progress to incremental blending rather than fading to black.
            val injection = if (before < 1f) {
                val delay = arrival[y*w+x]
                val p0 = smooth((before-delay)/(1f-delay))
                val p1 = smooth((fade-delay)/(1f-delay))
                if (fade >= 1f) 1f else ((p1-p0)/(1f-p0).coerceAtLeast(.00001f)).coerceIn(0f,1f)
            } else 0f
            val amount = 1f-(1f-relax)*(1f-injection)
            for(k in 0..2) buffer[j+k]=mix(mix(mix(dye[a+k],dye[b+k],fx),mix(dye[c+k],dye[d+k],fx),fy),base[j+k],amount)
        }
        val previous=dye; dye=buffer; buffer=previous
    }

    fun finishTransition() {
        if (fade < 1f) base.copyInto(dye)
        fade = 1f
    }
    val transitioning: Boolean get() = fade < 1f
    internal fun pixels(): IntArray = IntArray(w*h) { i ->
        fun channel(k:Int)=(dye[i*3+k]*255f).toInt().coerceIn(0,255)
        0xff000000.toInt() or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }
    fun frame(): ImageBitmap = Bitmap.createBitmap(pixels(),w,h,Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Mounted once above the navigation state machine. */
@Composable
internal fun InkFluidBackground(record: Record?, active: Boolean, revision: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { LastPlaybackStore(context) }
    val key = record?.let { "${if(it.remoteKind!=null) revision else "local"}:${it.art}:${it.artUri.orEmpty()}" }
    val pigmentCache = remember(revision) { android.util.LruCache<String, FluidPigment>(16) }
    val cached = remember(key) { key?.let { pigmentCache.get(it) ?: store.readPigment(it) } }
    val pigment by produceState(cached, key) {
        if (record == null || key == null) { value=null; return@produceState }
        if (cached != null) {
            pigmentCache.put(key,cached)
            value=cached
            return@produceState
        }
        val artwork = if(record.art!=0) withContext(Dispatchers.IO) {
            BitmapFactory.decodeResource(context.resources,record.art)?.asImageBitmap()
        } else CoverMemory.load(context, record.artUri)
        val next = artwork?.let { withContext(Dispatchers.Default) { extractFluidPigment(it) } }
        // No null frame between tracks: retain the old pigment even if the new cover fails.
        if(next!=null) {
            pigmentCache.put(key,next)
            value=next
            if(!record.isDemo && (record.remoteKind==null || YouTubeSession(context).revision==revision)) store.savePigment(key,next)
        } else if(value == null) {
            val colors = record.colors.take(18).map { it.toArgb() }.ifEmpty { listOf(0xff252126.toInt()) }.toIntArray()
            value = FluidPigment(colors,IntArray(144) { colors[it * colors.size / 144] })
        }
    }
    val currentPigment by rememberUpdatedState(pigment)
    val playing by rememberUpdatedState(active)
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    val motionScale = androidx.compose.ui.platform.LocalContext.current.resources.configuration
    // Respect the system animator duration setting. At zero use a stationary image.
    val reduced = remember(motionScale) {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f }.getOrDefault(false)
    }
    LaunchedEffect(reduced) {
        val engine=InkFluid()
        var last=0L
        var transitioning=false
        var previous: FluidPigment? = null
        while(true) {
            val now=withFrameNanos { it }
            val next=currentPigment
            if(last!=0L && now-last<40_000_000L && previous===next) continue
            if(previous===next && (reduced || (next==null && !transitioning)) && last!=0L) continue
            val dt=if(last==0L) .04f else ((now-last)/1e9f).coerceIn(.001f,.075f)
            last=now
            val beat=if(playing) max(AudioPulse.beat,AudioPulse.bass*.35f) else 0f
            frame=withContext(Dispatchers.Default) {
                engine.change(next)
                if(reduced) engine.finishTransition() else engine.advance(dt,beat)
                engine.frame().also { transitioning=engine.transitioning }
            }
            previous=next
        }
    }
    Box(modifier.background(Color.Black)) {
        Canvas(Modifier.fillMaxSize().blur(5.dp)) {
            frame?.let { drawImage(it,dstSize=IntSize(size.width.toInt().coerceAtLeast(1),size.height.toInt().coerceAtLeast(1)),
                filterQuality=FilterQuality.Medium) }
        }
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha=.10f),.38f to Color.Black.copy(alpha=.16f),
                .62f to Color.Black.copy(alpha=.44f),.82f to Color.Black.copy(alpha=.78f),1f to Color.Black))
        }
    }
}
