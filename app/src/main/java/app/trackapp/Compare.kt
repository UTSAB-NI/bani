package app.trackapp

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class View(val label: String, val icon: Int) {
    SLIDE("Slide", R.drawable.ic_slide), BOTH("Both", R.drawable.ic_both), FLIP("Flip", R.drawable.ic_flip), FILM("Film", R.drawable.ic_film), MONTHS("Months", R.drawable.ic_months)
}
private val names = listOf("Before", "After")

/** Two photos of the same angle on one large stage, or all of them as a film or by month. */
@Composable
fun CompareScreen(trackerId: Long, onBack: () -> Unit, onPhoto: (id: Long, angle: Long) -> Unit) = DarkPage {
    val app = LocalContext.current.app
    val live by app.journey(trackerId).collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(View.SLIDE) }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    val j = live ?: return@DarkPage
    // One photo per day, the last taken, oldest first.
    val byAngle = remember(j) { j.photos.groupBy { it.angleId }.mapValues { (_, list) -> list.distinctBy { it.day }.reversed() } }
    val angles = j.angles.filter { byAngle[it.id] != null }
    val angle = angles.firstOrNull { it.id == chosen } ?: angles.maxByOrNull { byAngle.getValue(it.id).size }
    val photos = angle?.let { byAngle.getValue(it.id) }.orEmpty()
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = 12.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            if (angle != null) AnglePicker(angles, angle) { chosen = it }
        }
        if (photos.size < 2) Text("This needs photos of the same angle from two different days.", Modifier.padding(horizontal = 16.dp))
        else {
            key(angle?.id) {
                when (view) {
                    View.FILM -> Film(photos, j.tracker)
                    View.MONTHS -> Months(photos, Modifier.weight(1f)) { onPhoto(it, photos.first().angleId) }
                    else -> BeforeAfter(photos, view)
                }
            }
            Row(Modifier.padding(horizontal = 12.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(20.dp)).padding(4.dp).selectableGroup()) {
                View.entries.forEach {
                    val on = view == it
                    val color = if (on) Ink else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) Marigold else Color.Transparent)
                            .selectable(on, role = Role.Tab) { view = it }.padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(painterResource(it.icon), null, Modifier.size(22.dp), color)
                        Text(it.label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, MaterialTheme.typography.labelSmall.fontSize))
                    }
                }
            }
        }
    }
}

@Composable
private fun AnglePicker(angles: List<Angle>, angle: Angle, onPick: (Long) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    if (angles.size < 2) Text(angle.name, style = MaterialTheme.typography.titleLarge)
    else Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = "Change angle", role = Role.DropdownList) { open = true }
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        Text(angle.name, style = MaterialTheme.typography.titleLarge)
        Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(20.dp).rotate(90f))
    }
    DropdownMenu(open, { open = false }) {
        angles.forEach { DropdownMenuItem({ Text(it.name, color = if (it.id == angle.id) Marigold else Color.Unspecified, style = MaterialTheme.typography.titleMedium) }, { open = false; onPick(it.id) }) }
    }
}

