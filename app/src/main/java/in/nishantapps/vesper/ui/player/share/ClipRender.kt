package `in`.nishantapps.vesper.ui.player.share

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.ui.player.*
import `in`.nishantapps.vesper.ui.theme.*
import kotlin.math.*

internal enum class ClipMode(val label:String) { PLAYER("Player"), LYRICS("Lyrics"), BOTH("Player + lyrics") }
internal enum class ClipRatio(val label:String,val w:Int,val h:Int) {
    STORY("9:16",720,1280), SQUARE("1:1",720,720), LANDSCAPE("16:9",1280,720)
}
internal data class ClipCue(val ms:Long,val text:String)
internal fun parseClipLrc(raw:String):List<ClipCue> {
    val stamp=Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    return raw.lineSequence().flatMap { line ->
        val matches=stamp.findAll(line).toList()
        val text=stamp.replace(line,"").trim().take(250)
        matches.asSequence().filter { text.isNotBlank() }.mapNotNull { m ->
            val sec=m.groupValues[2].toInt()
            if(sec>=60)null else ClipCue(m.groupValues[1].toLong()*60000+sec*1000+
                m.groupValues[3].padEnd(3,'0').toLong(),text)
        }
    }.take(5000).sortedBy { it.ms }.toList()
}
internal data class ClipStyle(val song:Record,val layout:PlayerLayout,val background:BackgroundPreferences,
    val motion:Boolean,val lyrics:LyricsAppearance,val mode:ClipMode,val ratio:ClipRatio,
    val startMs:Long,val durationMs:Long,val trackMs:Long,val cues:List<ClipCue>,val energy:List<Float> = emptyList())

/** Export and preview use the identical deterministic canvas. Reuse Vesper's fluid solver,
 * palette selection and vinyl ring proportions instead of a separate visual theme. */
