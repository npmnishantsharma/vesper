package com.afterglow.recordroom

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color

enum class Source(val label: String) { SPOTIFY("Spotify"), YOUTUBE("YouTube Music"), LOCAL("Local audio"), BOTH("Both services") }
enum class Screen { HOME, SEARCH, LIBRARY, BROWSE, LOADING, ALBUM, PLAYER }
data class Track(val title: String, val seconds: Int, val uri: String, val id: String, val artUri: String? = null, val artist: String? = null)
data class Record(
    val id: String, val title: String, val artist: String, val source: Source, val genre: String,
    val art: Int = 0, val artUri: String? = null, val tracks: List<Track>,
    val colors: List<Color> = listOf(Color(0xffadacba), Color(0xff574c57), Color(0xff252126)),
    val isDemo: Boolean = false, val remoteKind: YouTubeKind? = null,
    val remoteId: String? = null, val remoteParams: String? = null,
    val remoteSections: List<YouTubeSection> = emptyList(),
    val remoteShuffleEndpoint: YouTubeWatchEndpoint? = null,
    val remoteRadioEndpoint: YouTubeWatchEndpoint? = null
) {
    fun artworkUri(context: Context): Uri? = when {
        artUri != null -> Uri.parse(artUri)
        art != 0 -> Uri.parse("android.resource://${context.packageName}/$art")
        else -> null
    }
}

/** A single song starts playback; collections and artists remain browse destinations. */
internal fun Record.playsDirectlyOnTap(): Boolean =
    !isDemo && (remoteKind == YouTubeKind.SONG || (source == Source.LOCAL && tracks.size == 1))

fun demoCatalog(): List<Record> {
    val names = listOf(
        listOf("Slow Burn","Sienna Vale","Alt R&B","Slow Burn","Fading Echoes","Velvet Nights","Before Dawn"),
        listOf("Soft Focus","Nora Skye","Dream Pop","Soft Focus","Between the Lines","Quiet Sky","White Noise"),
        listOf("Blue Hour","Ocean Archive","Alternative","Blue Hour","Drift","Undertow","Deep Water"),
        listOf("Golden","Sol & Coast","Indie Pop","Golden","Sunward","Salt Air","Last Light"),
        listOf("Gravity","Velvet Orbit","Electronic","Gravity","Orbital","Mercury","Weightless"),
        listOf("City Lights","Northline","Electronic","City Lights","After Midnight","Neon Streets","Homeward")
    )
    val arts = listOf(R.drawable.slow_burn,R.drawable.soft_focus,R.drawable.blue_hour,
        R.drawable.golden,R.drawable.gravity,R.drawable.city_lights)
    // Quantized directly from each cover; the player does not introduce extra hues.
    val palettes = listOf(
        listOf(0xff19100c,0xff12100c,0xff3d170f,0xff0f100b,0xff1f150e,0xff9e4227,0xff7e2b1d,0xff2b100c,0xffc65e30,0xff600f0c,0xff781811,0xff0f0e0b),
        listOf(0xff4d3f4d,0xff8c7fa8,0xffa690b8,0xff9887b1,0xffb499ba,0xffc59baf,0xffa08bb5,0xff473946,0xffb790ac,0xff9481aa,0xff564455,0xff786587),
        listOf(0xff022c66,0xff011930,0xff011a37,0xff011d40,0xff093d81,0xff01214b,0xff022657,0xff011d3a,0xff011e45,0xff276cb4,0xff598fcd,0xff001c3a),
        listOf(0xffb05e23,0xff904d20,0xffc96e27,0xffd87b28,0xff1f1a11,0xff2a2016,0xff241c13,0xff69391a,0xff352315,0xff502f18,0xff3e2919,0xffe89336),
        listOf(0xff201613,0xff431112,0xff4d0f11,0xff430f10,0xff31100e,0xff3b0f10,0xff381110,0xff601516,0xff784541,0xff521113,0xff25110d,0xff511f1e),
        listOf(0xff082414,0xff081c0f,0xff0a301c,0xff0e2112,0xff082a18,0xff0b2012,0xff0b2a18,0xff2f2a18,0xff253a24,0xff3c593d,0xff22311d,0xff2f2213)
    )
    val durations = listOf(
        listOf(228,252,206,247),listOf(236,219,198,270),
        listOf(242,199,221,260),listOf(202,211,239,204),
        listOf(218,248,213,240),listOf(221,200,244,227)
    )
    return names.mapIndexed { i, a ->
        Record("demo-$i",a[0],a[1],if(i in listOf(0,3,4)) Source.SPOTIFY else Source.YOUTUBE,
            a[2],arts[i], tracks = (0..3).map { n ->
                Track(a[n+3],durations[i][n],"","demo-$i-$n")
            },colors=palettes[i].map { Color(it) },isDemo=true)
    }
}