/** The first photo of every month, oldest first: slow change shows better in big steps. */
@Composable
private fun Months(photos: List<Photo>, modifier: Modifier, onPhoto: (Long) -> Unit) = Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp)) {
    val app = LocalContext.current.app
    val firsts = remember(photos) { photos.distinctBy { YearMonth.from(LocalDate.ofEpochDay(it.day)) } }
    firsts.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { photo ->
                Column(Modifier.weight(1f)) {
                    AsyncImage(
                        app.photos.file(photo), "Open photo, ${dayText(photo.day)}",
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(MaterialTheme.shapes.small).clickable { onPhoto(photo.id) }, contentScale = ContentScale.Crop,
                    )
                    Text(LocalDate.ofEpochDay(photo.day).format(DateTimeFormatter.ofPattern("MMM yyyy")), style = MaterialTheme.typography.labelLarge)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Text("The first photo of each month." + if (firsts.size == 1) " The next one appears next month." else "", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ColumnScope.BeforeAfter(photos: List<Photo>, view: View) {
    var before by rememberSaveable { mutableStateOf(photos.first().id) }
    var after by rememberSaveable { mutableStateOf(photos.last().id) }
    // The side whose photo is being picked.
    var changing by rememberSaveable { mutableStateOf<Int?>(null) }
    var side by rememberSaveable { mutableIntStateOf(1) }
    val pair = listOf(photos.firstOrNull { it.id == before } ?: photos.first(), photos.firstOrNull { it.id == after } ?: photos.last())
    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        when (view) {
            View.BOTH -> Both(pair)
            View.FLIP -> Flip(pair, side) { side = it }
            else -> Slide(pair)
        }
        changing?.let { at ->
            PhotoStrip(photos, pair[at].id, Modifier.align(Alignment.BottomCenter).background(Darkroom.copy(alpha = 0.8f)).padding(vertical = 10.dp)) { if (at == 0) before = it.id else after = it.id }
        }
    }
    val apart = abs(pair[1].day - pair[0].day)
    Text(
        (if (apart == 0L) "The same day. " else "$apart ${if (apart == 1L) "day" else "days"} apart. ") + when (view) {
            View.BOTH -> "Zoom or drag, both follow."
            View.FLIP -> "Tap to switch, hold to peek."
            else -> "Drag the line, pinch to zoom."
        },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
    )
    Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
        pair.forEachIndexed { i, photo ->
            val shape = RoundedCornerShape(16.dp)
            Row(
                Modifier.weight(1f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
                    .then(if (changing == i) Modifier.border(2.dp, Marigold, shape) else Modifier)
                    .clickable(onClickLabel = "Choose the ${names[i].lowercase()} photo", role = Role.Button) { changing = if (changing == i) null else i; side = i }
                    .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(names[i], color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text(dayText(photo.day), style = MaterialTheme.typography.titleSmall)
                }
                Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(20.dp).rotate(if (changing == i) 90f else -90f), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The before photo lies on the after photo and is cut off at a line that follows the finger. */
@Composable
private fun Slide(pair: List<Photo>) {
    val zoom = remember { Zoom() }
    val scope = rememberCoroutineScope()
    var at by rememberSaveable { mutableFloatStateOf(0.5f) }
    Box(
        Modifier.aspectRatio(3f / 4f).clipToBounds().zoomable(zoom) { at = (at + it).coerceIn(0f, 1f) }.doubleTapZoom(zoom, scope).semantics {
            contentDescription = "Before, ${dayText(pair[0].day)}, on the left. After, ${dayText(pair[1].day)}, on the right"
            progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
            setProgress { at = it.coerceIn(0f, 1f); true }
        },
    ) {
        BigPhoto(pair[1], null, Modifier.fillMaxSize().zoomed(zoom))
        BigPhoto(pair[0], null, Modifier.fillMaxSize().drawWithContent { clipRect(right = size.width * at) { this@drawWithContent.drawContent() } }.zoomed(zoom))
        names.forEachIndexed { i, name ->
            PhotoTag(name, Modifier.align(if (i == 0) Alignment.TopStart else Alignment.TopEnd).graphicsLayer { alpha = (((if (i == 0) at else 1 - at) - 0.2f) * 10).coerceIn(0f, 1f) })
        }
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width * at
            val y = size.height * 0.78f
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
            drawCircle(Color.White, 22.dp.toPx(), Offset(x, y))
            for (way in listOf(-1, 1)) {
                val tip = Offset(x + way * 13.dp.toPx(), y)
                for (up in listOf(-1, 1)) drawLine(Ink, tip, tip + Offset(-way * 6.dp.toPx(), up * 6.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** One above the other, each as wide as the screen. They share one zoom, so both always show the same spot. */
@Composable
private fun Both(pair: List<Photo>) {
    val zoom = remember { Zoom(cover = true) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        pair.forEachIndexed { i, photo ->
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().zoomable(zoom).doubleTapZoom(zoom, scope), Alignment.Center) {
                BigPhoto(photo, "${names[i]}, ${dayText(photo.day)}", Modifier.zoomed(zoom).wrapContentHeight(unbounded = true).fillMaxWidth().aspectRatio(3f / 4f))
                PhotoTag(names[i], Modifier.align(Alignment.TopStart))
            }
        }
    }
}

/** Both photos lie on top of each other, already loaded, so switching is instant and nothing moves but the change. */
@Composable
private fun Flip(pair: List<Photo>, side: Int, onSide: (Int) -> Unit) {
    val zoom = remember { Zoom() }
    val shown by rememberUpdatedState(side)
    var held by remember { mutableStateOf(false) }
    val seen = if (held) 1 - side else side
    Box(
        Modifier.aspectRatio(3f / 4f).clipToBounds().zoomable(zoom).pointerInput(Unit) {
            detectTapGestures(onPress = {
                val start = System.nanoTime()
                held = true
                // A short press switches for good, a longer one only peeks.
                if (tryAwaitRelease() && System.nanoTime() - start < 250_000_000) onSide(1 - shown)
                held = false
            })
        }.semantics { onClick("Show ${names[1 - side].lowercase()}") { onSide(1 - side); true } },
    ) {
        pair.forEachIndexed { i, photo ->
            BigPhoto(photo, if (i == seen) "${names[i]}, ${dayText(photo.day)}" else null, Modifier.fillMaxSize().graphicsLayer { alpha = if (i == seen) 1f else 0f }.zoomed(zoom))
        }
        PhotoTag(names[seen])
    }
}

@Composable
private fun ColumnScope.Film(photos: List<Photo>, tracker: Tracker) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    var at by rememberSaveable { mutableIntStateOf(0) }
    var playing by rememberSaveable { mutableStateOf(false) }
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var video by rememberSaveable { mutableStateOf<String?>(null) }
    val index = at.coerceIn(photos.indices)
    // The old picture stays until the next one is ready, so playing never flickers.
    LaunchedEffect(index, playing) {
        val shown = System.nanoTime()
        TimeLapse.picture(app, photos[index])?.let { frame = it.asImageBitmap() }
        if (!playing) return@LaunchedEffect
        delay((frameMillis(photos.size) - (System.nanoTime() - shown) / 1_000_000).coerceAtLeast(16))
        if (index == photos.lastIndex) playing = false else at = index + 1
    }
    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        Box(Modifier.aspectRatio(3f / 4f).clipToBounds()) {
            frame?.let { Image(it, "Photo from ${dayText(photos[index].day)}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            PhotoTag("${dayText(photos[index].day)}, ${journeyLabel(tracker.startDay, photos[index].day).lowercase()}")
        }
    }
    Box(Modifier.height(48.dp).padding(horizontal = 16.dp), Alignment.Center) {
        progress?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth()) }
            ?: Slider(index.toFloat(), { playing = false; at = Math.round(it) }, valueRange = 0f..photos.lastIndex.toFloat())
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        GameButton(if (playing) "Pause" else "Play", { if (!playing && index == photos.lastIndex) at = 0; playing = !playing }, Modifier.weight(1f))
        OutlinedButton(
            {
                playing = false
                progress = 0f
                scope.launch {
                    try {
                        video = TimeLapse.export(app, photos) { progress = it }.path
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.e("TimeLapse", "Export failed", e)
                        Toast.makeText(context, "Could not make the video. Free some storage and try again.", Toast.LENGTH_LONG).show()
                    } finally {
                        progress = null
                    }
                }
            },
            Modifier.weight(1f), enabled = progress == null,
        ) { Text("Make video") }
    }

    video?.let { path ->
        AlertDialog(
            onDismissRequest = { video = null },
            title = { Text("Your video is ready") },
            text = { Text("It stays inside Bani until you save or share it. If you save it to the gallery, other apps that can see your photos can see it too.") },
            confirmButton = {
                TextButton({
                    video = null
                    scope.launch {
                        val saved = runCatching { TimeLapse.saveToGallery(app, File(path)) }.isSuccess
                        Toast.makeText(context, if (saved) "Saved to Movies/Bani" else "Could not save the video", Toast.LENGTH_LONG).show()
                    }
                }) { Text("Save to gallery") }
            },
            dismissButton = { TextButton({ video = null; shareFile(context, File(path), "video/mp4") }) { Text("Share") } },
        )
    }
}
