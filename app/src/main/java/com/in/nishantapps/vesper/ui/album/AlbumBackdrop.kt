package `in`.nishantapps.vesper.ui.album

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.ui.components.*

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AlbumTones(val edge: Color, val body: Color, val foot: Color)

private fun albumTones(record: Record, bottom: Color? = null): AlbumTones {
    // Balance the colour at the artwork's bottom edge with a saturated cover swatch.
    // Darkening, rather than adding a fixed tint, keeps the album's own colour family.
    val palette = record.colors
    val mood = palette.maxByOrNull { color ->
        val saturation = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
        saturation * .8f + color.luminance() * .2f
    } ?: Color(0xff554853)
    val edgeSource = lerp(bottom ?: palette.firstOrNull() ?: mood, mood, .42f)
    val bodySource = lerp(edgeSource, mood, .22f)
    return AlbumTones(
        edge = lerp(edgeSource, Color.Black, .48f),
        body = lerp(bodySource, Color.Black, .60f),
        foot = lerp(bodySource, Color.Black, .79f)
    )
}

/** Sample the lower part of the actual square cover crop, including imported artwork. */
private fun sampleCoverBottom(context: Context, record: Record): Color? = runCatching {
    fun decode(options: BitmapFactory.Options) = when {
        record.art != 0 -> BitmapFactory.decodeResource(context.resources, record.art, options)
        record.artUri != null -> openCoverStream(context, Uri.parse(record.artUri))?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
        else -> null
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    decode(options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return@runCatching null
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / sample > 192) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    val bitmap = decode(options) ?: return@runCatching null
    try {
        val side = minOf(bitmap.width, bitmap.height)
        val left = (bitmap.width - side) / 2
        val top = (bitmap.height - side) / 2
        val yStart = top + (side * .78f).toInt()
        val stride = (side / 64).coerceAtLeast(1)
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0L
        for (y in yStart until top + side step stride) {
            for (x in left until left + side step stride) {
                val pixel = bitmap.getPixel(x, y)
                if ((pixel ushr 24) < 128) continue
                red += (pixel shr 16) and 255
                green += (pixel shr 8) and 255
                blue += pixel and 255
                count++
            }
        }
        if (count == 0L) null else Color(
            red = red.toFloat() / count / 255f,
            green = green.toFloat() / count / 255f,
            blue = blue.toFloat() / count / 255f
        )
    } finally {
        bitmap.recycle()
    }
}.getOrNull()

@Composable
fun AlbumBackdrop(record: Record, sharedArtwork: Modifier = Modifier, transparentBody: Boolean = false) {
    val context = LocalContext.current
    val fallback = remember(record.id, record.colors) { albumTones(record) }
    val tones by produceState(fallback, record.id, record.art, record.artUri, record.colors) {
        value = fallback
        val bottom = withContext(Dispatchers.IO) { sampleCoverBottom(context, record) }
        value = albumTones(record, bottom)
    }
    val edge by animateColorAsState(tones.edge, tween(380), label = "album edge")
    val body by animateColorAsState(tones.body, tween(380), label = "album body")
    val foot by animateColorAsState(tones.foot, tween(380), label = "album foot")

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Artwork is a square; its fade and the background boundary use the SAME
        // displayed height, not a hardcoded 390dp. The two gradients meet at edge.
        val coverHeight = maxWidth
        val boundary = (coverHeight.value / maxHeight.value.coerceAtLeast(1f)).coerceIn(.01f, .98f)
        val midpoint = boundary + (1f - boundary) * .55f
        if (!transparentBody) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to edge, boundary to edge, midpoint to body, 1f to foot
        )))
        if (transparentBody) {
            Cover(record, Modifier.fillMaxWidth().aspectRatio(1f).then(sharedArtwork)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha=.85f),
                        .42f to Color.Black.copy(alpha=.75f), .78f to Color.Black.copy(alpha=.25f),
                        1f to Color.Transparent), blendMode=BlendMode.DstIn)
                })
        } else {
        Cover(record, Modifier.fillMaxWidth().aspectRatio(1f).then(sharedArtwork))
        Box(Modifier.fillMaxWidth().height(coverHeight).background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .15f),
            .28f to Color.Transparent,
            .52f to edge.copy(alpha = .40f),
            .78f to edge.copy(alpha = .80f),
            1f to edge
        )))
        }
    }
}
