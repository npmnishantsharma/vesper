package `in`.nishantapps.vesper.ui.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign

internal enum class LyricFont(val label:String,val androidFamily:String) {
    SANS("Sans","sans-serif"), SERIF("Serif","serif"), MONO("Mono","monospace");
    val family:FontFamily get()=when(this) {
        SANS->FontFamily.SansSerif
        SERIF->FontFamily.Serif
        MONO->FontFamily.Monospace
    }
}

internal enum class LyricAlignment(val label:String) {
    AUTO("Auto"), START("Start"), CENTER("Center"), END("End");
    fun resolve(focused:Boolean):TextAlign=when(this) {
        AUTO->if(focused)TextAlign.Center else TextAlign.Start
        START->TextAlign.Start
        CENTER->TextAlign.Center
        END->TextAlign.End
    }
}

internal enum class LyricHighlight(val label:String,val argb:Int?) {
    WHITE("Original",null), ARTWORK("Artwork",null),
    GOLD("Gold",0xffffd58b.toInt()), ROSE("Rose",0xffffb4ca.toInt()),
    BLUE("Ice blue",0xffaad9ff.toInt()), MINT("Mint",0xffa7ebd5.toInt());
    fun color(ink:Color,accent:Color):Color=when(this) {
        WHITE->ink
        ARTWORK->accent
        else->Color(argb!!)
    }
}

/** Simple, version-tolerant storage with no network or timing settings. */
internal data class LyricsAppearance(
    val font:LyricFont=LyricFont.SANS,
    val size:Int=29,
    val alignment:LyricAlignment=LyricAlignment.AUTO,
    val blurTenths:Int=16,
    val highlight:LyricHighlight=LyricHighlight.WHITE,
    val showTranslation:Boolean=false,
    val showRomanization:Boolean=false,
    val showBackground:Boolean=true
) {
    val blur get()=blurTenths/10f
    fun focusedSize(short:Boolean)=if(short)(size-5).coerceAtLeast(16) else size+5
    fun encode()=listOf(font.name,size.toString(),alignment.name,blurTenths.toString(),highlight.name,showTranslation.toString(),showRomanization.toString(),showBackground.toString()).joinToString("|")
    companion object {
        fun decode(raw:String?):LyricsAppearance {
            val p=raw.orEmpty().split('|')
            return LyricsAppearance(
                LyricFont.entries.firstOrNull{it.name==p.getOrNull(0)} ?: LyricFont.SANS,
                (p.getOrNull(1)?.toIntOrNull() ?: 29).coerceIn(20,40),
                LyricAlignment.entries.firstOrNull{it.name==p.getOrNull(2)} ?: LyricAlignment.AUTO,
                (p.getOrNull(3)?.toIntOrNull() ?: 16).coerceIn(0,40),
                LyricHighlight.entries.firstOrNull{it.name==p.getOrNull(4)} ?: LyricHighlight.WHITE,
                p.getOrNull(5)=="true",p.getOrNull(6)=="true",p.getOrNull(7)!="false"
            )
        }
    }
}
