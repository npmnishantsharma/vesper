package `in`.nishantapps.vesper.ui.album

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.Source
import `in`.nishantapps.vesper.data.artwork.CoverMemory
import `in`.nishantapps.vesper.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

private const val GRID=48
internal data class BannerIconContrast(val darkGlyph:Boolean,val backingAlpha:Float)

/** Select a high-contrast foreground; busy/missing artwork gets a stronger scrim.
 * Input luminance is linear relative luminance, not RGB brightness. */
internal fun bannerIconContrast(mean:Float?,spread:Float=0f):BannerIconContrast {
    if(mean==null || !mean.isFinite())return BannerIconContrast(false,.70f)
    val dark=mean>.179f
    return BannerIconContrast(dark,if(spread>.35f).72f else .52f)
}

private class BannerGrid(private val luminance:FloatArray) {
    fun style(bounds:Rect,button:Rect):BannerIconContrast {
        val side=bounds.width
        if(side<=0f)return bannerIconContrast(null)
        val center=button.center
        if(center.y<bounds.top || center.y>bounds.top+side)return bannerIconContrast(null)
        val x0=((button.left-bounds.left)/side*GRID).toInt().coerceIn(0,GRID-1)
        val x1=((button.right-bounds.left)/side*GRID).toInt().coerceIn(x0,GRID-1)
        val y0=((button.top-bounds.top)/side*GRID).toInt().coerceIn(0,GRID-1)
        val y1=((button.bottom-bounds.top)/side*GRID).toInt().coerceIn(y0,GRID-1)
        var sum=0f;var low=1f;var high=0f;var n=0
        for(y in y0..y1)for(x in x0..x1){
            val v=luminance[y*GRID+x]
            sum+=v;low=min(low,v);high=max(high,v);n++
        }
        return bannerIconContrast(sum/n.coerceAtLeast(1),high-low)
    }
}

/** Match the square center-cropped cover and its existing vertical artwork fade.
 * The fluid background is approximated as dark; the backing provides contrast
 * even when the live fluid or transition differs from this approximation. */
private fun artworkAlpha(y:Float):Float=when{
    y<.42f->.85f+(.75f-.85f)*(y/.42f)
    y<.78f->.75f+(.25f-.75f)*((y-.42f)/.36f)
    else->.25f*(1f-(y-.78f)/.22f)
}.coerceIn(0f,1f)

private suspend fun sampleBanner(context:Context,record:Record):BannerGrid? {
    val image=if(record.art==0)CoverMemory.load(context,record.artUri) else null
    return withContext(Dispatchers.IO) {
        val owned=if(record.art!=0)BitmapFactory.decodeResource(context.resources,record.art) else null
        val bitmap=owned ?: image?.asAndroidBitmap() ?: return@withContext null
        try {
            val side=min(bitmap.width,bitmap.height)
            if(side<=0)return@withContext null
            val left=(bitmap.width-side)/2f;val top=(bitmap.height-side)/2f
            BannerGrid(FloatArray(GRID*GRID){i->
                val x=(i%GRID+.5f)/GRID;val y=(i/GRID+.5f)/GRID
                val c=Color(bitmap.getPixel((left+x*side).toInt().coerceIn(0,bitmap.width-1),
                    (top+y*side).toInt().coerceIn(0,bitmap.height-1)))
                val alpha=artworkAlpha(y)*c.alpha
                c.luminance()*alpha+.045f*(1f-alpha)
            })
        } finally{owned?.recycle()}
    }
}

private data class BannerContext(val grid:BannerGrid?,val bounds:Rect?)
private val LocalBannerContext=compositionLocalOf{BannerContext(null,null)}

@Composable
internal fun AlbumBannerContrastScope(record:Record?,content:@Composable BoxScope.()->Unit) {
    if(record==null) {
        Box(Modifier.fillMaxSize(),content=content)
        return
    }
    val context=LocalContext.current
    val grid by produceState<BannerGrid?>(null,record?.id,record?.art,record?.artUri) {
        value=null
        value=try{sampleBanner(context,record)}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){null}
    }
    var bounds by remember{mutableStateOf<Rect?>(null)}
    CompositionLocalProvider(LocalBannerContext provides BannerContext(grid,bounds)) {
        Box(Modifier.fillMaxSize().onGloballyPositioned {
            bounds=Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))
        },content=content)
    }
}

private fun contrastColors(style:BannerIconContrast):Pair<Color,Color> =
    (if(style.darkGlyph)Color(0xff101014) else Color.White) to
        (if(style.darkGlyph)Color.White else Color.Black).copy(alpha=style.backingAlpha)

@Composable
internal fun BannerGlassIcon(icon:ImageVector,label:String,modifier:Modifier=Modifier,
    selected:Boolean=false,size:Int=44,onClick:()->Unit) {
    val banner=LocalBannerContext.current
    var bounds by remember{mutableStateOf<Rect?>(null)}
    val style=remember(banner,bounds){
        val frame=banner.bounds;val button=bounds
        if(frame!=null && button!=null)banner.grid?.style(frame,button) ?: bannerIconContrast(null)
        else bannerIconContrast(null)
    }
    val (glyph,backing)=contrastColors(style)
    GlassIcon(icon,label,modifier.onGloballyPositioned{
        bounds=Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))
    },selected=selected,size=size,foregroundOverride=glyph,backingOverride=backing,onClick=onClick)
}

@Composable
internal fun BannerSourceBadge(source:Source) {
    val banner=LocalBannerContext.current
    var bounds by remember{mutableStateOf<Rect?>(null)}
    val style=remember(banner,bounds){
        val frame=banner.bounds;val button=bounds
        if(frame!=null && button!=null)banner.grid?.style(frame,button) ?: bannerIconContrast(null)
        else bannerIconContrast(null)
    }
    val (glyph,backing)=contrastColors(style)
    Box(Modifier.size(40.dp).onGloballyPositioned{
        bounds=Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))
    }.clip(CircleShape).background(backing).glass(20),contentAlignment=Alignment.Center){
        ProviderIcon(source,Modifier.size(22.dp),glyph)
    }
}
