package `in`.nishantapps.vesper.ui.theme



import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.sqrt

/** Neutral fallback when there is no usable song artwork. */
internal val NeutralArtworkAccent=Color(0xffc1c4cf)

/**
 * Select a prominent chromatic hue from the existing artwork samples.
 * Weighted bins avoid choosing a single bright outlier over a main cover color.
 * Lighten dark colors toward white only as much as needed for readable dark UI.
 */
internal fun artworkAccent(pigment:FluidPigment?):Color {
    if(pigment==null || pigment.colors.isEmpty()) return NeutralArtworkAccent
    val counts=IntArray(4096)
    fun bin(value:Int)=((value shr 20 and 15) shl 8) or ((value shr 12 and 15) shl 4) or (value shr 4 and 15)
    pigment.map.forEach { counts[bin(it)]++ }
    fun score(value:Int):Float {
        val c=Color(value)
        val high=maxOf(c.red,c.green,c.blue)
        val low=minOf(c.red,c.green,c.blue)
        val chroma=high-low
        return chroma*(.45f+.55f*sqrt(counts[bin(value)].toFloat()/pigment.map.size.coerceAtLeast(1)))*
            (.45f+.55f*high)
    }
    val candidate=Color(pigment.colors.maxByOrNull(::score) ?: pigment.colors.first()).copy(alpha=1f)
    val chroma=maxOf(candidate.red,candidate.green,candidate.blue)-minOf(candidate.red,candidate.green,candidate.blue)
    val raw=if(chroma<.035f) Color(pigment.colors.first()).copy(alpha=1f) else candidate
    // Dark covers get a readable lighter shade of their own hue, not a fixed peach.
    if(raw.luminance()>=.42f) return raw
    var low=0f
    var high=1f
    repeat(15) {
        val mid=(low+high)/2
        if(lerp(raw,Color.White,mid).luminance()<.42f)low=mid else high=mid
    }
    return lerp(raw,Color.White,high)
}

/** Keep the thumb visually separated from the matching colored track. */
internal fun artworkTrackColor(accent:Color):Color = lerp(accent,Color.Black,.48f)
internal fun artworkThumbColor(accent:Color):Color = lerp(accent,Color.White,.24f)
