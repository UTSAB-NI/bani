package app.trackapp

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Two photos of the same angle next to each other, or all of them in a row as a film. */
@Composable
fun CompareScreen(trackerId: Long, onBack: () -> Unit) {
    val app = LocalContext.current.app
    val live by app.journey(trackerId).collectAsStateWithLifecycle()
    var film by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    Scaffold(topBar = { TopAppBar(title = { Text("Compare") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        val j = live ?: return@Scaffold
        // One photo per day, the last taken, oldest first.
        val byAngle = remember(j) { j.photos.groupBy { it.angleId }.mapValues { (_, list) -> list.distinctBy { it.day }.reversed() } }
        val angles = j.angles.filter { byAngle[it.id] != null }
        val angle = angles.firstOrNull { it.id == chosen } ?: angles.maxByOrNull { byAngle.getValue(it.id).size }
        val photos = angle?.let { byAngle.getValue(it.id) }.orEmpty()
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                angles.forEach { FilterChip(it.id == angle?.id, { chosen = it.id }, { Text(it.name) }) }
            }
            if (photos.size < 2) {
                Text("This needs photos of the same angle from two different days.")
                return@Column
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!film, { film = false }, { Text("Side by side") })
                FilterChip(film, { film = true }, { Text("Time-lapse") })
            }
            key(angle?.id) { if (film) Film(photos, j.tracker) else BeforeAfter(photos, j.tracker) }
        }
    }
}

@Composable
private fun BeforeAfter(photos: List<Photo>, tracker: Tracker) {
    val app = LocalContext.current.app
    var before by rememberSaveable { mutableStateOf(photos.first().id) }
    var after by rememberSaveable { mutableStateOf(photos.last().id) }
    var changing by rememberSaveable { mutableIntStateOf(1) }
    val shown = listOf(photos.firstOrNull { it.id == before } ?: photos.first(), photos.firstOrNull { it.id == after } ?: photos.last())
    val mark = MaterialTheme.colorScheme.primary
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEachIndexed { side, photo ->
            Column(Modifier.weight(1f)) {
                AsyncImage(
                    app.photos.file(photo), "${if (side == 0) "Left" else "Right"} photo, ${dayText(photo.day)}",
                    Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(MaterialTheme.shapes.small)
                        .then(if (changing == side) Modifier.border(3.dp, mark, MaterialTheme.shapes.small) else Modifier)
                        .clickable(onClickLabel = "Change this side", role = Role.Button) { changing = side },
                    contentScale = ContentScale.Crop,
                )
                Text(dayText(photo.day), style = MaterialTheme.typography.titleMedium)
                Text(journeyLabel(tracker.startDay, photo.day), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    val apart = shown[1].day - shown[0].day
    Text(if (apart == 0L) "The same day" else "${kotlin.math.abs(apart)} ${if (kotlin.math.abs(apart) == 1L) "day" else "days"} apart. Tap a side, then pick its photo below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(photos, key = { it.id }) { photo ->
            AsyncImage(
                app.photos.file(photo), "Use ${dayText(photo.day)}",
                Modifier.height(96.dp).aspectRatio(3f / 4f).clip(MaterialTheme.shapes.small)
                    .then(if (photo.id == shown[changing].id) Modifier.border(3.dp, mark, MaterialTheme.shapes.small) else Modifier)
                    .clickable { if (changing == 0) before = photo.id else after = photo.id },
                contentScale = ContentScale.Crop,
            )
        }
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
    Box(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.76f).aspectRatio(3f / 4f).clip(MaterialTheme.shapes.small)) {
        frame?.let { Image(it, "Photo from ${dayText(photos[index].day)}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
    Text("${dayText(photos[index].day)}, ${journeyLabel(tracker.startDay, photos[index].day).lowercase()}", style = MaterialTheme.typography.titleMedium)
    Slider(index.toFloat(), { playing = false; at = Math.round(it) }, valueRange = 0f..photos.lastIndex.toFloat())
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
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
    progress?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth()) }
    Text("The video stays on this phone until you save or share it.", color = MaterialTheme.colorScheme.onSurfaceVariant)

    video?.let { path ->
        AlertDialog(
            onDismissRequest = { video = null },
            title = { Text("Your video is ready") },
            text = { Text("If you save it to the gallery, other apps that can see your photos can see it too.") },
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
