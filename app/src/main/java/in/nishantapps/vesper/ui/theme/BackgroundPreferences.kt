package `in`.nishantapps.vesper.ui.theme



import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

internal enum class BackgroundMode(val label:String,val description:String) {
    LIQUID("Liquid","Original artwork-reactive fluid"),
    DARK_LIQUID("Dark Liquid","Deeper shades of the same artwork colors"),
    MONO("Artwork monochrome","One dominant color from the current cover"),
    SOLID("Custom solid","Choose your own background color"),
    GRADIENT("Custom gradient","Blend as many colors as you like");
    val fluid get()=this==LIQUID || this==DARK_LIQUID
}

internal data class BackgroundPreferences(
    val mode:BackgroundMode=BackgroundMode.LIQUID,
    val solid:Int=0xff252333.toInt(),
    val gradient:List<Int> = listOf(0xff34435b.toInt(),0xff241c35.toInt(),0xff101016.toInt()),
    val angle:Int=135,
    val fullRefraction:Boolean=false
) {
    fun encode():String=JSONObject().put("mode",mode.name).put("solid",solid)
        .put("gradient",JSONArray(gradient)).put("angle",angle).put("full_refraction",fullRefraction).toString()
    companion object {
        fun decode(raw:String?):BackgroundPreferences {
            val defaults=BackgroundPreferences()
            return runCatching {
                if(raw==null)return defaults
                val doc=JSONObject(raw)
                val mode=runCatching { BackgroundMode.valueOf(doc.optString("mode")) }.getOrDefault(defaults.mode)
                val array=doc.optJSONArray("gradient")
                val gradient=if(array==null)emptyList() else (0 until array.length()).mapNotNull {
                    (array.opt(it) as? Number)?.toInt()?.or(0xff000000.toInt())
                }
                BackgroundPreferences(mode,doc.optInt("solid",defaults.solid) or 0xff000000.toInt(),
                    gradient.takeIf { it.size>=2 } ?: defaults.gradient,doc.optInt("angle",defaults.angle).coerceIn(0,360),doc.optBoolean("full_refraction",false))
            }.getOrDefault(defaults)
        }
    }
}

internal fun parseBackgroundHex(value:String):Int? {
    val text=value.trim().removePrefix("#")
    return text.takeIf { it.length==6 && it.all { c->c in '0'..'9' || c.lowercaseChar() in 'a'..'f' } }
        ?.toLongOrNull(16)?.toInt()?.or(0xff000000.toInt())
}
internal fun backgroundHex(value:Int):String = "#%06X".format(value and 0xffffff)

/** Same RGB ratios (hue); bright pigments receive stronger compression than dark ones. */
internal fun darkLiquidColor(argb:Int,amount:Float=1f):Int {
    val r=argb shr 16 and 255;val g=argb shr 8 and 255;val b=argb and 255
    val peak=maxOf(r,g,b)/255f
    val scale=1f-amount.coerceIn(0f,1f)*(1f-1f/(1f+2.4f*peak))
    return 0xff000000.toInt() or ((r*scale).roundToInt() shl 16) or
        ((g*scale).roundToInt() shl 8) or (b*scale).roundToInt()
}

/** Keep custom hues intact, adding only the black scrim needed for the dark UI. */
internal fun readableBackground(value:Int):Color {
    val color=Color(value).copy(alpha=1f)
    if(color.luminance()<=.09f)return color
    var lo=0f;var hi=1f
    repeat(16) {
        val mid=(lo+hi)/2f
        if(lerp(color,Color.Black,mid).luminance()>.09f)lo=mid else hi=mid
    }
    return lerp(color,Color.Black,hi)
}

internal fun staticBackgroundColors(prefs:BackgroundPreferences,pigment:FluidPigment?):List<Color> =
    when(prefs.mode) {
        BackgroundMode.MONO -> listOf(readableBackground(pigment?.colors?.firstOrNull() ?: 0xff252333.toInt()))
        BackgroundMode.SOLID -> listOf(readableBackground(prefs.solid))
        BackgroundMode.GRADIENT -> prefs.gradient.map(::readableBackground)
        else -> emptyList()
    }
