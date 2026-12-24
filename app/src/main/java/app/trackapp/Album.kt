package app.trackapp

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
fun dayText(day: Long): String = LocalDate.ofEpochDay(day).format(dateFormat)

/** Today's epoch day, kept right across midnight whether the app stays open or comes back later. */
@Composable
fun rememberToday(): Long {
    var today by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    WhileShown { today = LocalDate.now().toEpochDay() }
    return today
}

@Composable
fun BackButton(onBack: () -> Unit) =
    IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back") }

private val shortDate = DateTimeFormatter.ofPattern("MMM d")
private val labelShade = Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8071426)))

/** White text on a soft shadow at the bottom of a photo. */
@Composable
private fun BoxScope.PhotoLabel(title: String, line: String) = Column(
    Modifier.align(Alignment.BottomStart).fillMaxWidth().background(labelShade).padding(start = 8.dp, end = 8.dp, top = 22.dp, bottom = 6.dp).clearAndSetSemantics {},
) {
    Text(title, color = Color.White, style = MaterialTheme.typography.labelMedium)
    if (line.isNotEmpty()) Text(line, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The first and the newest photo of one angle. */
@Composable
private fun ThenAndNow(app: TrackApp, first: Photo, last: Photo, angle: String, modifier: Modifier, onCompare: () -> Unit) = Panel(modifier) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Then and now", style = MaterialTheme.typography.titleLarge)
            Text("$angle, ${last.day - first.day} ${if (last.day - first.day == 1L) "day" else "days"} apart", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onCompare) { Text("Compare") }
    }
    Row(Modifier.clickable(onClickLabel = "Compare", onClick = onCompare), Arrangement.spacedBy(8.dp)) {
        listOf(first to "First", last to "Latest").forEach { (photo, title) ->
            Box(Modifier.weight(1f).aspectRatio(3f / 4f).clip(RoundedCornerShape(16.dp))) {
                AsyncImage(app.photos.file(photo), "$title, ${dayText(photo.day)}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                PhotoLabel(title, dayText(photo.day))
            }
        }
    }
}

private const val DAY_MS = 86_400_000L

/** Offers days up to today, or from today on if [future]. Material's date picker works in UTC midnights, which map directly to epoch days. */
@Composable
fun DayDialog(day: Long, onPick: (Long) -> Unit, onClose: () -> Unit, future: Boolean = false) {
    val today = LocalDate.now()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = day * DAY_MS,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                (utcTimeMillis / DAY_MS).let { if (future) it >= today.toEpochDay() else it <= today.toEpochDay() }
            override fun isSelectableYear(year: Int) = if (future) year >= today.year else year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = { state.selectedDateMillis?.let { onPick(it / DAY_MS) }; onClose() },
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    ) { DatePicker(state) }
}

@Composable
fun AlbumScreen(trackerId: Long, onBack: () -> Unit, onPhoto: (id: Long, angle: Long) -> Unit, onCompare: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val live by app.journey(trackerId).collectAsStateWithLifecycle()
    val journey = live ?: return
    val tracker = journey.tracker
    val angles = journey.angles
    val photos = journey.photos
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosingAngle by rememberSaveable { mutableStateOf(false) }
    var importAngle by rememberSaveable { mutableStateOf<Long?>(null) }

    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { uris ->
        val angleId = importAngle
        if (uris.isNotEmpty() && angleId != null) scope.launch {
            val failed = app.photos.import(uris, angleId)
            val message = "Imported ${uris.size - failed}" + (if (failed > 0) ", $failed failed" else "") + (if (tracker.kind == Kind.EXERCISE) ". Only photos taken today count for this week." else if (tracker.theme == Theme.FOOTBALL) ". Only photos taken today count as a logged day." else ". Only photos taken today grow a leaf.")
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    fun import(angleId: Long) {
        importAngle = angleId
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }

    val byMonth = remember(journey, filter) { photos.filter { filter == null || it.angleId == filter }.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.day)) } }
    val angleNames = remember(journey) { angles.associate { it.id to it.name } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Album") },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (photos.size > 1) TextButton(onCompare) { Text("Compare") }
                    TextButton(onClick = { filter?.let(::import) ?: run { choosingAngle = true } }) { Text("Import") }
                },
            )
        },
    ) { inner ->
        LazyVerticalGrid(
            GridCells.Fixed(3),
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    FilterChip(filter == null, { filter = null }, { Text("All") })
                    angles.filter { a -> a.active || photos.any { it.angleId == a.id } }
                        .forEach { FilterChip(filter == it.id, { filter = it.id }, { Text(it.name) }) }
                }
            }
            if (byMonth.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (tracker.kind == Kind.EXERCISE) "No photos yet. Use the same spot, light and pose each time." else "No photos yet. Use the same spot and light each time, with dry hair and the same parting.")
            }
            val pair = photos.filter { it.angleId == (filter ?: photos.firstOrNull()?.angleId) }.let { all -> all.lastOrNull()?.let { it to all.first() } }
            if (pair != null && pair.first.day < pair.second.day) item(key = "pair", span = { GridItemSpan(maxLineSpan) }) {
                ThenAndNow(app, pair.first, pair.second, angleNames[pair.first.angleId].orEmpty(), Modifier.animateItem().padding(top = 8.dp), onCompare)
            }
            byMonth.forEach { (month, monthPhotos) ->
                item(key = "month$month", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                        Modifier.animateItem().padding(top = 16.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                items(monthPhotos, key = { it.id }) { photo ->
                    val name = angleNames[photo.angleId].orEmpty()
                    Box(Modifier.animateItem().aspectRatio(3f / 4f).clip(MaterialTheme.shapes.small).clickable { onPhoto(photo.id, filter ?: 0) }) {
                        AsyncImage(
                            app.photos.file(photo), "$name, ${dayText(photo.day)}",
                            Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                        )
                        PhotoLabel(photo.day.let { LocalDate.ofEpochDay(it).format(shortDate) }, name)
                    }
                }
            }
        }
    }

    if (choosingAngle) AlertDialog(
        onDismissRequest = { choosingAngle = false },
        title = { Text("Import photos of which angle?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                angles.filter { it.active }.forEach { angle ->
                    TextButton({ choosingAngle = false; import(angle.id) }, Modifier.fillMaxWidth()) { Text(angle.name) }
                }
            }
        },
        confirmButton = { TextButton({ choosingAngle = false }) { Text("Cancel") } },
    )
}

