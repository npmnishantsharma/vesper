package `in`.nishantapps.vesper.widget

import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import org.junit.Assert.*
import org.junit.Test

class WidgetPresentationTest {
    @Test fun smallWidgetsFollowSelectedStyleWhenRoomAllows() {
        assertEquals(WidgetPresentation.CAPSULE,widgetPresentation(300,80,MiniPlayerStyle.CAPSULE,PlayerLayout.VINYL))
        assertEquals(WidgetPresentation.COMPACT,widgetPresentation(300,80,MiniPlayerStyle.COMPACT,PlayerLayout.VINYL))
        assertEquals(WidgetPresentation.ARTWORK,widgetPresentation(300,160,MiniPlayerStyle.ARTWORK,PlayerLayout.VINYL))
    }
    @Test fun largeWidgetsFollowPlayerLayout() {
        for(mini in MiniPlayerStyle.entries) {
            assertEquals(WidgetPresentation.VINYL,widgetPresentation(300,300,mini,PlayerLayout.VINYL))
            assertEquals(WidgetPresentation.CLASSIC,widgetPresentation(300,300,mini,PlayerLayout.CLASSIC))
            assertEquals(WidgetPresentation.IMMERSIVE,widgetPresentation(300,300,mini,PlayerLayout.IMMERSIVE))
        }
    }
    @Test fun narrowAndShortWidgetsFallBackWithoutClipping() {
        assertEquals(WidgetPresentation.TINY,widgetPresentation(110,55,MiniPlayerStyle.ARTWORK,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetPresentation.SQUARE,widgetPresentation(110,120,MiniPlayerStyle.ARTWORK,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetPresentation.COMPACT,widgetPresentation(170,80,MiniPlayerStyle.ARTWORK,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetPresentation.CAPSULE,widgetPresentation(300,90,MiniPlayerStyle.ARTWORK,PlayerLayout.IMMERSIVE))
    }
    @Test fun lyricsFollowImmersiveDefaultAndPerWidgetOverride() {
        assertEquals(WidgetLyricsMode.FOCUS,WidgetLyricsMode.resolve(null,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetLyricsMode.OFF,WidgetLyricsMode.resolve(null,PlayerLayout.CLASSIC))
        assertEquals(WidgetLyricsMode.OFF,WidgetLyricsMode.resolve("OFF",PlayerLayout.IMMERSIVE))
        assertEquals(WidgetLyricsMode.FULL,WidgetLyricsMode.next(WidgetLyricsMode.FOCUS,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetLyricsMode.OFF,WidgetLyricsMode.next(WidgetLyricsMode.FULL,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetLyricsMode.FOCUS,WidgetLyricsMode.next(WidgetLyricsMode.OFF,PlayerLayout.IMMERSIVE))
        assertEquals(WidgetLyricsMode.FULL,WidgetLyricsMode.next(WidgetLyricsMode.OFF,PlayerLayout.VINYL))
    }
}
