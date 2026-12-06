package com.afterglow.recordroom

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Native vectors from the original Afterglow demo; no icon library needed.
object RecordIcons {
    private fun icon(name: String, viewport: Float = 24f, vararg parts: Pair<String, Boolean>): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, viewport, viewport)
        parts.forEach { (data, filled) ->
            b.addPath(pathData = PathParser().parsePathString(data).toNodes(),
                fill = if (filled) SolidColor(Color.White) else null,
                stroke = if (filled) null else SolidColor(Color.White),
                strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return b.build()
    }

    val Logo by lazy { icon("Logo", 32f, "M16 2c0 7.7 6.3 14 14 14-7.7 0-14 6.3-14 14C16 22.3 9.7 16 2 16 9.7 16 16 9.7 16 2Z" to true, "M24.0,6.0 A2.0,2.0 0 1 0 28.0,6.0 A2.0,2.0 0 1 0 24.0,6.0 Z" to true ) }
    val Home by lazy { icon("Home", 24f, "m3 10 9-7 9 7v9a2 2 0 0 1-2 2h-4v-7H9v7H5a2 2 0 0 1-2-2Z" to false ) }
    val Search by lazy { icon("Search", 24f, "M4.000000000000001,10.8 A6.8,6.8 0 1 0 17.6,10.8 A6.8,6.8 0 1 0 4.000000000000001,10.8 Z" to false, "m16 16 5 5" to false ) }
    val Library by lazy { icon("Library", 24f, "M4 4v16M9 4v16M14 5l6 14" to false ) }
    val Play by lazy { icon("Play", 24f, "m8 4 12 8-12 8Z" to true ) }
    val Pause by lazy { icon("Pause", 24f, "M7 5h4v14H7zm7 0h4v14h-4z" to true ) }
    val Next by lazy { icon("Next", 24f, "m5 5 12 7-12 7zM18 5h2v14h-2z" to true ) }
    val Previous by lazy { icon("Previous", 24f, "m19 5-12 7 12 7zM4 5h2v14H4z" to true ) }
    val Heart by lazy { icon("Heart", 24f, "M20.8 9c0 4.5-8.8 9.5-8.8 9.5S3.2 13.5 3.2 9a4.5 4.5 0 0 1 8.8-1.3A4.5 4.5 0 0 1 20.8 9Z" to false ) }
    val Chevron by lazy { icon("Chevron", 24f, "m9 5 7 7-7 7" to false ) }
    val Down by lazy { icon("Down", 24f, "m5 9 7 7 7-7" to false ) }
    val More by lazy { icon("More", 24f, "M3.5,12.0 A1.5,1.5 0 1 0 6.5,12.0 A1.5,1.5 0 1 0 3.5,12.0 Z" to true, "M10.5,12.0 A1.5,1.5 0 1 0 13.5,12.0 A1.5,1.5 0 1 0 10.5,12.0 Z" to true, "M17.5,12.0 A1.5,1.5 0 1 0 20.5,12.0 A1.5,1.5 0 1 0 17.5,12.0 Z" to true ) }
    val Shuffle by lazy { icon("Shuffle", 24f, "m17 4 4 4-4 4M3 17h2c6 0 6-9 12-9h4M17 12l4 4-4 4M3 7h2c2 0 3.2 1.3 4.3 3M14 14c1.2 1.4 2.1 2 4 2h3" to false ) }
    val Repeat by lazy { icon("Repeat", 24f, "m17 2 4 4-4 4M3 10V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 14v1a3 3 0 0 1-3 3H3" to false ) }
    val Close by lazy { icon("Close", 24f, "m6 6 12 12M18 6 6 18" to false ) }
    val Spotify by lazy { icon("Spotify", 24f, "M12 0C5.4 0 0 5.4 0 12s5.4 12 12 12 12-5.4 12-12S18.66 0 12 0zm5.521 17.34c-.24.359-.66.48-1.021.24-2.82-1.74-6.36-2.101-10.561-1.141-.418.122-.779-.179-.899-.539-.12-.421.18-.78.54-.9 4.56-1.021 8.52-.6 11.64 1.32.42.18.479.659.301 1.02zm1.44-3.3c-.301.42-.841.6-1.262.3-3.239-1.98-8.159-2.58-11.939-1.38-.479.12-1.02-.12-1.14-.6-.12-.48.12-1.021.6-1.141C9.6 9.9 15 10.561 18.72 12.84c.361.181.54.78.241 1.2zm.12-3.36C15.24 8.4 8.82 8.16 5.16 9.301c-.6.179-1.2-.181-1.38-.721-.18-.601.18-1.2.72-1.381 4.26-1.26 11.28-1.02 15.721 1.621.539.3.719 1.02.419 1.56-.299.421-1.02.599-1.559.3z" to true ) }
    val YouTube by lazy { icon("YouTube", 24f, "M12 0C5.376 0 0 5.376 0 12s5.376 12 12 12 12-5.376 12-12S18.624 0 12 0zm0 19.104c-3.924 0-7.104-3.18-7.104-7.104S8.076 4.896 12 4.896s7.104 3.18 7.104 7.104-3.18 7.104-7.104 7.104zm0-13.332c-3.432 0-6.228 2.796-6.228 6.228S8.568 18.228 12 18.228s6.228-2.796 6.228-6.228S15.432 5.772 12 5.772zM9.684 15.54V8.46L15.816 12l-6.132 3.54z" to true ) }
    val Album by lazy { icon("Album",24f,"M12 2 A10 10 0 1 1 12 22 A10 10 0 1 1 12 2 M12 9 A3 3 0 1 1 12 15 A3 3 0 1 1 12 9" to false ) }
    val Note by lazy { icon("Note",24f,"M10 17V4l9-2v12M6 17a3.5 2.5 0 1 0 7 0a3.5 2.5 0 1 0-7 0M15 14a3.5 2.5 0 1 0 7 0a3.5 2.5 0 1 0-7 0" to false ) }
    val Lyrics by lazy { icon("Lyrics",24f,"M5 4h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-8l-5 3v-3H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z M7 9h10 M7 13h7" to false) }
    val Queue by lazy { icon("Queue",24f,"M5 6h14M5 12h14M5 18h9" to false) }
    val Add by lazy { icon("Add",24f,"M12 5V19 M5 12H19" to false ) }
    val Equalizer by lazy { icon("Equalizer",24f,"M5 10V19 M10 4V19 M15 7V19 M20 12V19" to false ) }
    val File by lazy { icon("File",24f,"M4 7h7l2 2h7v10H4Z M4 7V5h7l2 2h7v2" to false ) }
    val Image by lazy { icon("Image",24f,"M4 4h16v16H4Z M4 16l5-5 4 4 2-2 5 5 M15 8h.1" to false ) }
}
