package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.ui.components.Cover
import `in`.nishantapps.vesper.ui.components.Night
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale

/** Player-local opaque backdrop, independent of the shared fluid background.
 * The cover fades against its own base, never into the app-wide liquid layer. */
@Composable
internal fun ImmersivePlayerBackdrop(record:Record,modifier:Modifier=Modifier) {
    Box(modifier.background(Night)) {
        Cover(record,Modifier.matchParentSize().graphicsLayer { alpha=.72f },scale=ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha=.22f),
            .40f to Color.Black.copy(alpha=.30f),
            .76f to Color.Black.copy(alpha=.42f),
            1f to Color.Black.copy(alpha=.67f))))
    }
}
