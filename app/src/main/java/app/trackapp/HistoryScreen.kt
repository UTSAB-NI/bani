package app.trackapp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A calendar of every day, and what was done on the chosen one. Only notes can still be changed. */
@Composable
fun HistoryScreen(trackerId: Long, onBack: () -> Unit, onPhoto: (Long) -> Unit, onCharts: () -> Unit) {
    val app = LocalContext.current.app
    val journey by app.journey(trackerId).collectAsStateWithLifecycle()
    val today = rememberToday()
    var notesShown by rememberSaveable { mutableIntStateOf(20) } // a year of notes would slow the page down
    var chosen by rememberSaveable { mutableLongStateOf(today) }
    var monthStart by rememberSaveable { mutableLongStateOf(LocalDate.ofEpochDay(today).withDayOfMonth(1).toEpochDay()) }

    Scaffold(topBar = { TopAppBar(title = { Text("History") }, navigationIcon = { BackButton(onBack) }, actions = { TextButton(onCharts) { Text("Stats") } }) }) { inner ->
        val j = journey ?: return@Scaffold
        val care = remember(j, today) { careDays(j.items, j.entries, today) }
        val gym = j.tracker.kind == Kind.EXERCISE
        val workouts = remember(j) { j.workouts.map { it.day }.toSet() }
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 32.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            val month = YearMonth.from(LocalDate.ofEpochDay(monthStart))
            Panel(gap = 8.dp) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ monthStart = month.minusMonths(1).atDay(1).toEpochDay() }) { Text("Earlier") }
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                TextButton(
                    { monthStart = month.plusMonths(1).atDay(1).toEpochDay() },
                    enabled = month < YearMonth.from(LocalDate.ofEpochDay(today)),
                ) { Text("Later") }
            }
            AnimatedContent(month, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "month") { shown ->
                Month(
                    shown, today, chosen, j.leafDays,
                    { day -> if (gym) CareDay.KEPT.takeIf { day in workouts } else care.getOrNull(care.lastIndex - (today - day).toInt()) },
                    kept = if (gym) ", workout done" else ", all care done",
                ) { chosen = it }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Legend(if (gym) "Workout done" else "All care done") { drawCircle(Marigold) }
                if (!gym) {
                    val ring = MaterialTheme.colorScheme.outline
                    Legend("Care missed") { drawCircle(ring, size.width / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx())) }
                }
                Legend(if (gym) "Photo or number" else if (j.tracker.theme == Theme.FOOTBALL) "Logged" else "New leaf") { drawCircle(Leaf, 3.5.dp.toPx()) }
            }
            }

            Panel {
            Column {
                Text(dayText(chosen), style = MaterialTheme.typography.headlineSmall)
                Text(journeyLabel(j.tracker.startDay, chosen), color = quiet)
            }
            val reports = j.items.filter { it.kind == ItemKind.CHECK }
                .mapNotNull { item -> dayReport(item, j.entries, chosen, today, ::timeText)?.let { item to it } }
            reports.forEach { (item, report) ->
                Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    CareIcon(item.care, Modifier.size(40.dp))
                    Column {
                        Text(item.name, style = MaterialTheme.typography.titleMedium)
                        Text(report, color = quiet)
                    }
                }
            }
            val numbers = j.items.filter { it.kind == ItemKind.NUMBER }
                .mapNotNull { item -> j.entries.firstOrNull { it.itemId == item.id && it.day == chosen }?.let { item.name to it.value } }
            numbers.forEach { (name, value) -> Text("$name: ${numberText(value)}", style = MaterialTheme.typography.titleMedium) }
            val lifts = j.lifts.filter { it.day == chosen }
            lifts.forEach { Text("${it.name}: ${it.text(j.weightUnit)}", style = MaterialTheme.typography.titleMedium) }
            val visits = j.visits.filter { it.day == chosen }
            visits.forEach { Text(it.title + it.minute?.let { m -> " at ${timeText(m)}" }.orEmpty(), style = MaterialTheme.typography.titleMedium) }
            val photos = j.photos.filter { it.day == chosen }
            if (photos.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                photos.forEach { photo ->
                    val name = j.angles.firstOrNull { it.id == photo.angleId }?.name.orEmpty()
                    Column(Modifier.width(96.dp).clickable { onPhoto(photo.id) }) {
                        AsyncImage(
                            app.photos.file(photo), "Open $name photo",
                            Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop,
                        )
                        Text(name, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (reports.isEmpty() && lifts.isEmpty() && numbers.isEmpty() && photos.isEmpty() && visits.isEmpty()) Text("Nothing was logged on this day.", color = quiet)
            key(chosen) { NoteField(j.tracker, chosen, j.notes) }
            }

            val others = j.notes.filter { it.day != chosen }
            if (others.isNotEmpty()) Panel {
            Text("Other notes", style = MaterialTheme.typography.titleLarge)
            others.take(notesShown).forEach { note ->
                Column(
                    Modifier.fillMaxWidth().clickable {
                        chosen = note.day
                        monthStart = LocalDate.ofEpochDay(note.day).withDayOfMonth(1).toEpochDay()
                    }.padding(vertical = 4.dp),
                ) {
                    Text(dayText(note.day), style = MaterialTheme.typography.labelLarge)
                    Text(listOf(note.tagList().joinToString(", "), note.text).filter { it.isNotBlank() }.joinToString("\n"))
                }
            }
            if (others.size > notesShown) TextButton({ notesShown += 20 }) { Text("Show older notes") }
            }
        }
    }
}

@Composable
private fun Legend(text: String, mark: DrawScope.() -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(14.dp), mark)
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Month(month: YearMonth, today: Long, chosen: Long, leafDays: Set<Long>, care: (Long) -> CareDay?, kept: String, onChoose: (Long) -> Unit) = Column {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.clearAndSetSemantics {}) {
        DayOfWeek.entries.forEach {
            Text(
                it.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            )
        }
    }
    val lead = month.atDay(1).dayOfWeek.value - 1
    for (week in 0 until (lead + month.lengthOfMonth() + 6) / 7) Row {
        for (column in 0..6) {
            val number = week * 7 + column - lead + 1
            if (number !in 1..month.lengthOfMonth()) { Spacer(Modifier.weight(1f)); continue }
            val day = month.atDay(number).toEpochDay()
            val state = if (day <= today) care(day) else null
            val words = when (state) { CareDay.KEPT -> kept; CareDay.MISSED -> ", care missed"; else -> "" }
            Box(
                Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).clickable(enabled = day <= today) { onChoose(day) }
                    .semantics { contentDescription = dayText(day) + words; selected = day == chosen },
                Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                    val r = size.minDimension / 2
                    if (state == CareDay.KEPT) drawCircle(Marigold, r)
                    if (state == CareDay.MISSED) drawCircle(colors.outline, r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                    if (day == chosen) drawCircle(colors.primary, r + 3.dp.toPx(), style = Stroke(2.5.dp.toPx()))
                    if (day in leafDays) drawCircle(Leaf, 3.dp.toPx(), Offset(center.x, size.height - 5.dp.toPx()))
                }
                Text(
                    "$number", Modifier.clearAndSetSemantics {},
                    color = when { state == CareDay.KEPT -> Ink; day > today -> colors.outlineVariant; else -> colors.onSurface },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
