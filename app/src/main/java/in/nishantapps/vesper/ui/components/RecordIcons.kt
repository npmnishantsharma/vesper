package `in`.nishantapps.vesper.ui.components



import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Native vectors from the original Vesper demo; no icon library needed.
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

    // Official Google Material Symbols Rounded SVG paths (Apache-2.0).
    // Original viewBox is 0 -960 960 960; translate to Compose coordinates.
    private fun materialSymbol(name:String,vararg paths:String): ImageVector {
        val b=ImageVector.Builder(name,24.dp,24.dp,960f,960f)
        b.addGroup(translationY=960f)
        paths.forEach { path -> b.addPath(pathData=PathParser().parsePathString(path).toNodes(),fill=SolidColor(Color.White)) }
        b.clearGroup()
        return b.build()
    }

    val Settings by lazy { materialSymbol("settings","M433-80q-27 0-46.5-18T363-142l-9-66q-13-5-24.5-12T307-235l-62 26q-25 11-50 2t-39-32l-47-82q-14-23-8-49t27-43l53-40q-1-7-1-13.5v-27q0-6.5 1-13.5l-53-40q-21-17-27-43t8-49l47-82q14-23 39-32t50 2l62 26q11-8 23-15t24-12l9-66q4-26 23.5-44t46.5-18h94q27 0 46.5 18t23.5 44l9 66q13 5 24.5 12t22.5 15l62-26q25-11 50-2t39 32l47 82q14 23 8 49t-27 43l-53 40q1 7 1 13.5v27q0 6.5-2 13.5l53 40q21 17 27 43t-8 49l-48 82q-14 23-39 32t-50-2l-60-26q-11 8-23 15t-24 12l-9 66q-4 26-23.5 44T527-80h-94Zm7-80h79l14-106q31-8 57.5-23.5T639-327l99 41 39-68-86-65q5-14 7-29.5t2-31.5q0-16-2-31.5t-7-29.5l86-65-39-68-99 42q-22-23-48.5-38.5T533-694l-13-106h-79l-14 106q-31 8-57.5 23.5T321-633l-99-41-39 68 86 64q-5 15-7 30t-2 32q0 16 2 31t7 30l-86 65 39 68 99-42q22 23 48.5 38.5T427-266l13 106Zm42-180q58 0 99-41t41-99q0-58-41-99t-99-41q-59 0-99.5 41T342-480q0 58 40.5 99t99.5 41Zm-2-140Z") }
    val AddWidget by lazy { materialSymbol("add","M440-440H240q-17 0-28.5-11.5T200-480q0-17 11.5-28.5T240-520h200v-200q0-17 11.5-28.5T480-760q17 0 28.5 11.5T520-720v200h200q17 0 28.5 11.5T760-480q0 17-11.5 28.5T720-440H520v200q0 17-11.5 28.5T480-200q-17 0-28.5-11.5T440-240v-200Z") }
    val Done by lazy { materialSymbol("check","m382-354 339-339q12-12 28-12t28 12q12 12 12 28.5T777-636L410-268q-12 12-28 12t-28-12L182-440q-12-12-11.5-28.5T183-497q12-12 28.5-12t28.5 12l142 143Z") }
    val History by lazy { materialSymbol("history","M480-120q-126 0-223-76.5T131-392q-4-15 6-27.5t27-14.5q16-2 29 6t18 24q24 90 99 147t170 57q117 0 198.5-81.5T760-480q0-117-81.5-198.5T480-760q-69 0-129 32t-101 88h70q17 0 28.5 11.5T360-600q0 17-11.5 28.5T320-560H160q-17 0-28.5-11.5T120-600v-160q0-17 11.5-28.5T160-800q17 0 28.5 11.5T200-760v54q51-64 124.5-99T480-840q75 0 140.5 28.5t114 77q48.5 48.5 77 114T840-480q0 75-28.5 140.5t-77 114q-48.5 48.5-114 77T480-120Zm40-376 100 100q11 11 11 28t-11 28q-11 11-28 11t-28-11L452-452q-6-6-9-13.5t-3-15.5v-159q0-17 11.5-28.5T480-680q17 0 28.5 11.5T520-640v144Z") }
    val ListView by lazy { materialSymbol("view_list","M120-280v-400q0-33 23.5-56.5T200-760h560q33 0 56.5 23.5T840-680v400q0 33-23.5 56.5T760-200H200q-33 0-56.5-23.5T120-280Zm80-320h80v-80h-80v80Zm160 0h400v-80H360v80Zm0 160h400v-80H360v80Zm0 160h400v-80H360v80Zm-160 0h80v-80h-80v80Zm0-160h80v-80h-80v80Z") }
    val GridView by lazy { materialSymbol("grid_view","M200-520q-33 0-56.5-23.5T120-600v-160q0-33 23.5-56.5T200-840h160q33 0 56.5 23.5T440-760v160q0 33-23.5 56.5T360-520H200Zm0 400q-33 0-56.5-23.5T120-200v-160q0-33 23.5-56.5T200-440h160q33 0 56.5 23.5T440-360v160q0 33-23.5 56.5T360-120H200Zm400-400q-33 0-56.5-23.5T520-600v-160q0-33 23.5-56.5T600-840h160q33 0 56.5 23.5T840-760v160q0 33-23.5 56.5T760-520H600Zm0 400q-33 0-56.5-23.5T520-200v-160q0-33 23.5-56.5T600-440h160q33 0 56.5 23.5T840-360v160q0 33-23.5 56.5T760-120H600ZM200-600h160v-160H200v160Zm400 0h160v-160H600v160Zm0 400h160v-160H600v160Zm-400 0h160v-160H200v160Zm400-400Zm0 240Zm-240 0Zm0-240Z") }
    val Back by lazy { materialSymbol("arrow_back","m313-440 196 196q12 12 11.5 28T508-188q-12 11-28 11.5T452-188L188-452q-6-6-8.5-13t-2.5-15q0-8 2.5-15t8.5-13l264-264q11-11 27.5-11t28.5 11q12 12 12 28.5T508-715L313-520h447q17 0 28.5 11.5T800-480q0 17-11.5 28.5T760-440H313Z") }
    val Logo by lazy { icon("Logo", 32f, "M16 2c0 7.7 6.3 14 14 14-7.7 0-14 6.3-14 14C16 22.3 9.7 16 2 16 9.7 16 16 9.7 16 2Z" to true, "M24.0,6.0 A2.0,2.0 0 1 0 28.0,6.0 A2.0,2.0 0 1 0 24.0,6.0 Z" to true ) }
    val Home by lazy { icon("Home", 24f, "m3 10 9-7 9 7v9a2 2 0 0 1-2 2h-4v-7H9v7H5a2 2 0 0 1-2-2Z" to false ) }
    val Search by lazy { materialSymbol("search","M380-320q-109 0-184.5-75.5T120-580q0-109 75.5-184.5T380-840q109 0 184.5 75.5T640-580q0 44-14 83t-38 69l224 224q11 11 11 28t-11 28q-11 11-28 11t-28-11L532-372q-30 24-69 38t-83 14Zm0-80q75 0 127.5-52.5T560-580q0-75-52.5-127.5T380-760q-75 0-127.5 52.5T200-580q0 75 52.5 127.5T380-400Z") }
    val Library by lazy { icon("Library", 24f, "M4 4v16M9 4v16M14 5l6 14" to false ) }
    val Play by lazy { icon("Play",24f,"M8 5.1Q8 4 9 4.6L20 11Q21.6 12 20 13L9 19.4Q8 20 8 18.9Z" to true) }
    val Pause by lazy { icon("Pause",24f,"M6.5 4H9.5Q10.5 4 10.5 5V19Q10.5 20 9.5 20H6.5Q5.5 20 5.5 19V5Q5.5 4 6.5 4Z M14.5 4H17.5Q18.5 4 18.5 5V19Q18.5 20 17.5 20H14.5Q13.5 20 13.5 19V5Q13.5 4 14.5 4Z" to true) }
    val Next by lazy { icon("Next",24f,"M5 5.2Q5 4 6.1 4.7L16 11Q17.5 12 16 13L6.1 19.3Q5 20 5 18.8Z M18 5Q18 4 19 4H20Q21 4 21 5V19Q21 20 20 20H19Q18 20 18 19Z" to true) }
    val Previous by lazy { icon("Previous",24f,"M19 5.2Q19 4 17.9 4.7L8 11Q6.5 12 8 13L17.9 19.3Q19 20 19 18.8Z M3 5Q3 4 4 4H5Q6 4 6 5V19Q6 20 5 20H4Q3 20 3 19Z" to true) }
    val Heart by lazy { materialSymbol("favorite","M480-147q-14 0-28.5-5T426-168l-69-63q-106-97-191.5-192.5T80-634q0-94 63-157t157-63q53 0 100 22.5t80 61.5q33-39 80-61.5T660-854q94 0 157 63t63 157q0 115-85 211T602-230l-68 62q-11 11-25.5 16t-28.5 5Zm-38-543q-29-41-62-62.5T300-774q-60 0-100 40t-40 100q0 52 37 110.5T285.5-410q51.5 55 106 103t88.5 79q34-31 88.5-79t106-103Q726-465 763-523.5T800-634q0-60-40-100t-100-40q-47 0-80 21.5T518-690q-7 10-17 15t-21 5q-11 0-21-5t-17-15Zm38 189Z") }
    val HeartFilled by lazy { icon("HeartFilled",24f,"M12 21C10 19.5 3 14 3 8.5C3 3 9 2 12 6C15 2 21 3 21 8.5C21 14 14 19.5 12 21Z" to true) }
    val Share by lazy { icon("Share",24f,"M12 15V3 M7 8L12 3 17 8 M5 12V20Q5 21 6 21H18Q19 21 19 20V12" to false) }
    val Radio by lazy { icon("Radio",24f,"M12 10A2 2 0 1 0 12 14A2 2 0 1 0 12 10Z M8 6A7.2 7.2 0 0 0 8 18 M16 6A7.2 7.2 0 0 1 16 18 M4.5 3A11.5 11.5 0 0 0 4.5 21 M19.5 3A11.5 11.5 0 0 1 19.5 21" to false) }
    val PlaylistAdd by lazy { icon("PlaylistAdd",24f,"M3 5H18 M3 10H18 M3 15H11 M17 13V21 M13 17H21" to false) }
    val Sync by lazy { icon("Sync",24f,"M20 10A8 8 0 0 0 5.1 7 M5 2V7H10 M4 14A8 8 0 0 0 18.9 17 M19 22V17H14" to false) }
    val RepeatOne by lazy { icon("RepeatOne",24f,"M4 10V7Q4 5 6 5H20 M16 1L20 5 16 9 M20 14V17Q20 19 18 19H4 M8 15L4 19 8 23 M11 10L12 9V15" to false) }
    val Chevron by lazy { icon("Chevron", 24f, "m9 5 7 7-7 7" to false ) }
    val Down by lazy { materialSymbol("keyboard_arrow_down","M480-361q-8 0-15-2.5t-13-8.5L268-556q-11-11-11-28t11-28q11-11 28-11t28 11l156 156 156-156q11-11 28-11t28 11q11 11 11 28t-11 28L508-372q-6 6-13 8.5t-15 2.5Z") }
    val More by lazy { materialSymbol("more_horiz","M240-400q-33 0-56.5-23.5T160-480q0-33 23.5-56.5T240-560q33 0 56.5 23.5T320-480q0 33-23.5 56.5T240-400Zm240 0q-33 0-56.5-23.5T400-480q0-33 23.5-56.5T480-560q33 0 56.5 23.5T560-480q0 33-23.5 56.5T480-400Zm240 0q-33 0-56.5-23.5T640-480q0-33 23.5-56.5T720-560q33 0 56.5 23.5T800-480q0 33-23.5 56.5T720-400Z") }
    val Shuffle by lazy { materialSymbol("shuffle","M600-160q-17 0-28.5-11.5T560-200q0-17 11.5-28.5T600-240h64l-99-99q-12-12-11.5-28.5T566-396q12-12 28.5-12t28.5 12l97 98v-62q0-17 11.5-28.5T760-400q17 0 28.5 11.5T800-360v160q0 17-11.5 28.5T760-160H600Zm-428-12q-11-11-11-28t11-28l492-492h-64q-17 0-28.5-11.5T560-760q0-17 11.5-28.5T600-800h160q17 0 28.5 11.5T800-760v160q0 17-11.5 28.5T760-560q-17 0-28.5-11.5T720-600v-64L228-172q-11 11-28 11t-28-11Zm-1-560q-11-11-11-28t11-28q11-11 27.5-11t28.5 11l168 167q11 11 11.5 27.5T395-565q-11 11-28 11t-28-11L171-732Z") }
    val Repeat by lazy { materialSymbol("repeat","m274-200 34 34q12 12 11.5 28T308-110q-12 12-28.5 12.5T251-109L148-212q-6-6-8.5-13t-2.5-15q0-8 2.5-15t8.5-13l103-103q12-12 28.5-11.5T308-370q11 12 11.5 28T308-314l-34 34h406v-120q0-17 11.5-28.5T720-440q17 0 28.5 11.5T760-400v120q0 33-23.5 56.5T680-200H274Zm412-480H280v120q0 17-11.5 28.5T240-520q-17 0-28.5-11.5T200-560v-120q0-33 23.5-56.5T280-760h406l-34-34q-12-12-11.5-28t11.5-28q12-12 28.5-12.5T709-851l103 103q6 6 8.5 13t2.5 15q0 8-2.5 15t-8.5 13L709-589q-12 12-28.5 11.5T652-590q-11-12-11.5-28t11.5-28l34-34Z") }
    val Close by lazy { materialSymbol("close","M480-424 284-228q-11 11-28 11t-28-11q-11-11-11-28t11-28l196-196-196-196q-11-11-11-28t11-28q11-11 28-11t28 11l196 196 196-196q11-11 28-11t28 11q11 11 11 28t-11 28L536-480l196 196q11 11 11 28t-11 28q-11 11-28 11t-28-11L480-424Z") }
    val Spotify by lazy { icon("Spotify", 24f, "M12 0C5.4 0 0 5.4 0 12s5.4 12 12 12 12-5.4 12-12S18.66 0 12 0zm5.521 17.34c-.24.359-.66.48-1.021.24-2.82-1.74-6.36-2.101-10.561-1.141-.418.122-.779-.179-.899-.539-.12-.421.18-.78.54-.9 4.56-1.021 8.52-.6 11.64 1.32.42.18.479.659.301 1.02zm1.44-3.3c-.301.42-.841.6-1.262.3-3.239-1.98-8.159-2.58-11.939-1.38-.479.12-1.02-.12-1.14-.6-.12-.48.12-1.021.6-1.141C9.6 9.9 15 10.561 18.72 12.84c.361.181.54.78.241 1.2zm.12-3.36C15.24 8.4 8.82 8.16 5.16 9.301c-.6.179-1.2-.181-1.38-.721-.18-.601.18-1.2.72-1.381 4.26-1.26 11.28-1.02 15.721 1.621.539.3.719 1.02.419 1.56-.299.421-1.02.599-1.559.3z" to true ) }
    val YouTube by lazy { icon("YouTube", 24f, "M12 0C5.376 0 0 5.376 0 12s5.376 12 12 12 12-5.376 12-12S18.624 0 12 0zm0 19.104c-3.924 0-7.104-3.18-7.104-7.104S8.076 4.896 12 4.896s7.104 3.18 7.104 7.104-3.18 7.104-7.104 7.104zm0-13.332c-3.432 0-6.228 2.796-6.228 6.228S8.568 18.228 12 18.228s6.228-2.796 6.228-6.228S15.432 5.772 12 5.772zM9.684 15.54V8.46L15.816 12l-6.132 3.54z" to true ) }
    val Album by lazy { icon("Vinyl",24f,"M12 2.5A9.5 9.5 0 1 0 12 21.5A9.5 9.5 0 1 0 12 2.5Z M12 9A3 3 0 1 0 12 15A3 3 0 1 0 12 9Z M6 12A6 6 0 0 1 12 6 M18 12A6 6 0 0 1 12 18" to false) }
    val Note by lazy { icon("Note",24f,"M10 17V4l9-2v12M6 17a3.5 2.5 0 1 0 7 0a3.5 2.5 0 1 0-7 0M15 14a3.5 2.5 0 1 0 7 0a3.5 2.5 0 1 0-7 0" to false ) }
    val Lyrics by lazy { icon("Lyrics",24f,"M4 4H20Q21 4 21 5V16Q21 17 20 17H9L4 21V17Q3 17 3 16V5Q3 4 4 4Z M7 8H17 M7 12H15" to false) }
    val Queue by lazy { icon("Queue",24f,"M3 5H17 M3 10H17 M3 15H10 M3 20H10 M15 20V13L21 16.5Z" to false) }
    val Add by lazy { icon("Add",24f,"M12 5V19 M5 12H19" to false ) }
    val Equalizer by lazy { icon("Equalizer",24f,"M5 10V19 M10 4V19 M15 7V19 M20 12V19" to false ) }
    val File by lazy { icon("File",24f,"M4 7h7l2 2h7v10H4Z M4 7V5h7l2 2h7v2" to false ) }
    val Download by lazy { icon("Download",24f,"M12 3V16 M6 10L12 16 18 10 M4 17V20Q4 21 5 21H19Q20 21 20 20V17" to false) }
    val Info by lazy { icon("Info",24f,"M12 2.5A9.5 9.5 0 1 0 12 21.5A9.5 9.5 0 1 0 12 2.5Z M12 11V17 M12 7V7.5" to false) }
    val Image by lazy { icon("Image",24f,"M4 4h16v16H4Z M4 16l5-5 4 4 2-2 5 5 M15 8h.1" to false ) }
    val PlayNext by lazy { icon("PlayNext",24f,"M3 4V20 M3 4L10 8L3 12 M13 5H21 M13 10H21 M7 15H21 M7 20H21" to false) }
    val Bookmark by lazy { icon("Bookmark",24f,"M6 3H18Q19 3 19 4V21L12 16L5 21V4Q5 3 6 3Z" to false) }
    val Artist by lazy { icon("Artist",24f,"M8 3A4 4 0 1 0 8 11A4 4 0 1 0 8 3Z M2 21V18Q2 14 8 14H11 M16 17V7L22 5V15 M12 17A2 2 0 1 0 16 17A2 2 0 1 0 12 17Z M18 15A2 2 0 1 0 22 15A2 2 0 1 0 18 15Z" to false) }
    val QueueClear by lazy { icon("QueueClear",24f,"M3 5H21 M3 10H21 M3 15H10 M3 20H10 M15 15L21 21 M21 15L15 21" to false) }
    val Sleep by lazy { icon("Sleep",24f,"M20 16A9 9 0 1 1 9 3A8 8 0 0 0 20 16Z M17 3V9 M14 6H20" to false) }
    val ShareArrow by lazy { icon("ShareArrow",24f,"M13 3L22 11L13 19V14C7 14 4 17 2 21C2 12 6 8 13 8Z" to false) }
    val QueueAdd by lazy { icon("QueueAdd",24f,"M3 4H21 M3 9H21 M3 14H12 M3 19H12 M18 13V21 M14 17H22" to false) }
}
