package `in`.nishantapps.vesper.ui.theme

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.playback.*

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
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
    private var incoming = FloatArray(dye.size)
    private var incomingBuffer = FloatArray(dye.size)
    private val incomingBase = FloatArray(dye.size)
    private val falloff = FloatArray(257) { exp(-it / 32f) }
    private val edgeX = FloatArray(w) { sin(PI.toFloat()*it/(w-1)).coerceAtLeast(0f) }
    private val edgeY = FloatArray(h) { sin(PI.toFloat()*it/(h-1)).coerceAtLeast(0f) }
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
    private var driftX = 0f
    private var driftY = 0f
    private var fade = 1f
    private var current: FluidPigment? = null
    private var initialized = false
    private var mixingWithBlack = false
    // Broad overlapping waves make black-to-color and color-to-black mixes
    // spread unevenly through the field, instead of uniformly fading a bitmap.
    // Precomputed once; no trigonometry in the per-frame pixel loop.
    private val revealVariation = FloatArray(w*h) { i ->
        val x=(i%w).toFloat()/(w-1)
        val y=(i/w).toFloat()/(h-1)
        .12f*sin(x*6.283f+y*4.2f) + .10f*cos(y*8.1f-x*3.6f)
    }
    private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t
    // Blend starts immediately and eases gently without a delayed bloom.
    private fun blendWeight(): Float = fade*.7f + fade*fade*(3f-2f*fade)*.3f
    private fun localBlendWeight(pixel:Int,amount:Float):Float =
        if(mixingWithBlack) (amount+revealVariation[pixel]*4f*amount*(1f-amount)).coerceIn(0f,1f)
        else amount
    private fun blackBoundary():Boolean =
        base.all { it==0f } || incomingBase.all { it==0f }

    companion object {
        const val MIX_SECONDS = 4.5f
        private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t
        private fun channel(color: Int, k: Int) = ((color shr (16-k*8)) and 255)/255f

        /** Prepare the new artwork field outside the animation loop. */
        fun prepareField(pigment: FluidPigment, w: Int = 80, h: Int = 144): FloatArray {
            val seed = FloatArray(w*h*3)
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
                    seed[(y*w+x)*3+k] = mix(mix(channel(colors[lo],k),channel(colors[hi],k),t-lo),sample,.32f)*mix(.65f,.30f,v)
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
                        for(k in 0..2) seed[j+k]=mix(seed[j+k],channel(color,k),weight)
                    }
            }
            return seed
        }
    }

    fun change(pigment: FluidPigment?) {
        if (initialized && current === pigment) return
        changePrepared(pigment, pigment?.let { prepareField(it,w,h) })
    }

    fun changePrepared(pigment: FluidPigment?, seed: FloatArray?) {
        if (initialized && (current === pigment || (current != null && pigment != null &&
                current!!.colors.contentEquals(pigment.colors) && current!!.map.contentEquals(pigment.map)))) return
        val hadPigment = initialized && (current != null || transitioning)
        // Interrupted transitions continue from the exact current mixture.
        if (transitioning) {
            val amount = blendWeight()
            for (i in dye.indices) {
                val weight=localBlendWeight(i/3,amount)
                dye[i] = mix(dye[i],incoming[i],weight)
                base[i] = mix(base[i],incomingBase[i],weight)
            }
        }
        current = pigment
        initialized = true
        if (seed == null) incomingBase.fill(0f) else seed.copyInto(incomingBase)
        incomingBase.copyInto(incoming)
        // Treat an empty field as real black pigment, including a first-ever
        // song and a new song after dismissing the entire queue.
        fade = if (hadPigment || pigment!=null) 0f else 1f
        mixingWithBlack=blackBoundary()
        // Keep fieldTime, velocity and beat envelope unchanged.
    }

    fun advance(dt: Float, beat: Float, tiltX: Float = 0f, tiltY: Float = 0f) {
        val before = fade
        fade=(fade+dt/(if(current==null) 2.7f else MIX_SECONDS)).coerceAtMost(1f)
        if(current==null && before>=1f) return
        val target=beat.coerceIn(0f,1f)
        drive=mix(drive,target,1-exp(-dt/if(target>drive).20f else 1.15f))
        val damp = 1f-exp(-dt/.32f)
        driftX = mix(driftX, tiltX.takeIf { it.isFinite() }?.coerceIn(-1f,1f) ?: 0f, damp)
        driftY = mix(driftY, tiltY.takeIf { it.isFinite() }?.coerceIn(-1f,1f) ?: 0f, damp)
        fieldTime+=dt*(1+drive*.30f)
        val minSide=min(w,h).toFloat()
        val motion=(1+drive*.65f)*dt*minSide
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
            // Taper the motion near walls to keep pigment inside the canvas.
            var vx=rowX[y]+driftX*.24f*edgeX[x]
            var vy=colY[x]+driftY*.24f*edgeY[y]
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
            // Both pigments travel through exactly the same velocity field.
            for(k in 0..2) {
                buffer[j+k]=mix(mix(mix(dye[a+k],dye[b+k],fx),mix(dye[c+k],dye[d+k],fx),fy),base[j+k],relax)
                if (before < 1f) {
                    incomingBuffer[j+k]=mix(mix(mix(incoming[a+k],incoming[b+k],fx),
                        mix(incoming[c+k],incoming[d+k],fx),fy),incomingBase[j+k],relax)
                }
            }
        }
        val previous=dye; dye=buffer; buffer=previous
        if (before < 1f) {
            val next=incoming; incoming=incomingBuffer; incomingBuffer=next
            // The destination field has already been flowing; do not snap back to its seed.
            if (fade >= 1f) adoptIncoming()
        }
    }

    private fun adoptIncoming() {
        val previous=dye; dye=incoming; incoming=previous
        incomingBase.copyInto(base)
    }

    fun finishTransition() {
        if (transitioning) adoptIncoming()
        fade = 1f
    }
    val transitioning: Boolean get() = fade < 1f
    internal fun pixels(): IntArray = fillPixels(IntArray(w*h))
    private fun fillPixels(output:IntArray):IntArray {
        val amount = blendWeight()
        for(i in output.indices) {
            val weight=localBlendWeight(i,amount)
            fun channel(k:Int): Int {
                val j=i*3+k
                val value=if(transitioning) mix(dye[j],incoming[j],weight) else dye[j]
                return (value*255f).toInt().coerceIn(0,255)
            }
            output[i]=0xff000000.toInt() or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        }
        return output
    }
    fun checkpoint(): FluidCheckpoint? = current?.let { pigment ->
        FluidCheckpoint(w,h,pigment,dye.copyOf(),base.copyOf(),incoming.copyOf(),incomingBase.copyOf(),
            fieldTime,drive,driftX,driftY,fade)
    }

    fun restore(snapshot: FluidCheckpoint): Boolean {
        if(!snapshot.valid(w,h)) return false
        snapshot.dye.copyInto(dye); snapshot.base.copyInto(base)
        snapshot.incoming.copyInto(incoming); snapshot.incomingBase.copyInto(incomingBase)
        fieldTime=snapshot.time; drive=snapshot.drive; driftX=snapshot.driftX; driftY=snapshot.driftY
        fade=snapshot.fade; current=snapshot.pigment; initialized=true; mixingWithBlack=blackBoundary()
        return true
    }

    private val framePixels=IntArray(w*h)
    fun frame(darkAmount:Float=0f): ImageBitmap {
        val output=fillPixels(framePixels)
        if(darkAmount>.001f)for(i in output.indices)output[i]=darkLiquidColor(output[i],darkAmount)
        return Bitmap.createBitmap(output,w,h,Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

internal class PreparedFluid(val key: String,val scope: String,val pigment: FluidPigment, val seed: FloatArray, val fromArtwork:Boolean)
private data class FluidSave(val key: String,val state: FluidCheckpoint)

private fun fluidArtworkKey(record:Record?,revision:Long):String? =
    record?.let { "${if(it.remoteKind!=null) revision else "local"}:${it.art}:${it.artUri.orEmpty()}" }

/** Shared artwork preparation for the fluid renderer and adaptive UI palette. */
@Composable
internal fun rememberPreparedFluid(record: Record?, revision: Long): PreparedFluid? {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { LastPlaybackStore(context) }
    val scope=remember(revision) { playbackScope(context) }
    val key = fluidArtworkKey(record,revision)
    val pigmentCache = remember(revision) { android.util.LruCache<String, PreparedFluid>(16) }
    val cached = remember(key) { key?.let { pigmentCache.get(it) } }
    val prepared by produceState(cached, key, scope) {
        if (record == null || key == null) { value=null; return@produceState }
        if (cached != null) {
            value=cached
            return@produceState
        }
        val saved = withContext(Dispatchers.IO) { store.readPigment(key) }
        val artwork = if (saved != null) null else if(record.art!=0) withContext(Dispatchers.IO) {
            BitmapFactory.decodeResource(context.resources,record.art)?.asImageBitmap()
        } else CoverMemory.load(context, record.artUri)
        val next = saved ?: artwork?.let { withContext(Dispatchers.Default) { extractFluidPigment(it) } }
        // Keep rendering the existing fluid while preparing the incoming color field.
        val chosen = next ?: if (value?.key != key) {
            val colors = record.colors.take(18).map { it.toArgb() }.ifEmpty { listOf(0xff252126.toInt()) }.toIntArray()
            FluidPigment(colors,IntArray(144) { colors[it * colors.size / 144] })
        } else null
        if (chosen != null) {
            val ready = withContext(Dispatchers.Default) { PreparedFluid(key,scope,chosen, InkFluid.prepareField(chosen),next!=null) }
            pigmentCache.put(key,ready)
            value=ready
            if(next!=null && saved==null && !record.isDemo && (record.remoteKind==null || YouTubeSession(context).revision==revision))
                store.savePigment(key,next)
        }
    }
    return prepared?.takeIf { it.scope==scope }
}

/** Mounted once above the navigation state machine. */
@Composable
internal fun InkFluidBackground(record: Record?, active: Boolean, revision: Long,
    modifier: Modifier = Modifier, motionEnabled:Boolean=true, prepared:PreparedFluid?=null,
    darkAmount:Float=0f,renderingEnabled:Boolean=true,busy:Boolean=false) {
    val context=LocalContext.current.applicationContext
    val scope=remember(revision) { playbackScope(context) }
    val key=fluidArtworkKey(record,revision)
    val currentPigment by rememberUpdatedState(prepared?.takeIf { it.scope==scope && it.key==key })
    val requestedKey by rememberUpdatedState(key)
    val playing by rememberUpdatedState(active)
    val currentDark by rememberUpdatedState(darkAmount)
    val rendering by rememberUpdatedState(renderingEnabled)
    val interacting by rememberUpdatedState(busy)
    var frame by remember(scope) { mutableStateOf<ImageBitmap?>(null) }
    val motionScale = androidx.compose.ui.platform.LocalContext.current.resources.configuration
    // Respect the system animator duration setting. At zero use a stationary image.
    val reduced = remember(motionScale) {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f }.getOrDefault(false)
    }
    val deviceMotion = rememberFluidMotion(renderingEnabled && motionEnabled && !reduced && record != null && active)
    val checkpointStore=remember(context) { FluidCheckpointStore(context) }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val saves=remember(scope) { Channel<FluidSave>(Channel.CONFLATED) }
    val latestSave=remember(scope) { java.util.concurrent.atomic.AtomicReference<FluidSave?>(null) }
    val engine=remember(reduced,scope) { InkFluid() }
    val liveKey=remember(engine) { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    val lifecycleSaveScope=rememberCoroutineScope()
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle,scope,engine) {
        val observer=LifecycleEventObserver { _,event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> resumed=true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    resumed=false
                    lifecycleSaveScope.launch(Dispatchers.Default) {
                        val exact = synchronized(engine) {
                            val identity=liveKey.get()
                            if(identity!=null) engine.checkpoint()?.let { FluidSave(identity,it) } else null
                        }
                        if(exact!=null) {
                            latestSave.set(exact)
                            saves.trySend(exact)
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); latestSave.get()?.let { saves.trySend(it) } }
    }
    LaunchedEffect(saves) {
        for(save in saves) withContext(Dispatchers.IO) { checkpointStore.save(scope,save.key,save.state) }
    }
    LaunchedEffect(reduced,scope) {
        var last=0L
        var lastSaved=0L
        var transitioning=false
        var previous: PreparedFluid? = null
        var previousDark=-1f
        var previousKey:String?=null
        var appliedKey: String?=null
        val initialKey=requestedKey
        val restored=initialKey?.let { withContext(Dispatchers.IO) { checkpointStore.read(scope,it) } }
        if(restored!=null && initialKey==requestedKey) {
            frame=withContext(Dispatchers.Default) {
                synchronized(engine) {
                    engine.restore(restored)
                    liveKey.set(initialKey)
                    if(reduced) engine.finishTransition()
                    engine.frame(currentDark)
                }
            }
            transitioning=engine.transitioning
            appliedKey=initialKey
        }
        while(true) {
            if(!resumed || !rendering) {
                last=0L
                snapshotFlow { resumed && rendering }.first { it }
            }
            // Suspend completely when there is nothing new to draw. A paused
            // track keeps its final mixed field; song/palette changes wake it.
            val hasField=currentPigment!=null || appliedKey!=null || transitioning
            val changed=previous!==currentPigment || previousDark!=currentDark || previousKey!=requestedKey
            if(!shouldRenderFluid(hasField,changed,transitioning,reduced,playing)) {
                last=0L
                val oldPigment=currentPigment
                val oldDark=currentDark
                val oldKey=requestedKey
                snapshotFlow {
                    resumed && rendering && (currentPigment!==oldPigment || currentDark!=oldDark ||
                        requestedKey!=oldKey || (!reduced && playing && (currentPigment!=null || appliedKey!=null)))
                }.first { it }
                continue
            }
            val interval=fluidFrameIntervalMs(interacting,playing)
            // Delay before the next vsync rather than requesting every display frame.
            if(last!=0L)delay((interval-5L).coerceAtLeast(1L))
            val now=withFrameNanos { it }
            if(!resumed || !rendering) { last=0L; continue }
            val next=currentPigment
            val tone=currentDark
            val dt=if(last==0L) .04f else ((now-last)/1e9f).coerceIn(.001f,.12f)
            last=now
            val beat=if(playing) max(AudioPulse.beat,AudioPulse.bass*.35f) else 0f
            val tiltX = deviceMotion.x
            val tiltY = deviceMotion.y
            val targetKey=requestedKey
            val shouldSave=now-lastSaved>=2_000_000_000L
            frame=withContext(Dispatchers.Default) {
                synchronized(engine) {
                if(next!=null && targetKey!=null) {
                    engine.changePrepared(next.pigment,next.seed)
                    appliedKey=next.key
                } else if(targetKey==null) {
                    engine.changePrepared(null,null)
                    appliedKey=null
                }
                if(reduced) engine.finishTransition() else engine.advance(dt,beat,tiltX,tiltY)
                liveKey.set(appliedKey)
                if(shouldSave && appliedKey!=null && appliedKey==targetKey) {
                    engine.checkpoint()?.let {
                        val save=FluidSave(appliedKey!!,it)
                        latestSave.set(save)
                        saves.trySend(save)
                    }
                    lastSaved=now
                }
                engine.frame(tone).also { transitioning=engine.transitioning }
                }
            }
            previous=next
            previousDark=tone
            previousKey=targetKey
        }
    }
    Box(modifier.background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            frame?.let { drawImage(it,dstSize=IntSize(size.width.toInt().coerceAtLeast(1),size.height.toInt().coerceAtLeast(1)),
                filterQuality=FilterQuality.Medium) }
        }
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha=.10f),.38f to Color.Black.copy(alpha=.16f),
                .62f to Color.Black.copy(alpha=.44f),.82f to Color.Black.copy(alpha=.78f),1f to Color.Black))
        }
    }
}
