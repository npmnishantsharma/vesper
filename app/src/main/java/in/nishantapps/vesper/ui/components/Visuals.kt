package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.playback.*

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

val Ink = Color(0xfffcf7f3)
val Muted = Color(0xffc2b8bc)
val Accent: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val Night = Color(0xff121016)

fun Modifier.glass(radius: Int = 26, strength: Float = 1f): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return this.clip(shape)
        .background(Brush.linearGradient(listOf(Color.White.copy(alpha=.09f*strength),Color.White.copy(alpha=.025f*strength),Color.White.copy(alpha=.06f*strength))))
        .drawWithCache {
            val corner=radius.dp.toPx()
            val rim=Brush.verticalGradient(listOf(Color.White.copy(alpha=.22f*strength),Color.Transparent,Color.White.copy(alpha=.11f*strength)))
            val stroke=Stroke(.75.dp.toPx())
            onDrawWithContent {
                drawContent()
                drawRoundRect(rim,cornerRadius=CornerRadius(corner,corner),style=stroke)
            }
        }
        .border(1.dp,Brush.verticalGradient(listOf(Color.White.copy(alpha=.20f*strength),Color.White.copy(alpha=.045f*strength),Color.White.copy(alpha=.095f*strength))),shape)
}

/** Same neutral glass rim as album controls, over a readability scrim. */
internal fun Modifier.frostedChrome(radius: Int, backdropBlurred: Boolean): Modifier =
    this.clip(RoundedCornerShape(radius.dp))
        .background(Night.copy(alpha = if (backdropBlurred) .40f else .72f))
        .glass(radius, .82f)

@Composable
fun GlassIcon(icon: ImageVector, label:String, modifier:Modifier=Modifier, selected:Boolean=false,
    size:Int=44, themed:Boolean=false, glyphSize:Int?=null, foregroundOverride:Color?=null, backingOverride:Color?=null, onClick:()->Unit) {
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed).955f else 1f,spring(dampingRatio=.65f,stiffness=Spring.StiffnessMedium),label="glass press")
    val accent=Accent
    val tint=if(themed)Modifier.clip(CircleShape).background(Brush.verticalGradient(listOf(
        accent.copy(alpha=if(selected).26f else .11f),accent.copy(alpha=if(selected).11f else .035f))))
        else Modifier
    val backing=if(backingOverride!=null)Modifier.clip(CircleShape).background(backingOverride) else Modifier
    val selectedRim=if(selected && backingOverride!=null)Modifier.border(1.5.dp,accent.copy(alpha=.85f),CircleShape) else Modifier
    Box(modifier.size(size.dp).graphicsLayer { scaleX=scale;scaleY=scale }.then(backing).then(tint).glass(size/2,if(selected)1.35f else .82f).then(selectedRim)
        .adaptiveFocusOutline(size/2).clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center) {
        Icon(icon,label,tint=foregroundOverride ?: if(selected)Accent else Ink,modifier=Modifier.size((glyphSize ?: if(size>52)30 else 22).dp))
    }
}

@Composable
fun ProviderIcon(source: Source, modifier: Modifier = Modifier, color:Color=Ink) {
    if(source==Source.LOCAL){ Icon(RecordIcons.Note,source.label,modifier,tint=color); return }
    if(source==Source.BOTH) {
        Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
            ProviderIcon(Source.SPOTIFY,Modifier.size(15.dp),color)
            Spacer(Modifier.width(2.dp)); ProviderIcon(Source.YOUTUBE,Modifier.size(15.dp),color)
        }; return
    }
    Icon(
        if(source==Source.SPOTIFY)RecordIcons.Spotify else RecordIcons.YouTube,
        source.label, modifier, tint=color
    )
}

private data class CoverDisplay(val image: ImageBitmap?, val loading: Boolean)

@Composable
fun Cover(record:Record,modifier:Modifier=Modifier, description:String?=null, scale:ContentScale=ContentScale.Crop) {
    if(record.art!=0) {
        Image(painterResource(record.art),description,modifier,contentScale=scale);return
    }
    val context=LocalContext.current
    val uri=record.artUri?.takeIf { it.isNotBlank() }
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center) {
        val edge=with(LocalDensity.current) {
            artworkSizeBucket(maxOf(maxWidth.value,maxHeight.value).let {
                if(it.isFinite()) (it*density).toInt() else 512
            })
        }
        key(uri,edge) {
        val cached = remember(uri,edge) { CoverMemory.peek(uri,edge) }
        val display by produceState(CoverDisplay(cached, uri != null && cached == null), uri,edge) {
            if (cached == null && uri != null) {
                value = CoverDisplay(CoverMemory.load(context, uri,edge), false)
            }
        }
        // Cached artwork is immediate. Only pending requests animate.
        Box(Modifier.matchParentSize(), contentAlignment=Alignment.Center) {
            Crossfade(targetState=display, modifier=Modifier.matchParentSize(),
                animationSpec=tween(260), label="artwork reveal") { state ->
                if (state.image != null) {
                    Image(state.image,description,Modifier.fillMaxSize(),contentScale=scale)
                } else if (state.loading) {
                    GlassArtworkPlaceholder(record.colors, description, Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(record.colors.ifEmpty { listOf(Night,Night) }
                        .let { if(it.size==1)it+Night else it })),contentAlignment=Alignment.Center) {
                        Icon(RecordIcons.Album,description,tint=Ink.copy(alpha=.6f),modifier=Modifier.fillMaxSize(.30f))
                    }
                }
            }
        }
        }
    }
}

