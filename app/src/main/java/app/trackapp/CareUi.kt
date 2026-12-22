package app.trackapp

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay

private val Water = Color(0xFF4FA8E8)
private const val TAU = 2 * PI.toFloat()

/** The scene that plays when a task is done, and what the pot says. [finale] means it was the last one today. */
class CareShow(val task: CareTask, val finale: Boolean, val line: String)

/** Minutes since midnight, kept current so tasks appear on time while the garden is open. */
@Composable
fun rememberMinute(): Int {
    fun now() = LocalTime.now().let { it.hour * 60 + it.minute }
    var minute by remember { mutableIntStateOf(now()) }
    LaunchedEffect(Unit) { while (true) { minute = now(); delay(20_000) } }
    return minute
}

/**
 * Open tasks bob on both sides of the plant. Every due item keeps its own spot, even once done,
 * so nothing slides under a finger and gets ticked by mistake. If the space below the speech bubble
 * is too short for all, open tasks take turns; the daily log always lists everything.
 */
@Composable
fun CareTasks(
    due: List<Item>, tasks: List<CareTask>, onDone: (CareTask) -> Unit,
    week: (Item) -> String?, urgent: (Item) -> Boolean, modifier: Modifier,
) = BoxWithConstraints(modifier) {
    val text = LocalDensity.current.fontScale
    val perSide = ((maxHeight - (30 + 130 * text).dp) / (64 + 40 * text).dp).toInt().coerceIn(1, 3)
    val spots = if (due.size <= perSide * 2) due else due.filter { d -> tasks.any { it.item.id == d.id } }.take(perSide * 2)
    val loop = rememberInfiniteTransition(label = "bob")
    val time = loop.animateFloat(0f, TAU, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "bob")
    Row(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
        for (side in 0..1) Column(
            Modifier.width(108.dp).fillMaxHeight(), Arrangement.spacedBy(10.dp, Alignment.Bottom), Alignment.CenterHorizontally,
        ) {
            spots.filterIndexed { i, _ -> i % 2 != side }.forEachIndexed { i, item ->
                val task = tasks.firstOrNull { it.item.id == item.id }
                val shown = animateFloatAsState(if (task == null) 0f else 1f, bouncy(), label = "task")
                Column(
                    Modifier.graphicsLayer {
                        val s = shown.value
                        // Done tasks pop away; reading time only while shown lets finished ones rest.
                        alpha = s.coerceIn(0f, 1f); scaleX = s; scaleY = s
                        if (s > 0f) translationY = 5.dp.toPx() * sin(time.value + i * 1.7f + side * 2.6f)
                    }
                        .then(
                            if (task == null) Modifier.clearAndSetSemantics {}
                            else Modifier.clickable(onClickLabel = "Mark done", role = Role.Button) { onDone(task) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CareIcon(item.care, Modifier.size(62.dp))
                    Text(
                        listOfNotNull(
                            item.name, week(item)?.let { if (urgent(item)) "$it, due today" else it }, item.hint.ifEmpty { null },
                        ).joinToString("\n"),
                        Modifier.background(if (urgent(item)) Marigold else Color.White, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                        color = Ink, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                        maxLines = 5, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun CareIcon(care: Care, modifier: Modifier) = Canvas(modifier.background(Color.White, CircleShape)) {
    val u = size.minDimension
    drawCircle(Marigold, u * 0.47f, style = Stroke(u * 0.05f))
    when (care) {
        Care.PILL -> rotate(-40f) {
            val box = Size(u * 0.54f, u * 0.24f)
            val at = Offset(center.x - box.width / 2, center.y - box.height / 2)
            drawRoundRect(Blossom, at, box, CornerRadius(box.height / 2))
            drawRoundRect(Cobalt, at, Size(box.width / 2, box.height), CornerRadius(box.height / 2))
            drawRect(Cobalt, Offset(center.x - box.width * 0.2f, at.y), Size(box.width * 0.2f, box.height))
        }
        Care.DROPS -> drawPath(drop(center + Offset(0f, u * 0.05f), u * 0.2f), Water)
        Care.WASH -> {
            drawRoundRect(Leaf, Offset(u * 0.35f, u * 0.38f), Size(u * 0.3f, u * 0.38f), CornerRadius(u * 0.07f))
            drawRect(Leaf, Offset(u * 0.46f, u * 0.27f), Size(u * 0.08f, u * 0.12f))
            drawRoundRect(Leaf, Offset(u * 0.36f, u * 0.23f), Size(u * 0.2f, u * 0.07f), CornerRadius(u * 0.03f))
            drawCircle(Color.White, u * 0.07f, Offset(u * 0.5f, u * 0.57f))
        }
        Care.OTHER -> drawFlower(center, u * 0.28f)
        Care.WORKOUT -> withTransform({ scale(u / 64f, u / 64f, Offset.Zero) }) { drawBell(Offset(32f, 32f), turn = -28f) }
        Care.WEIGHT -> {
            drawRoundRect(Water, Offset(u * 0.22f, u * 0.25f), Size(u * 0.56f, u * 0.53f), CornerRadius(u * 0.14f))
            drawArc(Color.White, 180f, 180f, true, Offset(u * 0.34f, u * 0.32f), Size(u * 0.32f, u * 0.32f))
            drawLine(Color(0xFFE5533D), Offset(u * 0.5f, u * 0.47f), Offset(u * 0.56f, u * 0.38f), u * 0.04f, StrokeCap.Round)
        }
        Care.PHOTO -> {
            drawRoundRect(Ink, Offset(u * 0.2f, u * 0.33f), Size(u * 0.6f, u * 0.43f), CornerRadius(u * 0.11f))
            drawRoundRect(Ink, Offset(u * 0.39f, u * 0.25f), Size(u * 0.22f, u * 0.13f), CornerRadius(u * 0.05f))
            drawCircle(Color.White, u * 0.14f, Offset(u * 0.5f, u * 0.55f))
            drawCircle(Water, u * 0.08f, Offset(u * 0.5f, u * 0.55f))
        }
    }
}

private fun drop(center: Offset, r: Float) = Path().apply {
    moveTo(center.x, center.y - r * 1.5f)
    cubicTo(center.x + r * 0.4f, center.y - r * 0.8f, center.x + r, center.y - r * 0.3f, center.x + r, center.y + r * 0.2f)
    cubicTo(center.x + r, center.y + r * 1.3f, center.x - r, center.y + r * 1.3f, center.x - r, center.y + r * 0.2f)
    cubicTo(center.x - r, center.y - r * 0.3f, center.x - r * 0.4f, center.y - r * 0.8f, center.x, center.y - r * 1.5f)
}

/** Two shrinking hops, as a fraction of the scene unit. */
fun potHop(p: Float): Float = if (p < 0.5f) abs(sin(p * 2 * TAU)) * (0.5f - p) * 0.14f else 0f

/** Same frame as [GardenScene], so effects land on the plant. */
@Composable
fun CareScene(show: CareShow, progress: () -> Float, modifier: Modifier) = Canvas(modifier) {
    val p = progress()
    if (p >= 1f) return@Canvas
    val u = min(size.width, size.height * 0.62f)
    val soil = Offset(size.width / 2, size.height * 0.9f - u * 0.235f)
    when (show.task.item.care) {
        Care.DROPS -> rain(p, soil, u)
        Care.WASH -> foam(p, soil, u)
        Care.PILL -> sparkles(p, soil, u)
        Care.WORKOUT -> petals(p, soil, u, 44)
        Care.OTHER, Care.WEIGHT, Care.PHOTO -> petals(p, soil, u, 14)
    }
    if (show.finale) {
        petals(p, soil, u, 40)
        for (i in 0..2) butterfly(p, i, soil, u)
    }
}

/** Fades in and out at the ends of a scene. */
private fun edge(p: Float) = (min(p, 1 - p) * 6).coerceIn(0f, 1f)
/** Even but irregular-looking spread of 0..1 values. */
private fun spread(i: Int, step: Float = 0.618f) = (i * step) % 1f

private fun DrawScope.rain(p: Float, soil: Offset, u: Float) {
    val cloud = Offset(soil.x + u * 0.5f * (1 - (p * 4).coerceAtMost(1f)), soil.y - u * 0.62f)
    for (i in 0 until 26) {
        val fall = p * 3.2f - spread(i) * 1.1f
        if (fall !in 0f..2f) continue
        val at = Offset(soil.x + u * 0.4f * (spread(i, 0.367f) - 0.5f), cloud.y + (soil.y - cloud.y) * (fall % 1f))
        drawPath(drop(at, u * 0.014f), Water, alpha = edge(p))
    }
    for ((dx, dy, r) in listOf(Triple(-0.13f, 0.02f, 0.075f), Triple(0f, -0.03f, 0.1f), Triple(0.13f, 0.02f, 0.08f), Triple(0.05f, 0.04f, 0.07f), Triple(-0.05f, 0.04f, 0.07f)))
        drawCircle(Color.White, u * r, cloud + Offset(dx * u, dy * u), alpha = edge(p))
}

private fun DrawScope.foam(p: Float, soil: Offset, u: Float) {
    for (i in 0 until 34) {
        val rise = p * 1.7f - spread(i) * 0.7f
        if (rise !in 0f..1f) continue
        val r = u * (0.018f + 0.04f * spread(i, 0.271f)) * (0.4f + rise)
        val at = Offset(
            soil.x + u * 0.55f * (spread(i, 0.367f) - 0.5f) + u * 0.03f * sin(rise * 9 + i), soil.y + u * 0.08f - u * 0.75f * rise,
        )
        val fade = (1 - rise) * 2
        drawCircle(Color(0xFFD9F1FF), r, at, alpha = (0.55f * fade).coerceIn(0f, 0.55f))
        drawCircle(Color.White, r, at, alpha = fade.coerceIn(0f, 1f), style = Stroke(u * 0.005f))
        drawCircle(Color.White, r * 0.2f, at + Offset(-r * 0.35f, -r * 0.35f), alpha = fade.coerceIn(0f, 1f))
    }
}

private fun DrawScope.sparkles(p: Float, soil: Offset, u: Float) {
    for (i in 0 until 28) {
        val rise = p * 1.6f - spread(i) * 0.6f
        if (rise !in 0f..1f) continue
        val at = Offset(soil.x + u * 0.24f * sin(rise * TAU * 1.3f + i * 2.4f), soil.y - u * 0.62f * rise)
        val r = u * 0.034f * sin(rise * PI.toFloat())
        val star = Path().apply {
            moveTo(at.x, at.y - r)
            quadraticTo(at.x, at.y, at.x + r, at.y); quadraticTo(at.x, at.y, at.x, at.y + r)
            quadraticTo(at.x, at.y, at.x - r, at.y); quadraticTo(at.x, at.y, at.x, at.y - r)
        }
        drawPath(star, if (i % 3 == 0) Color.White else Marigold)
    }
}

private fun DrawScope.petals(p: Float, soil: Offset, u: Float, count: Int) {
    val colors = listOf(Blossom, Marigold, LeafLight, Color.White)
    for (i in 0 until count) {
        val fly = (p * 1.3f - spread(i) * 0.25f).coerceIn(0f, 1f)
        if (fly == 0f) continue
        // Thrown up from the pot, then drifting down.
        val at = Offset(
            soil.x + size.width * 0.95f * (spread(i, 0.367f) - 0.5f) * min(fly * 2.2f, 1f) + u * 0.03f * sin(fly * 12 + i),
            soil.y - u * (0.5f + 0.5f * spread(i, 0.271f)) * 4 * fly * (1 - fly) + u * 0.3f * fly,
        )
        rotate(fly * 720 * (if (i % 2 == 0) 1 else -1) + i * 40, at) {
            drawOval(colors[i % 4], at - Offset(u * 0.02f, u * 0.011f), Size(u * 0.04f, u * 0.022f), alpha = edge(p))
        }
    }
}

private fun DrawScope.butterfly(p: Float, i: Int, soil: Offset, u: Float) {
    val a = p * TAU * 1.2f + i * TAU / 3
    val at = Offset(soil.x + u * 0.36f * sin(a), soil.y - u * (0.32f + 0.12f * i) + u * 0.08f * sin(a * 2.3f))
    val wing = u * 0.045f * (0.35f + 0.65f * abs(sin(p * 60 + i)))
    val color = listOf(Blossom, Color(0xFFB79CF2), Marigold)[i]
    for (side in listOf(-1, 1)) {
        drawOval(color, Offset(if (side < 0) at.x - wing else at.x, at.y - u * 0.035f), Size(wing, u * 0.045f), alpha = edge(p))
        drawOval(color, Offset(if (side < 0) at.x - wing * 0.75f else at.x, at.y), Size(wing * 0.75f, u * 0.032f), alpha = edge(p))
    }
    drawLine(Ink, at - Offset(0f, u * 0.025f), at + Offset(0f, u * 0.025f), u * 0.007f, alpha = edge(p))
}

/** How soon a reminder comes back while its task is not done. */
@Composable
fun RepeatChips(every: Int, onPick: (Int) -> Unit) = Column {
    Text("Repeat until done", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours").forEach { (minutes, label) ->
            FilterChip(every == minutes, { onPick(minutes) }, { Text(label) })
        }
    }
}

private enum class Often(val label: String) { DAILY("Every day"), WEEKDAYS("Set weekdays"), WEEKLY("Times a week") }

/** Everything about one care task: what, which days, which times. */
@Composable
fun CareSheet(item: Item, onSave: (Item) -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable(item.id) { mutableStateOf(item.name) }
    var hint by rememberSaveable(item.id) { mutableStateOf(item.hint) }
    var care by rememberSaveable(item.id) { mutableStateOf(item.care) }
    var days by rememberSaveable(item.id) { mutableIntStateOf(item.days) }
    var times by rememberSaveable(item.id) { mutableStateOf(item.timeList()) }
    var often by rememberSaveable(item.id) {
        mutableStateOf(when { item.weekly > 0 -> Often.WEEKLY; item.days == EVERY_DAY -> Often.DAILY; else -> Often.WEEKDAYS })
    }
    var every by rememberSaveable(item.id) { mutableIntStateOf(item.repeatEvery) }
    var goal by rememberSaveable(item.id) { mutableIntStateOf(item.weekly.coerceAtLeast(1)) }
    var addingTime by rememberSaveable { mutableStateOf(false) }

    // The gym counts workouts, so that task always stays a weekly goal and cannot be renamed or removed.
    val workout = item.care == Care.WORKOUT

    Sheet(onClose) { close ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val words = KeyboardOptions(KeyboardCapitalization.Sentences)
            if (workout) Text("Workouts a week", style = MaterialTheme.typography.headlineSmall)
            else OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, keyboardOptions = words)
            if (!workout) OutlinedTextField(
                hint, { hint = it }, Modifier.fillMaxWidth(), label = { Text("Instruction, such as Empty stomach") },
                singleLine = true, keyboardOptions = words,
            )
            if (!workout) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Care.entries.filter { it.pickable }.forEach { FilterChip(care == it, { care = it }, { Text(it.label) }) }
            }
            if (!workout) Text("How often", style = MaterialTheme.typography.titleLarge)
            if (!workout) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Often.entries.forEach { FilterChip(often == it, { often = it; if (it == Often.WEEKLY) times = times.take(1) }, { Text(it.label) }) }
            }
            if (often == Often.WEEKLY) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..if (workout) 7 else 6).forEach { n ->
                        FilterChip(goal == n, { goal = n }, { Text("$n") }, Modifier.semantics { contentDescription = if (n == 1) "Once a week" else "$n times a week" })
                    }
                }
                Text("On any days you like, Monday to Sunday.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (often == Often.WEEKDAYS) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                DayOfWeek.entries.forEach { d ->
                    val bit = 1 shl d.value - 1
                    val on = days and bit != 0
                    Text(
                        d.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        Modifier.weight(1f)
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(14.dp))
                            // At least one day must stay on.
                            .clickable(role = Role.Checkbox) { if (days xor bit != 0) days = days xor bit }
                            .semantics {
                                contentDescription = d.getDisplayName(TextStyle.FULL, Locale.getDefault()) + if (on) ", on" else ", off"
                            }
                            .padding(vertical = 13.dp),
                        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    )
                }
            }
            Text(if (often == Often.WEEKLY) "Reminder time" else "Reminder times", style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                times.forEach { t ->
                    InputChip(
                        false, { times = times - t }, { Text(timeText(t)) },
                        Modifier.semantics { contentDescription = "Remove ${timeText(t)}" }, trailingIcon = { Text("×") },
                    )
                }
                if (times.size < if (often == Often.WEEKLY) 1 else MAX_TIMES) FilterChip(false, { addingTime = true }, { Text("+ Add time") })
            }
            if (times.isEmpty()) Text("Without a time it counts once a day and sends no reminder.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else if (often == Often.WEEKLY) Text(
                "One reminder a day until you reach the goal. Repeats start only when the week is running out.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (times.isNotEmpty()) RepeatChips(every) { every = it }
            GameButton(
                "Save",
                {
                    onSave(
                        item.copy(
                            name = name.trim(), hint = hint.trim(), care = care, times = times.joinToString(","),
                            days = if (often == Often.DAILY) EVERY_DAY else days, weekly = if (often == Often.WEEKLY) goal else 0,
                            repeatEvery = every,
                        )
                    )
                    close()
                },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank(),
            )
            if (!workout) TextButton({ onRemove(); close() }) { Text("Remove task", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (addingTime) TimeDialog(times.lastOrNull() ?: 480, { times = (times + it).distinct().sorted() }, { addingTime = false })
}
