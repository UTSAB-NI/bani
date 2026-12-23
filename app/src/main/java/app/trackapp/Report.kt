package app.trackapp

import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every task's share of doses done, including finished and removed ones that were due in this time. */
@Composable
fun CareStats(j: Journey, from: Long, today: Long) {
    val stats = remember(j, from, today) {
        j.items.filter { it.kind == ItemKind.CHECK }.mapNotNull { item -> careStat(item, j.entries, from, today)?.let { item to it } }
    }
    if (stats.isNotEmpty()) Panel {
        Text("How regularly", style = MaterialTheme.typography.titleLarge)
        stats.forEach { (item, stat) ->
            Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                CareIcon(item.care, Modifier.size(40.dp))
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text("${stat.percent}%", style = MaterialTheme.typography.titleMedium)
                    }
                    LinearProgressIndicator({ stat.percent / 100f }, Modifier.fillMaxWidth(), color = Leaf, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, drawStopIndicator = {})
                    Text(statText(stat), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun statText(stat: CareStat) =
    "${stat.done} of ${stat.due} done" + stat.missedMost?.let { ". The ${ordinal(it)} dose is missed most" }.orEmpty()

/** Makes the PDF for the time range chosen above it. */
@Composable
fun ReportPanel(j: Journey, from: Long, today: Long) = Panel {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photos by rememberSaveable { mutableStateOf(true) }
    var notes by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    Text("Doctor report", style = MaterialTheme.typography.titleLarge)
    Text(
        "A PDF of the time chosen above: medicines, symptoms and numbers. It leaves this phone only if you share it.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(photos, { photos = !photos }, { Text("Photos") })
        FilterChip(notes, { notes = !notes }, { Text("Notes") })
    }
    OutlinedButton({
        busy = true
        scope.launch {
            try {
                shareFile(context, Report.write(context.app, j, reportLines(j, from, today, notes, ::timeText), photos), "application/pdf")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("Report", "Export failed", e)
                Toast.makeText(context, "Could not make the report. Free some storage and try again.", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }, enabled = !busy) { Text(if (busy) "Making the report" else "Share report") }
}

enum class Print(val size: Float, val bold: Boolean, val before: Float) { TITLE(22f, true, 0f), HEAD(15f, true, 16f), BODY(11.5f, false, 6f), SMALL(10f, false, 1f) }

/** The report in words, without its photos. */
fun reportLines(j: Journey, from: Long, today: Long, notes: Boolean, time: (Int) -> String): List<Pair<Print, String>> = buildList {
    val since = maxOf(from, j.tracker.startDay)
    add(Print.TITLE to "${j.tracker.name} report")
    add(Print.SMALL to "${dayText(since)} to ${dayText(today)}. Recorded by the user in the Bani app, not checked by a doctor.")

    val care = j.items.filter { it.kind == ItemKind.CHECK }.mapNotNull { item ->
        val stat = careStat(item, j.entries, since, today)
        if (stat == null && (!item.active || item.isFinished(today))) null else item to stat
    }
    if (care.isNotEmpty()) add(Print.HEAD to "Medicines and habits")
    care.forEach { (item, stat) ->
        add(Print.BODY to "${item.name}: " + if (stat == null) "no full record yet" else "${stat.percent}%, ${statText(stat)}")
        val end = item.endsOn
        add(Print.SMALL to listOfNotNull(
            scheduleText(item, time), item.hint.ifEmpty { null },
            when { !item.active -> "Stopped"; end == null -> null; item.isFinished(today) -> "Finished on ${dayText(end)}"; else -> "Until ${dayText(end)}" },
        ).joinToString(". "))
    }

    val inRange = j.notes.filter { it.day in since..today }
    val symptoms = inRange.flatMap { note -> note.tagList().map { it to note.day } }.groupBy({ it.first }, { it.second })
    if (symptoms.isNotEmpty()) add(Print.HEAD to "Symptoms")
    symptoms.entries.sortedByDescending { it.value.size }.forEach { (tag, days) ->
        add(Print.BODY to "$tag: ${days.size} ${if (days.size == 1) "day" else "days"}, last on ${dayText(days.max())}")
    }

    val numbers = j.items.filter { it.kind == ItemKind.NUMBER }
        .map { item -> item to j.entries.filter { it.itemId == item.id && it.day in since..today } }.filter { it.second.isNotEmpty() }
    if (numbers.isNotEmpty()) add(Print.HEAD to "Numbers")
    numbers.forEach { (item, list) -> // newest first
        add(Print.BODY to "${item.name}: ${numberText(list.last().value)} on ${dayText(list.last().day)}" +
            if (list.size > 1) ", ${numberText(list.first().value)} on ${dayText(list.first().day)}, ${list.size} entries" else "")
    }

    val written = inRange.filter { it.text.isNotBlank() }
    if (notes && written.isNotEmpty()) {
        add(Print.HEAD to "Notes")
        written.forEach { add(Print.BODY to "${dayText(it.day)}: ${it.text.trim()}") }
    }
}

object Report {
    // A4 in points.
    private const val WIDTH = 595
    private const val HEIGHT = 842
    private const val EDGE = 48f

    suspend fun write(app: TrackApp, j: Journey, lines: List<Pair<Print, String>>, photos: Boolean): File = withContext(Dispatchers.IO) {
        val file = File(File(app.cacheDir, VIDEO_DIR).apply { mkdirs() }, "bani-report-${LocalDate.now()}.pdf")
        val pdf = PdfDocument()
        try {
            var number = 0
            fun newPage() = pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++number).create())
            var page = newPage()
            var y = EDGE
            fun room(height: Float) {
                if (y + height <= HEIGHT - EDGE) return
                pdf.finishPage(page)
                page = newPage()
                y = EDGE
            }
            fun print(style: Print, text: String) {
                val pen = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = style.size
                    typeface = if (style.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    color = if (style == Print.SMALL) 0xFF555555.toInt() else 0xFF111111.toInt()
                }
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, pen, (WIDTH - 2 * EDGE).toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                y += style.before
                // Line by line, so a long note runs on to the next page. A heading takes its first line along.
                for (i in 0 until layout.lineCount) {
                    val height = (layout.getLineBottom(i) - layout.getLineTop(i)).toFloat()
                    room(if (style == Print.HEAD) height + 40 else height)
                    page.canvas.drawText(text.substring(layout.getLineStart(i), layout.getLineEnd(i)).trimEnd(), EDGE, y + layout.getLineBaseline(i) - layout.getLineTop(i), pen)
                    y += height
                }
            }
            lines.forEach { (style, text) -> print(style, text) }
            if (photos) {
                val wide = (WIDTH - 2 * EDGE - 16) / 2
                val tall = wide * 4 / 3
                val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
                j.angles.forEach { angle ->
                    val mine = j.photos.filter { it.angleId == angle.id } // newest first
                    if (mine.isEmpty()) return@forEach
                    room(tall + 70)
                    print(Print.HEAD, angle.name)
                    y += 6
                    listOf(mine.last(), mine.first()).distinct().forEachIndexed { side, photo ->
                        val left = EDGE + side * (wide + 16)
                        TimeLapse.picture(app, photo, 480, 640)?.let { image ->
                            // Centre crop to 3:4, like the album.
                            val w = minOf(image.width, image.height * 3 / 4)
                            val h = minOf(image.height, image.width * 4 / 3)
                            val from = Rect((image.width - w) / 2, (image.height - h) / 2, (image.width + w) / 2, (image.height + h) / 2)
                            page.canvas.drawBitmap(image, from, android.graphics.RectF(left, y, left + wide, y + tall), smooth)
                        }
                        page.canvas.drawText(dayText(photo.day), left, y + tall + 14, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF555555.toInt() })
                    }
                    y += tall + 20
                }
            }
            pdf.finishPage(page)
            file.outputStream().use { pdf.writeTo(it) }
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            pdf.close()
        }
        file
    }
}
