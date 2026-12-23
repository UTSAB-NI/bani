package app.trackapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

class Point(val day: Long, val value: Double)

/** Round numbers from just below [low] to just above [high], two to five of them. */
fun gridLines(low: Double, high: Double): List<Double> {
    val span = (high - low).coerceAtLeast(1.0)
    val unit = 10.0.pow(floor(log10(span)))
    val step = listOf(0.2, 0.5, 1.0, 2.0, 5.0).map { it * unit }.first { span / it <= 3 }
    val first = floor(low / step) * step
    return generateSequence(first) { it + step }.takeWhile { it < high + step }.map { Math.round(it * 100) / 100.0 }.toList()
        .let { if (it.size < 2) it + (it.last() + step) else it }
}

@Composable
fun ChartsScreen(trackerId: Long, onBack: () -> Unit) {
    val journey by LocalContext.current.app.journey(trackerId).collectAsStateWithLifecycle()
    val today = rememberToday()
    var range by rememberSaveable { mutableIntStateOf(90) }
    Scaffold(topBar = { TopAppBar(title = { Text("Stats") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        val j = journey ?: return@Scaffold
        val from = today - range
        val numbers = remember(j, from) {
            j.items.filter { it.kind == ItemKind.NUMBER }
                .map { item -> item to j.entries.filter { it.itemId == item.id && it.day >= from }.map { Point(it.day, it.value) }.reversed() }
                .filter { it.second.isNotEmpty() }
        }
        val lifts = remember(j, from) {
            j.lifts.filter { it.day >= from }.groupBy { it.name.trim().lowercase() }.values.map { list ->
                val loaded = list.any { it.weight > 0 }
                val best = list.groupBy { it.day }.map { (day, l) -> Point(day, if (loaded) l.maxOf { it.weight } else l.maxOf { it.reps }.toDouble()) }
                "${list.first().name}, ${if (loaded) "heaviest (${j.weightUnit})" else "most reps"}" to best.sortedBy { it.day }
            }
        }
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30 days", 90 to "90 days", 365 to "Year", 36_500 to "All").forEach { (days, label) ->
                    FilterChip(range == days, { range = days }, { Text(label) })
                }
            }
            CareStats(j, from, today)
            if (numbers.isEmpty() && lifts.isEmpty()) Text(
                if (j.items.none { it.kind == ItemKind.NUMBER }) "Nothing to chart yet. Add a number, such as Weight (kg), with the pencil on the home page."
                else "Nothing logged in this time. Log numbers in Today and they appear here.",
            )
            numbers.forEach { (item, points) ->
                LineChart(item.name, points, goal = j.tracker.target.takeIf { item.care == Care.WEIGHT && j.tracker.goal == Goal.LOSE })
            }
            lifts.forEach { (name, points) -> LineChart(name, points) }
            ReportPanel(j, from, today)
        }
    }
}

/** One line over time. Tap or drag to read any day; otherwise the newest value shows. */
@Composable
private fun LineChart(title: String, points: List<Point>, goal: Double? = null) = Panel(gap = 0.dp) {
    var picked by remember(points) { mutableStateOf<Point?>(null) }
    val colors = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val pen = rememberTextMeasurer()
    val shown = picked ?: points.last()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Column(horizontalAlignment = Alignment.End) {
            Text(numberText(shown.value), style = MaterialTheme.typography.headlineSmall)
            Text(dayText(shown.day), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    val lines = remember(points, goal) { gridLines(minOf(points.minOf { it.value }, goal ?: Double.MAX_VALUE), maxOf(points.maxOf { it.value }, goal ?: -Double.MAX_VALUE)) }
    val first = points.first().day
    val span = (points.last().day - first).coerceAtLeast(1)
    val summary = "$title, ${points.size} entries, from ${numberText(points.first().value)} on ${dayText(first)} to ${numberText(points.last().value)} on ${dayText(points.last().day)}"
    val gutter = 44.dp
    Canvas(
        Modifier.fillMaxWidth().height(190.dp).padding(top = 8.dp).semantics { contentDescription = summary }
            .pointerInput(points) {
                fun pick(x: Float) {
                    val at = first + (x - gutter.toPx()) / (size.width - gutter.toPx() - 8.dp.toPx()) * span
                    picked = points.minBy { abs(it.day - at) }
                }
                detectHorizontalDragGestures(onDragStart = { pick(it.x) }, onDragEnd = { picked = null }, onDragCancel = { picked = null }) { change, _ -> pick(change.position.x) }
            }
            .pointerInput(points) {
                detectTapGestures { tap ->
                    val at = first + (tap.x - gutter.toPx()) / (size.width - gutter.toPx() - 8.dp.toPx()) * span
                    picked = points.minBy { abs(it.day - at) }
                }
            },
    ) {
        val left = gutter.toPx()
        val right = size.width - 8.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 24.dp.toPx()
        fun x(day: Long) = if (points.size == 1) (left + right) / 2 else left + (right - left) * (day - first) / span
        fun y(value: Double) = bottom - ((value - lines.first()) / (lines.last() - lines.first())).toFloat() * (bottom - top)
        lines.forEach { value ->
            drawLine(colors.outlineVariant, Offset(left, y(value)), Offset(right, y(value)), 1.dp.toPx())
            val text = pen.measure(numberText(value), small)
            drawText(text, topLeft = Offset(left - 8.dp.toPx() - text.size.width, y(value) - text.size.height / 2))
        }
        if (goal != null) {
            drawLine(
                colors.onSurfaceVariant, Offset(left, y(goal)), Offset(right, y(goal)), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
            )
            val text = pen.measure("Goal ${numberText(goal)}", small)
            drawText(text, topLeft = Offset(right - text.size.width, y(goal) - text.size.height - 2.dp.toPx()))
        }
        val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.day), y(p.value)) else lineTo(x(p.day), y(p.value)) } }
        if (points.size > 1) drawPath(
            Path().apply { addPath(path); lineTo(x(points.last().day), bottom); lineTo(left, bottom); close() },
            Brush.verticalGradient(listOf(colors.primary.copy(alpha = 0.26f), Color.Transparent), top, bottom),
        )
        drawPath(path, colors.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (picked != null) drawLine(colors.onSurfaceVariant, Offset(x(shown.day), top), Offset(x(shown.day), bottom), 1.dp.toPx())
        drawCircle(colors.surfaceContainer, 7.dp.toPx(), Offset(x(shown.day), y(shown.value)))
        drawCircle(colors.primary, 5.dp.toPx(), Offset(x(shown.day), y(shown.value)))
        val start = pen.measure(dayText(first), small)
        drawText(start, topLeft = Offset(left, size.height - start.size.height))
        if (points.size > 1) {
            val end = pen.measure(dayText(points.last().day), small)
            drawText(end, topLeft = Offset(right - end.size.width, size.height - end.size.height))
        }
    }
}
