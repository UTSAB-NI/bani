package app.trackapp

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

val Darkroom = Color(0xFF071019)
private val nightColors = darkColors.copy(primary = Marigold, secondaryContainer = darkColors.surfaceContainerHighest, background = Darkroom, surface = Darkroom)

/** Photos are judged by eye, so their pages stay dark in both system themes. */
@Composable
fun DarkPage(content: @Composable () -> Unit) {
    val window = LocalActivity.current?.window
    // Resume, not start: between two dark pages the old one must let go before the new one takes over.
    LifecycleResumeEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val before = bars?.run { isAppearanceLightStatusBars to isAppearanceLightNavigationBars }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onPauseOrDispose {
            before?.let { (status, navigation) ->
                bars.isAppearanceLightStatusBars = status
                bars.isAppearanceLightNavigationBars = navigation
            }
        }
    }
    MaterialTheme(nightColors) { Surface(Modifier.fillMaxSize(), content = content) }
}

/**
 * Zoom and position of a photo; photos that share one always show the same spot. With [cover] the photo is as wide as
 * its window and taller, so it can be moved up and down even before zooming.
 */
class Zoom(private val cover: Boolean = false) {
    var scale by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set
    val movable get() = cover || scale > 1f

    /** Zooms to [target] around the point [at] of the window, then moves by [drag], never past the photo's edge. */
    fun to(window: IntSize, at: Offset, drag: Offset, target: Float) {
        val next = target.coerceIn(1f, 6f)
        val spot = at - Offset(window.width / 2f, window.height / 2f)
        val moved = spot - (spot - pan) * (next / scale) + drag
        val tall = if (cover) maxOf(window.height.toFloat(), window.width * 4f / 3) else window.height.toFloat()
        val x = window.width * (next - 1) / 2
        val y = (tall * next - window.height) / 2
        pan = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
        scale = next
    }
}

fun Modifier.zoomed(zoom: Zoom) = graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.pan.x; translationY = zoom.pan.y }

/** Two fingers zoom and move. One finger moves a zoomed photo, or goes to [onSlide] as a share of the width; otherwise it is left to the page. */
fun Modifier.zoomable(zoom: Zoom, onSlide: ((Float) -> Unit)? = null) = pointerInput(zoom) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var moved = Offset.Zero
        var pinched = false
        do {
            val event = awaitPointerEvent()
            val drag = event.calculatePan()
            moved += drag
            if (event.changes.count { it.pressed } > 1) pinched = true
            if (pinched || moved.getDistance() > viewConfiguration.touchSlop && (onSlide != null || zoom.movable)) {
                if (!pinched && onSlide != null) onSlide(drag.x / size.width)
                else zoom.to(size, event.calculateCentroid(useCurrent = false).takeIf { it.isSpecified } ?: Offset.Zero, drag, zoom.scale * event.calculateZoom())
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** A double tap zooms into that spot and back out. */
fun Modifier.doubleTapZoom(zoom: Zoom, scope: CoroutineScope, onTap: (() -> Unit)? = null) = pointerInput(zoom) {
    detectTapGestures(
        onDoubleTap = { at -> scope.launch { animate(zoom.scale, if (zoom.scale > 1f) 1f else 2.5f) { value, _ -> zoom.to(size, at, Offset.Zero, value) } } },
        onTap = onTap?.let { { _ -> it() } },
    )
}

/** Loaded larger than the screen, so it stays sharp when zoomed in. */
@Composable
fun BigPhoto(photo: Photo, description: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val request = remember(photo.fileName) {
        ImageRequest.Builder(context).data(context.app.photos.file(photo)).size(2160, 2880).precision(Precision.INEXACT).build()
    }
    AsyncImage(request, description, modifier, contentScale = contentScale)
}

@Composable
fun PhotoTag(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(10.dp).background(Color.White, CircleShape).padding(horizontal = 14.dp, vertical = 4.dp),
    color = Ink, style = MaterialTheme.typography.titleSmall,
)

/** Small photos in a row, with the chosen one kept in the middle. */
@Composable
fun PhotoStrip(photos: List<Photo>, chosen: Long, modifier: Modifier = Modifier, onPick: (Photo) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val app = LocalContext.current.app
    val index = photos.indexOfFirst { it.id == chosen }.coerceAtLeast(0)
    val list = rememberLazyListState(index)
    LaunchedEffect(index) { list.animateScrollToItem(index) }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = (maxWidth - 48.dp) / 2), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(photos, key = { it.id }) { photo ->
            AsyncImage(
                app.photos.file(photo), "Show ${dayText(photo.day)}",
                Modifier.size(48.dp, 64.dp).clip(MaterialTheme.shapes.small)
                    .then(if (photo.id == chosen) Modifier.border(3.dp, Marigold, MaterialTheme.shapes.small) else Modifier)
                    .clickable { onPick(photo) },
                contentScale = ContentScale.Crop,
            )
        }
    }
}
