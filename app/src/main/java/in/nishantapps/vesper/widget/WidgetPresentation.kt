package `in`.nishantapps.vesper.widget

import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import `in`.nishantapps.vesper.ui.player.PlayerLayout

internal enum class WidgetPresentation(val full:Boolean=false,val artwork:Boolean=true,val progress:Boolean=false,
    val artist:Boolean=false,val transport:Boolean=false) {
    TINY(artwork=false), SQUARE, COMPACT, CAPSULE(artist=true),
    ARTWORK(progress=true,artist=true,transport=true),
    VINYL(true,true,true,true,true), CLASSIC(true,true,true,true,true), IMMERSIVE(true,true,true,true,true)
}

/** Choose by usable dp, not launcher grid counts. Prefer the selected mini style,
 * but gracefully fall back when a particular layout cannot fit. */
internal fun widgetPresentation(width:Int,height:Int,mini:MiniPlayerStyle,player:PlayerLayout):WidgetPresentation {
    if(width>=216 && height>=224)return when(player) {
        PlayerLayout.VINYL -> WidgetPresentation.VINYL
        PlayerLayout.CLASSIC -> WidgetPresentation.CLASSIC
        PlayerLayout.IMMERSIVE -> WidgetPresentation.IMMERSIVE
    }
    if(width<156)return if(height>=100)WidgetPresentation.SQUARE else WidgetPresentation.TINY
    return when(mini) {
        MiniPlayerStyle.COMPACT -> WidgetPresentation.COMPACT
        MiniPlayerStyle.CAPSULE -> if(width>=218 && height>=60)WidgetPresentation.CAPSULE else WidgetPresentation.COMPACT
        MiniPlayerStyle.ARTWORK -> when {
            width>=240 && height>=140 -> WidgetPresentation.ARTWORK
            width>=218 && height>=60 -> WidgetPresentation.CAPSULE
            else -> WidgetPresentation.COMPACT
        }
    }
}

internal enum class WidgetLyricsMode {
    OFF, FOCUS, FULL;
    companion object {
        fun resolve(saved:String?,player:PlayerLayout):WidgetLyricsMode {
            val value=entries.firstOrNull{it.name==saved}
                ?: if(player==PlayerLayout.IMMERSIVE)FOCUS else OFF
            return if(player!=PlayerLayout.IMMERSIVE && value==FOCUS)FULL else value
        }
        fun next(current:WidgetLyricsMode,player:PlayerLayout):WidgetLyricsMode =
            if(player==PlayerLayout.IMMERSIVE)when(current){
                OFF->FOCUS
                FOCUS->FULL
                FULL->OFF
            } else if(current==OFF)FULL else OFF
    }
}