/** One photo on the whole screen. Swiping goes through the album in the same order, or through one angle if [angleId] is not 0. */
@Composable
fun PhotoScreen(trackerId: Long, photoId: Long, angleId: Long, onBack: () -> Unit) = DarkPage {
    val context = LocalContext.current
    val app = context.app
    val live by app.journey(trackerId).collectAsStateWithLifecycle()
    val journey = live ?: return@DarkPage
    val angles = journey.angles
    val photos = remember(journey) { journey.photos.filter { angleId == 0L || it.angleId == angleId } }
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onBack() }
    if (photos.isEmpty()) return@DarkPage
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(photos.indexOfFirst { it.id == photoId }.coerceAtLeast(0)) { photos.size }
    val p = photos[pager.currentPage.coerceIn(photos.indices)]
    val zoom = remember(p.id) { Zoom() }
    val still = remember { Zoom() }
    var controls by rememberSaveable { mutableStateOf(true) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var movingAngle by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, pageSpacing = 16.dp, userScrollEnabled = zoom.scale == 1f, key = { photos.getOrNull(it)?.id ?: -1L }) { page ->
            val photo = photos.getOrNull(page) ?: return@HorizontalPager
            val own = if (photo.id == p.id) zoom else still
            Box(Modifier.fillMaxSize().clipToBounds().zoomable(own).doubleTapZoom(own, scope) { controls = !controls }) {
                BigPhoto(photo, "Photo, ${dayText(photo.day)}", Modifier.fillMaxSize().zoomed(own), ContentScale.Fit)
            }
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Darkroom, Color.Transparent))).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Column {
                    Text(angles.firstOrNull { it.id == p.angleId }?.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
                    Text(journeyLabel(journey.tracker.startDay, p.day) + ", " + dayText(p.day), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
            Column(Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Darkroom))).navigationBarsPadding().padding(vertical = 8.dp)) {
                if (photos.size > 1) PhotoStrip(photos, p.id) { photo -> scope.launch { pager.scrollToPage(photos.indexOf(photo)) } }
                Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceEvenly) {
                    // A camera photo keeps its real day; only imports can carry a wrong date.
                    if (!p.live) TextButton({ pickingDate = true }) { Text("Date") }
                    TextButton({ movingAngle = true }) { Text("Angle") }
                    TextButton({ shareFile(context, app.photos.file(p)) }) { Text("Share") }
                    TextButton({ deleting = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (pickingDate) DayDialog(
        p.day,
        onPick = { day -> scope.launch { app.dao.setDay(p.id, day) } },
        onClose = { pickingDate = false },
    )
    if (movingAngle) AlertDialog(
        onDismissRequest = { movingAngle = false },
        title = { Text("Move to which angle?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                angles.filter { it.active && it.id != p.angleId }.forEach { angle ->
                    TextButton(
                        { movingAngle = false; scope.launch { app.dao.setAngle(p.id, angle.id) } }, Modifier.fillMaxWidth(),
                    ) { Text(angle.name) }
                }
            }
        },
        confirmButton = { TextButton({ movingAngle = false }) { Text("Cancel") } },
    )
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete this photo?") },
        text = { Text("It will be erased from this phone and cannot be recovered.") },
        confirmButton = {
            TextButton({ deleting = false; scope.launch { app.photos.delete(p) } }) { Text("Delete") }
        },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
    )
}

fun shareFile(context: Context, file: File, type: String = "image/*") {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}