internal class ClipRender(private val config:ClipStyle,private val cover:Bitmap?) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pigment=cover?.let { extractFluidPigment(it.asImageBitmap()) } ?: run {
        val colors=config.song.colors.map { it.toArgb() }.ifEmpty { listOf(0xff252126.toInt()) }.toIntArray()
        FluidPigment(colors,IntArray(144){colors[it*colors.size/144]})
    }
    private val accent=artworkAccent(pigment).toArgb()
    private var fluid=InkFluid().apply { change(pigment) }
    private var last=0L
    private val bg=Bitmap.createBitmap(80,144,Bitmap.Config.ARGB_8888)
    private val frame=Bitmap.createBitmap(config.ratio.w,config.ratio.h,Bitmap.Config.ARGB_8888)
    private val canvas=Canvas(frame)
    private val white=Color.WHITE
    private val muted=0xffbdbbc4.toInt()
    private fun fill(color:Int) { p.shader=null;p.style=Paint.Style.FILL;p.color=color }
    private fun text(t:String,x:Float,y:Float,size:Float,color:Int,bold:Boolean=false,center:Boolean=false,max:Float=400f) {
        fill(color);p.textSize=size;p.typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        p.textAlign=if(center)Paint.Align.CENTER else Paint.Align.LEFT
        val value=android.text.TextUtils.ellipsize(t,TextPaint(p),max,android.text.TextUtils.TruncateAt.END).toString()
        canvas.drawText(value,x,y,p)
    }
    private fun artwork(x:Float,y:Float,size:Float,circle:Boolean,rotation:Float=0f) {
        canvas.save()
        val rect=RectF(x,y,x+size,y+size)
        val clip=Path().apply { if(circle)addOval(rect,Path.Direction.CW) else addRoundRect(rect,18f,18f,Path.Direction.CW) }
        canvas.clipPath(clip);canvas.rotate(rotation,x+size/2,y+size/2)
        fill(accent);canvas.drawRect(rect,p)
        cover?.let { image ->
            val n=min(image.width,image.height);val l=(image.width-n)/2;val t=(image.height-n)/2
            canvas.drawBitmap(image,Rect(l,t,l+n,t+n),rect,p)
        }
        canvas.restore()
    }
    private fun disc(x:Float,y:Float,size:Float,pos:Long,elapsed:Long) {
        val cx=x+size/2;val cy=y+size/2;val r=size*.407f
        fill(accent);p.shader=RadialGradient(cx,cy,size*.5f,intArrayOf(accent,Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,size*.5f,p)
        fill(0xff111116.toInt());canvas.drawCircle(cx,cy,r,p)
        p.style=Paint.Style.STROKE;p.strokeWidth=1f
        for(i in 0..59){p.color=if(i%3==0)0xff343039.toInt() else 0xff201e25.toInt();canvas.drawCircle(cx,cy,r*(.49f+i*.0082f),p)}
        artwork(cx-size*.215f,cy-size*.215f,size*.43f,true,(elapsed/1000f*18f)%360f)
        fill(0xff18151b.toInt());canvas.drawCircle(cx,cy,4f,p)
        val ring=size*VINYL_SEEK_RADIUS_FRACTION
        p.style=Paint.Style.STROKE;p.strokeWidth=3f;p.color=0x55ffffff;canvas.drawCircle(cx,cy,ring,p)
        p.color=accent;p.strokeCap=Paint.Cap.ROUND
        val f=(pos.toFloat()/config.trackMs.coerceAtLeast(1)).coerceIn(0f,1f)
        canvas.drawArc(RectF(cx-ring,cy-ring,cx+ring,cy+ring),-90f,f*360,false,p)
        fill(white);val a=(f*2*PI-PI/2).toFloat();canvas.drawCircle(cx+ring*cos(a),cy+ring*sin(a),5f,p)
    }
    private fun lyric(pos:Long,left:Float,top:Float,width:Float,height:Float,focused:Boolean) {
        val index=config.cues.indexOfLast { it.ms<=pos }
        val align=when(config.lyrics.alignment) {
            LyricAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            LyricAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
            LyricAlignment.AUTO -> if(focused)Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
            else -> Layout.Alignment.ALIGN_NORMAL
        }
        val highlight=config.lyrics.highlight.color(androidx.compose.ui.graphics.Color.White,androidx.compose.ui.graphics.Color(accent)).toArgb()
        canvas.save();canvas.clipRect(left,top,left+width,top+height)
        var y=top+12
        val indices=if(focused)listOf(index,index+1) else listOf(index-1,index,index+1,index+2)
        for(i in indices) {
            val cue=config.cues.getOrNull(i) ?: continue
            val active=i==index
            val tp=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color=if(active)highlight else 0x79ffffff
                textSize=(config.lyrics.size+(if(focused)5 else 0))*1.1f
                typeface=Typeface.create(config.lyrics.font.androidFamily,Typeface.BOLD)
                if(!active && config.lyrics.blur>0f)maskFilter=BlurMaskFilter(config.lyrics.blur,BlurMaskFilter.Blur.NORMAL)
            }
            val l=StaticLayout.Builder.obtain(cue.text,0,cue.text.length,tp,width.toInt().coerceAtLeast(1))
                .setAlignment(align).setIncludePad(false).setMaxLines(3).build()
            canvas.save();canvas.translate(left,y);l.draw(canvas);canvas.restore();y+=l.height+20f
        }
        canvas.restore()
    }
    fun render(elapsed:Long):Bitmap {
        val t=elapsed.coerceIn(0,config.durationMs)
        if(t<last){fluid=InkFluid().apply{change(pigment)};last=0}
        if(config.background.mode.fluid) {
            if(config.motion)while(last+25L<=t){
                val beat=config.energy.getOrElse((last/50).toInt()){0f}
                fluid.advance(.025f,beat);last+=25L
            }
            val colors=fluid.pixels()
            if(config.background.mode==BackgroundMode.DARK_LIQUID)for(i in colors.indices)colors[i]=darkLiquidColor(colors[i])
            bg.setPixels(colors,0,80,0,0,80,144)
            fill(white);canvas.drawBitmap(bg,null,RectF(0f,0f,frame.width.toFloat(),frame.height.toFloat()),p)
        } else {
            val colors=staticBackgroundColors(config.background,pigment).map{it.toArgb()}.toIntArray()
            fill(colors.firstOrNull()?:0xff252333.toInt())
            if(colors.size>1){
                val a=config.background.angle*PI/180;val dx=cos(a).toFloat();val dy=sin(a).toFloat()
                val w=frame.width.toFloat();val h=frame.height.toFloat();val e=(abs(dx)*w+abs(dy)*h)/2
                p.shader=LinearGradient(w/2-dx*e,h/2-dy*e,w/2+dx*e,h/2+dy*e,colors,null,Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f,0f,frame.width.toFloat(),frame.height.toFloat(),p);p.shader=null
        }
        canvas.save()
        val scale=min(frame.width/400f,frame.height/700f)
        canvas.translate((frame.width-400*scale)/2,(frame.height-700*scale)/2);canvas.scale(scale,scale)
        val pos=config.startMs+t
        val showLyrics=config.layout==PlayerLayout.IMMERSIVE || config.mode==ClipMode.LYRICS || (config.mode==ClipMode.BOTH && t>=config.durationMs/2)
        text("VESPER",200f,34f,13f,white,true,true)
        if(showLyrics) {
            artwork(24f,58f,60f,false)
            text(config.song.title,98f,83f,20f,white,true,max=270f)
            text(config.song.artist,98f,105f,14f,muted,max=270f)
            lyric(pos,28f,153f,344f,365f,config.layout==PlayerLayout.IMMERSIVE)
        } else {
            if(config.layout==PlayerLayout.VINYL)disc(22f,90f,356f,pos,t)
            else artwork(40f,100f,320f,false)
            text(config.song.title,24f,481f,34f,white,max=352f)
            text(config.song.artist,24f,510f,17f,muted,max=352f)
        }
        if(config.layout!=PlayerLayout.VINYL || showLyrics) {
            fill(0x55ffffff);canvas.drawRoundRect(25f,547f,375f,551f,3f,3f,p)
            fill(accent);canvas.drawRoundRect(25f,547f,25f+350f*(pos.toFloat()/config.trackMs.coerceAtLeast(1)).coerceIn(0f,1f),551f,3f,3f,p)
        }
        fun clock(ms:Long)="%d:%02d".format(ms/60000,ms/1000%60)
        text(clock(pos),25f,573f,13f,muted);text(clock(config.trackMs),375f,573f,13f,muted,center=true,max=60f)
        fill(0x35ffffff);canvas.drawCircle(200f,622f,32f,p)
        fill(white);canvas.drawRoundRect(191f,608f,197f,636f,2f,2f,p);canvas.drawRoundRect(203f,608f,209f,636f,2f,2f,p)
        fill(white)
        for((x,next) in listOf(112f to false,288f to true)) {
            val d=if(next)1f else -1f
            val path=Path().apply{moveTo(x-d*9,612f);lineTo(x+d*7,622f);lineTo(x-d*9,632f);close()}
            canvas.drawPath(path,p);canvas.drawRect(x+d*9-1.5f,612f,x+d*9+1.5f,632f,p)
        }
        text("Music, in your hands.",200f,685f,11f,muted,center=true)
        canvas.restore()
        return frame
    }
}