/** Soft frosted material and a travelling three-dot pulse. No work once the image is ready. */
@Composable
private fun GlassArtworkPlaceholder(colors: List<Color>, description: String?, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "cover loading")
    val phase = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1150, easing = LinearEasing)), label = "dots")
    val tint = colors.firstOrNull() ?: Color(0xff665b70)
    val second = colors.getOrNull(1) ?: Color(0xffa49aaf)
    Box(modifier.glass(12, .9f).semantics { contentDescription = description?.let { "Loading $it" } ?: "Loading artwork" },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val span = size.maxDimension.coerceAtLeast(1f)
            drawRect(Brush.radialGradient(listOf(tint.copy(alpha=.40f), Color.Transparent),
                center=Offset(size.width*.2f,size.height*.1f),radius=span*.82f))
            drawRect(Brush.radialGradient(listOf(second.copy(alpha=.23f),Color.Transparent),
                center=Offset(size.width*.83f,size.height*.85f),radius=span*.75f))
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.08f),Color.Transparent,Color.Black.copy(alpha=.10f))))
        }
        Canvas(Modifier.matchParentSize()) {
            val r = (size.minDimension*.045f).coerceAtMost(4.dp.toPx())
            val spacing = r*3.4f
            repeat(3) { i ->
                val wave = (sin((phase.value - i*.18f) * 2f * PI.toFloat()) + 1f) / 2f
                drawCircle(Ink.copy(alpha=.40f + .60f*wave), radius=r*(.78f+.22f*wave),
                    center=Offset(size.width/2f+(i-1)*spacing,size.height/2f-r*.9f*wave))
            }
        }
    }
}

@Composable
fun FluidAtmosphere(record:Record, active:Boolean, modifier:Modifier=Modifier) {
    // Smooth continuous advection of cover colors; the audio envelope only perturbs the motion.
    val transition=rememberInfiniteTransition(label="fluid")
    val phase by transition.animateFloat(0f,(PI*2).toFloat(),infiniteRepeatable(tween(26000,easing=LinearEasing)),label="flow")
    var smoothed by remember { mutableFloatStateOf(0f) }
    var impulse by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        var last=0L
        while(true) withFrameNanos { now ->
            val dt=if(last==0L).016f else ((now-last)/1e9f).coerceIn(.001f,.06f)
            last=now
            val target=if(active)AudioPulse.energy*.4f+AudioPulse.beat*.6f else 0f
            smoothed+=(target-smoothed)*(1-exp(-dt*3.5f))
            impulse+=(smoothed-impulse)*(1-exp(-dt*1.7f))
        }
    }
    val colors=record.colors.ifEmpty { listOf(Color(0xff746b7b)) }
    Canvas(modifier.background(Color.Black)) {
        val w=size.width;val h=size.height;val span=max(w,h)
        colors.take(12).forEachIndexed { i,c ->
            val p=phase+(i*2.39996f)
            val x=w*(.5f+(.36f+.07f*impulse)*sin(p+i*.37f))
            val y=h*(.31f+.24f*cos(p*1.0f+i*.8f))
            val radius=span*(.38f+.11f*sin(p+i)+smoothed*.13f)
            drawRect(Brush.radialGradient(listOf(c.copy(alpha=.44f+smoothed*.13f),c.copy(alpha=.11f),Color.Transparent),Offset(x,y),radius))
        }
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.10f),Color.Black.copy(alpha=.12f),Color.Black.copy(alpha=.79f),Color.Black),0f,h))
    }
}

@Composable
fun Vinyl(record: Record, spinning:Boolean, modifier:Modifier=Modifier, glow:Boolean=false,rotationOffset:Float=0f) {
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        if(spinning) {
            var last=0L
            while(true)withFrameNanos { now ->
                if(last!=0L) rotation=(rotation+(now-last)/1e9f*18f)%360f
                last=now
            }
        }
    }
    Box(modifier.aspectRatio(1f),contentAlignment=Alignment.Center) {
        if(glow) Box(Modifier.fillMaxSize().clip(CircleShape).background(Brush.radialGradient(listOf((record.colors.maxByOrNull { it.luminance() } ?: Accent).copy(alpha=.45f),Color.Transparent))))
        Canvas(Modifier.fillMaxSize(.965f)) {
            val r=size.minDimension/2
            drawCircle(Color(0xff111116))
            drawCircle(Color(0xff302a33),r*.98f,style=Stroke(1.2.dp.toPx()))
            for(i in 0..59) {
                val radius=r*(.49f+i*.0082f)
                drawCircle(if(i%3==0)Color(0xff343039) else Color(0xff201e25),radius,style=Stroke(.7.dp.toPx()))
            }
            rotate(rotation+rotationOffset) {
                drawCircle(Brush.sweepGradient(listOf(Color.Transparent,Color.White.copy(alpha=.12f),Color.Transparent,Color.Transparent,Color.White.copy(alpha=.13f),Color.Transparent)))
            }
        }
        Cover(record,Modifier.fillMaxSize(.45f).clip(CircleShape).graphicsLayer { rotationZ=rotation+rotationOffset })
        Box(Modifier.size(7.dp).background(Color(0xff18151b),CircleShape).border(1.dp,Color.White.copy(alpha=.15f),CircleShape))
    }
}

@Composable
fun Eyebrow(text:String,color:Color=Accent) { Text(text,color=color,fontSize=10.sp,letterSpacing=1.5.sp,fontWeight=FontWeight.Medium) }
@Composable
fun Headline(text:String,size:Int=40,modifier:Modifier=Modifier) { Text(text,modifier,color=Ink,fontSize=size.sp,fontWeight=FontWeight.Light,letterSpacing=(-1.6).sp,lineHeight=(size+2).sp) }
@Composable
fun SourceBadge(source:Source) { Box(Modifier.size(40.dp).glass(20),contentAlignment=Alignment.Center){ProviderIcon(source,Modifier.size(22.dp))} }
