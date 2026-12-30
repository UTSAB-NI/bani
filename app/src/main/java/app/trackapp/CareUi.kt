package app.trackapp

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Water = Color(0xFF4FA8E8)
private const val TAU = 2 * PI.toFloat()

/** The scene that plays when a task is done, and what the pot says. [finale] means it was the last one today. */
class CareShow(val task: CareTask, val finale: Boolean, val line: String)

/** Runs [update] at once and every 20 seconds, but only while the app is on the screen. */
@Composable
fun WhileShown(update: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { update(); delay(20_000) } } }
}

/** Minutes since midnight, kept current so tasks appear on time while the garden is open. */
@Composable
fun rememberMinute(): Int {
    fun now() = LocalTime.now().let { it.hour * 60 + it.minute }
    var minute by remember { mutableIntStateOf(now()) }
    WhileShown { minute = now() }
    return minute
}

/**
 * Open tasks bob on both sides of the plant, earliest first: down the left side, then down the right, or where the user put them ([own]). What belongs to
 * [now] glows and the rest is faded until its time, but can still be done. Every task keeps its own spot, even once done,
 * so nothing slides under a finger and gets ticked by mistake. If the space below the header
 * is short, the icons shrink; if that is not enough, open tasks take turns, and a button leads to the daily log, which lists everything.
 * A tap shows a task's instructions, holding finishes it.
 */
@Composable
fun CareTasks(
    all: List<CareTask>, own: Places?, now: Part?, isOpen: (CareTask) -> Boolean, onDone: (CareTask) -> Unit,
    week: (Item) -> String?, urgent: (Item) -> Boolean,
    onEdit: (Item) -> Unit, onMore: () -> Unit, modifier: Modifier, stadium: Boolean = false,
) = BoxWithConstraints(modifier) {
    val text = LocalDensity.current.fontScale
    // The stadium has no speech bubble under its header.
    val room = maxHeight - (30 + (if (stadium) 50 else 130) * text).dp
    fun perSide(icon: Int) = (room / (icon + 2 + 40 * text).dp).toInt().coerceIn(1, PER_SIDE)
    val today = all.toSet()
    val mine = own?.let { p -> Places(p.left.filter { it in today }, p.right.filter { it in today }) }
    val rows = if (mine == null) (all.size + 1) / 2 else maxOf(mine.left.size, mine.right.size)
    val icon = if (rows <= perSide(62)) 62 else 48
    val perSide = perSide(icon)
    val spots = if (mine == null) places(fitting(all, perSide * 2, now, isOpen), null)
    else Places(fitting(mine.left, perSide, now, isOpen), fitting(mine.right, perSide, now, isOpen))
    val more = all.count { isOpen(it) && it !in spots.left && it !in spots.right }
    val nowOpen = all.any { it.part == now && isOpen(it) }
    val time = rememberLoop(3200)
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
        for (side in 0..1) Column(
            Modifier.width(108.dp).fillMaxHeight(), Arrangement.spacedBy(10.dp, Alignment.Bottom), Alignment.CenterHorizontally,
        ) {
            (if (side == 0) spots.left else spots.right).forEachIndexed { i, task ->
                val item = task.item
                val open = isOpen(task)
                val shown = animateFloatAsState(if (open) 1f else 0f, bouncy(), label = "task")
                val focus = task.focus(now, nowOpen)
                val front = animateFloatAsState(if (focus == Focus.LATER) 0f else 1f, tween(600), label = "focus")
                val held = remember(item.id, task.slot) { Animatable(0f) }
                LaunchedEffect(held, open) { held.snapTo(0f) } // an undone task comes back without its full ring
                Column(
                    Modifier.graphicsLayer {
                        val s = shown.value
                        // Done tasks pop away; reading time only while shown lets finished ones rest.
                        alpha = s.coerceIn(0f, 1f) * (0.65f + 0.35f * front.value)
                        scaleX = s * (0.86f + 0.14f * front.value); scaleY = scaleX
                        if (s > 0f) translationY = 5.dp.toPx() * sin(time.value * TAU + i * 1.7f + side * 2.6f)
                    }
                        .then(
                            if (!open) Modifier.clearAndSetSemantics {}
                            // Below 0 are buttons that only open something, such as the camera.
                            else if (item.id < 0) Modifier.clickable(onClickLabel = if (item.care == Care.PHOTO) "Take photo" else "Open", role = Role.Button) { onDone(task) }
                            else Modifier.holdToFinish(held, onTap = { opened = task.key }) { onDone(task) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        CareIcon(item.care, Modifier.graphicsLayer { scaleX = 1 + 0.12f * held.value; scaleY = scaleX }.drawWithContent {
                            if (focus == Focus.NOW) {
                                val glow = size.width / 2 + (11 + 3 * sin(time.value * TAU)).dp.toPx()
                                drawCircle(Brush.radialGradient(0.72f to Marigold, 1f to Marigold.copy(alpha = 0f), radius = glow), glow)
                            }
                            drawContent()
                            // Outside the icon, where a finger does not hide it.
                            if (held.value > 0f) drawArc(
                                Leaf, -90f, 360f * held.value, false, Offset(-5.dp.toPx(), -5.dp.toPx()), Size(size.width + 10.dp.toPx(), size.height + 10.dp.toPx()),
                                style = Stroke(6.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }.size(icon.dp))
                        PartBadge(task.part, Modifier.align(Alignment.TopEnd).size((icon * 0.36f).dp))
                    }
                    Text(
                        listOfNotNull(
                            item.name, task.turn, week(item)?.let { if (urgent(item)) "$it, due today" else it },
                        ).joinToString("\n"),
                        Modifier.background(if (urgent(item)) Marigold else if (stadium) Color(0xD90B1238) else Color.White, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                        color = if (stadium && !urgent(item)) Color.White else Ink, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                        maxLines = 5, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (more > 0) Text(
        "+$more more",
        // Small and at the very edge, to clear the pot and the player; the touch area reaches above it.
        Modifier.align(Alignment.BottomCenter).offset(y = 9.dp).clickable(onClickLabel = "Open today's list", role = Role.Button, onClick = onMore)
            .padding(top = 24.dp).background(Ink, CircleShape).padding(horizontal = 12.dp, vertical = 3.dp),
        Color.White, style = MaterialTheme.typography.labelMedium,
    )
    all.firstOrNull { it.key == opened && isOpen(it) }?.let { task ->
        TaskSheet(task, onEdit = { opened = null; onEdit(task.item) }) { opened = null }
    }
}

/** What to know about a task before doing it. Holding its button is still the way to finish it. */
@Composable
private fun TaskSheet(task: CareTask, onEdit: () -> Unit, onClose: () -> Unit) = Sheet(onClose) {
    val item = task.item
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                CareIcon(item.care, Modifier.size(72.dp))
                PartBadge(task.part, Modifier.align(Alignment.TopEnd).size(26.dp).clearAndSetSemantics {})
            }
            Column {
                Text(listOfNotNull(item.name, task.turn).joinToString(", "), style = MaterialTheme.typography.headlineSmall)
                Text(
                    task.part.label + (item.timeList().getOrNull(task.slot)?.let { ", reminder at ${timeText(it)}" } ?: ", no reminder"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (item.hint.isEmpty()) Text("No instructions yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Text(item.hint, style = MaterialTheme.typography.titleLarge)
        Text(
            "To finish it, hold its button on the home page for 1 second.",
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium).padding(16.dp),
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        TextButton(onEdit, Modifier.align(Alignment.CenterHorizontally)) { Text(if (item.hint.isEmpty()) "Add instructions" else "Edit task") }
    }
}

/** A sun, a low sun or a moon. Any time has no badge. */
@Composable
fun PartBadge(part: Part, modifier: Modifier = Modifier) {
    val (icon, color) = when (part) {
        Part.MORNING -> R.drawable.ic_morning to Color(0xFFC96A00)
        Part.AFTERNOON -> R.drawable.ic_afternoon to Color(0xFFD1492E)
        Part.EVENING -> R.drawable.ic_evening to Color(0xFF4450BE)
        Part.ANY -> return
    }
    Icon(painterResource(icon), part.label, modifier.background(Color.White, CircleShape).padding(1.5.dp).background(color, CircleShape).padding(3.dp), Color.White)
}

private const val HOLD = 1000L

/**
 * Holding fills [held] and then calls [onDone], so a stray touch marks nothing. Letting go early calls [onTap].
 * It takes [HOLD], or the touch and hold delay from the Android settings if that is longer. A screen reader finishes with its normal double tap.
 */
@Composable
private fun Modifier.holdToFinish(held: Animatable<Float, AnimationVector1D>, onTap: () -> Unit, onDone: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDone)
    val tap by rememberUpdatedState(onTap)
    return semantics {
        role = Role.Button
        onClick("Mark done") { done(); true }
        customActions = listOf(CustomAccessibilityAction("Show instructions") { tap(); true })
    }.pointerInput(held) {
        detectTapGestures(
            onPress = {
                val time = maxOf(HOLD, viewConfiguration.longPressTimeoutMillis)
                var full = false
                val fill = scope.launch {
                    launch { held.animateTo(1f, tween(time.toInt(), easing = LinearEasing)) }
                    delay(time) // not the animation's end, which comes at once if animations are off
                    full = true
                    done()
                }
                var released = false
                try {
                    released = tryAwaitRelease()
                } finally {
                    if (!full) {
                        fill.cancel()
                        scope.launch { held.animateTo(0f, tween(160)) }
                    }
                }
                if (released && !full) tap()
            },
        )
    }
}

@Composable
fun CareIcon(care: Care, modifier: Modifier) = Canvas(modifier.background(Color.White, CircleShape)) { careIcon(care) }

fun DrawScope.careIcon(care: Care) {
    val u = size.minDimension
    // A gold rim around a softly lit face.
    drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE28A), Color(0xFFD8921A))), u * 0.5f)
    drawCircle(Brush.verticalGradient(listOf(Color.White, Color(0xFFDCE5F5))), u * 0.435f)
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
        Care.VITAMIN -> rotate(-40f) { // a golden softgel
            drawOval(Color(0xFFE08A00), Offset(u * 0.22f, u * 0.345f), Size(u * 0.56f, u * 0.31f))
            drawOval(Marigold, Offset(u * 0.25f, u * 0.36f), Size(u * 0.5f, u * 0.24f))
            drawOval(Color.White, Offset(u * 0.33f, u * 0.4f), Size(u * 0.2f, u * 0.06f), alpha = 0.8f)
        }
        Care.INJECTION -> rotate(45f) {
            drawLine(Ink, Offset(u * 0.5f, u * 0.66f), Offset(u * 0.5f, u * 0.86f), u * 0.025f, StrokeCap.Round)
            drawLine(Ink, Offset(u * 0.5f, u * 0.16f), Offset(u * 0.5f, u * 0.32f), u * 0.05f)
            drawLine(Ink, Offset(u * 0.41f, u * 0.16f), Offset(u * 0.59f, u * 0.16f), u * 0.05f, StrokeCap.Round)
            drawRoundRect(Color(0xFFBBD9EE), Offset(u * 0.41f, u * 0.3f), Size(u * 0.18f, u * 0.37f), CornerRadius(u * 0.03f))
            drawRoundRect(Blossom, Offset(u * 0.41f, u * 0.44f), Size(u * 0.18f, u * 0.23f), CornerRadius(u * 0.03f))
            drawLine(Ink, Offset(u * 0.37f, u * 0.3f), Offset(u * 0.63f, u * 0.3f), u * 0.045f, StrokeCap.Round)
        }
        Care.ROLLER -> rotate(35f) {
            drawLine(Cobalt, Offset(u * 0.5f, u * 0.44f), Offset(u * 0.5f, u * 0.82f), u * 0.1f, StrokeCap.Round)
            for (i in 0..5) for (y in listOf(0.2f, 0.45f)) drawCircle(Ink, u * 0.018f, Offset(u * (0.315f + 0.074f * i), u * y))
            drawRoundRect(Color(0xFF7890A5), Offset(u * 0.27f, u * 0.215f), Size(u * 0.46f, u * 0.22f), CornerRadius(u * 0.06f))
            for (i in 0..4) drawLine(Color.White, Offset(u * (0.35f + 0.075f * i), u * 0.25f), Offset(u * (0.35f + 0.075f * i), u * 0.4f), u * 0.02f, StrokeCap.Round)
        }
        Care.WATER -> {
            fun glass(top: Float, inset: Float) = Path().apply {
                val slope = (top - 0.24f) * 0.13f
                moveTo(u * (0.3f + slope + inset), u * top); lineTo(u * (0.7f - slope - inset), u * top)
                lineTo(u * (0.64f - inset), u * (0.78f - inset)); lineTo(u * (0.36f + inset), u * (0.78f - inset)); close()
            }
            drawPath(glass(0.24f, 0f), Color(0xFFC3DDEE))
            drawPath(glass(0.4f, 0.03f), Water)
            drawLine(Color.White, Offset(u * 0.41f, u * 0.46f), Offset(u * 0.43f, u * 0.68f), u * 0.03f, StrokeCap.Round, alpha = 0.7f)
        }
        Care.FOOD -> { // an apple
            for (x in listOf(0.41f, 0.59f)) drawOval(Color(0xFFE5533D), Offset(u * (x - 0.17f), u * 0.35f), Size(u * 0.34f, u * 0.42f))
            drawLine(Color(0xFF8A5A3A), Offset(u * 0.5f, u * 0.4f), Offset(u * 0.53f, u * 0.23f), u * 0.04f, StrokeCap.Round)
            rotate(-25f, Offset(u * 0.62f, u * 0.27f)) { drawOval(Leaf, Offset(u * 0.53f, u * 0.22f), Size(u * 0.18f, u * 0.09f)) }
            drawOval(Color.White, Offset(u * 0.31f, u * 0.43f), Size(u * 0.07f, u * 0.13f), alpha = 0.6f)
        }
        Care.SLEEP -> {
            fun disc(x: Float, y: Float, r: Float) = Path().apply { addOval(Rect(Offset(u * x, u * y), u * r)) }
            drawPath(Path.combine(PathOperation.Difference, disc(0.47f, 0.52f, 0.27f), disc(0.6f, 0.43f, 0.23f)), Cobalt)
            drawCircle(Marigold, u * 0.045f, Offset(u * 0.62f, u * 0.38f))
            drawCircle(Marigold, u * 0.03f, Offset(u * 0.73f, u * 0.52f))
        }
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
        Care.DROPS, Care.WATER -> rain(p, soil, u)
        Care.WASH -> foam(p, soil, u)
        Care.PILL, Care.VITAMIN, Care.INJECTION, Care.SLEEP -> sparkles(p, soil, u)
        Care.WORKOUT -> petals(p, soil, u, 44)
        Care.OTHER, Care.FOOD, Care.ROLLER, Care.WEIGHT, Care.PHOTO -> petals(p, soil, u, 14)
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

private enum class Often(val label: String) { DAILY("Every day"), WEEKDAYS("Set weekdays"), WEEKLY("Times a week"), INTERVAL("Every few days") }

private fun badgeIcon(part: Part): (@Composable () -> Unit)? =
    if (part == Part.ANY) null else { { PartBadge(part, Modifier.size(24.dp).clearAndSetSemantics {}) } }

@Composable
private fun PartChips(chosen: Part, onChoose: (Part) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Part.entries.forEach { FilterChip(chosen == it, { onChoose(it) }, { Text(it.label) }, leadingIcon = badgeIcon(it)) }
}

/** Everything about one care task: what, which days, which times. */
@Composable
fun CareSheet(item: Item, started: Long?, taken: (String) -> Boolean, onSave: (Item) -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable(item.id) { mutableStateOf(item.name) }
    var hint by rememberSaveable(item.id) { mutableStateOf(item.hint) }
    var care by rememberSaveable(item.id) { mutableStateOf(item.care) }
    var days by rememberSaveable(item.id) { mutableIntStateOf(item.days) }
    var times by rememberSaveable(item.id) { mutableStateOf(item.timeList()) }
    var often by rememberSaveable(item.id) {
        mutableStateOf(when { item.weekly > 0 -> Often.WEEKLY; item.every != 0 -> Often.INTERVAL; item.days == EVERY_DAY -> Often.DAILY; else -> Often.WEEKDAYS })
    }
    var every by rememberSaveable(item.id) { mutableIntStateOf(item.repeatEvery) }
    var goal by rememberSaveable(item.id) { mutableIntStateOf(item.weekly.coerceAtLeast(1)) }
    var addingTime by rememberSaveable { mutableStateOf(false) }
    var part by rememberSaveable(item.id) { mutableStateOf(item.part) }
    var parts by rememberSaveable(item.id) { mutableStateOf(item.timeList().mapIndexed { slot, t -> t to item.partOf(slot) }.toMap()) }
    fun partFor(t: Int) = parts[t] ?: partAt(t)
    val today = rememberToday()
    var endsOn by rememberSaveable(item.id) { mutableStateOf(item.endsOn) }
    var gap by rememberSaveable(item.id) { mutableIntStateOf(item.every.takeIf { it != 0 } ?: 2) }
    var anchor by rememberSaveable(item.id) { mutableLongStateOf(if (item.every != 0) item.anchor else today) }
    var pickingFirst by rememberSaveable { mutableStateOf(false) }
    var stock by rememberSaveable(item.id) { mutableStateOf(item.stock?.toString().orEmpty()) }
    val next = item.copy(days = 0, weekly = 0, every = gap, anchor = anchor, endsOn = null).let { if (it.due(today, emptySet()) == Due.YES) today else it.nextDue(today) ?: anchor }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }

    // The gym counts workouts, so that task always stays a weekly goal and cannot be renamed or removed.
    val workout = item.care == Care.WORKOUT

    Sheet(onClose) { close ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val words = KeyboardOptions(KeyboardCapitalization.Sentences)
            if (workout) Text("Workouts a week", style = MaterialTheme.typography.headlineSmall)
            else OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = taken(name),
                supportingText = if (taken(name)) { { Text("Another task has this name") } } else null, keyboardOptions = words)
            if (!workout) OutlinedTextField(
                hint, { hint = it }, Modifier.fillMaxWidth(), label = { Text("Instruction, such as Empty stomach") },
                singleLine = true, keyboardOptions = words,
            )
            if (!workout) Text("Icon", style = MaterialTheme.typography.titleLarge)
            if (!workout) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Care.entries.filter { it.pickable }.forEach {
                    FilterChip(care == it, { care = it }, { Text(it.label) }, leadingIcon = { CareIcon(it, Modifier.size(26.dp)) })
                }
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
                Text(
                    if (workout || goal > 3) "On any days you like, Monday to Sunday."
                    else "Comes back ${7 / goal} days after the last time and stays until you do it. The goal counts from Monday to Sunday.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            if (often == Often.INTERVAL) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2 to "2 days", 3 to "3 days", 14 to "2 weeks", 21 to "3 weeks", MONTHLY to "Month").forEach { (days, label) ->
                        FilterChip(gap == days, { gap = days }, { Text(label) }, Modifier.semantics { contentDescription = "Every ${label.lowercase()}" })
                    }
                }
                OutlinedButton({ pickingFirst = true }) { Text("Next dose: ${dayText(next)}") }
            }
            Text(if (often == Often.WEEKLY) "Reminder time" else "Reminder times", style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                times.forEach { t ->
                    InputChip(
                        false, { times = times - t; parts = parts - t }, { Text(timeText(t)) },
                        Modifier.semantics { contentDescription = "Remove ${timeText(t)}" }, leadingIcon = badgeIcon(partFor(t)), trailingIcon = { Text("×") },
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
            if (!workout) {
                Text("When", style = MaterialTheme.typography.titleLarge)
                if (times.isEmpty()) PartChips(part) { part = it }
                times.forEach { t ->
                    if (times.size > 1) Text("${timeText(t)} dose", style = MaterialTheme.typography.titleMedium)
                    PartChips(partFor(t)) { parts = parts + (t to it) }
                }
                Text(
                    "It stands out on the home page at that time." + if (times.isEmpty()) "" else " Reminders keep the times above.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!workout) {
                Text("How long", style = MaterialTheme.typography.titleLarge)
                val courses = listOf(1L to "1 month", 3L to "3 months").map { (months, label) -> courseEnd(started, today, months) to label }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(endsOn == null, { endsOn = null }, { Text("Ongoing") })
                    courses.forEach { (end, label) -> FilterChip(endsOn == end, { endsOn = end }, { Text(label) }) }
                    FilterChip(endsOn != null && courses.none { it.first == endsOn }, { pickingEnd = true }, { Text("Pick a date") })
                }
                endsOn?.let { end ->
                    Text(
                        if (end < today) "Ended on ${dayText(end)}. Choose how long to start it again."
                        else "Last day: ${dayText(end)}. After that it leaves the home page, its reminders stop, and past days stay as they are.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!workout) OutlinedTextField(
                stock, { new -> stock = new.filter { it.isDigit() }.take(4) }, Modifier.fillMaxWidth(), label = { Text("Doses left (optional)") }, singleLine = true,
                supportingText = { Text("Every tick counts one down, and you are told a week before they run out. A 60 ml bottle used 1 ml at a time has 60.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            GameButton(
                "Save",
                {
                    onSave(
                        item.copy(
                            name = name.trim(), hint = hint.trim(), care = care, times = times.joinToString(","),
                            days = if (often == Often.WEEKDAYS) days else EVERY_DAY, weekly = if (often == Often.WEEKLY) goal else 0,
                            repeatEvery = every, endsOn = endsOn,
                            every = if (often == Often.INTERVAL) gap else 0, anchor = if (often == Often.INTERVAL) anchor else 0,
                            stock = stock.toIntOrNull(), part = part,
                            parts = if (times.all { partFor(it) == partAt(it) }) "" else times.joinToString(",") { t -> partFor(t).let { if (it == partAt(t)) "" else it.name } },
                        )
                    )
                    close()
                },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !taken(name),
            )
            if (!workout) TextButton({ onRemove(); close() }) { Text("Remove task", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (pickingFirst) DayDialog(maxOf(next, today), { anchor = it }, { pickingFirst = false }, future = true)
    if (pickingEnd) DayDialog(maxOf(endsOn ?: today, today), { endsOn = it }, { pickingEnd = false }, future = true)
    if (addingTime) TimeDialog(times.lastOrNull() ?: 480, { times = (times + it).distinct().sorted() }, { addingTime = false })
}

private const val NOTICE_DAYS = 7
private fun notices(context: Context) = context.getSharedPreferences("courses", Context.MODE_PRIVATE)
private fun noticeKey(item: Item, today: Long) = "${item.id}/${item.endsOn}" + if (item.isFinished(today)) "/over" else ""

private fun supplyKey(item: Item) = "${item.id}/supply"

/** Saves an edited task with its reminders. An end the user just chose needs no warning, even if it is near. */
suspend fun saveCare(app: TrackApp, old: Item, new: Item, today: Long) {
    if (new.endsOn != null && new.endsOn - today <= NOTICE_DAYS) notices(app).edit { putBoolean(noticeKey(new, today), true) }
    if (new.stock != old.stock) notices(app).edit { remove(supplyKey(new)) }
    app.dao.saveItem(new, today)
    app.dao.item(new.id)?.let { Reminders.scheduleItem(app, it, before = old) }
}

/** Says once that a prescription is about to end, and once that it has ended, so nothing stops unnoticed. */
@Composable
fun CourseNotice(items: List<Item>, today: Long) {
    val app = LocalContext.current.app
    var seen by remember { mutableIntStateOf(0) }
    var extending by rememberSaveable { mutableStateOf<Long?>(null) }
    val item = remember(items, today, seen) {
        items.firstOrNull { it.active && it.endsOn != null && it.endsOn - today <= NOTICE_DAYS && !notices(app).getBoolean(noticeKey(it, today), false) }
    }
    fun close(item: Item) { notices(app).edit { putBoolean(noticeKey(item, today), true) }; seen++ }
    items.firstOrNull { it.id == extending }?.let { old ->
        return DayDialog(maxOf(old.endsOn ?: today, today), { day -> app.scope.launch { saveCare(app, old, old.copy(endsOn = day), today) } }, { extending = null }, future = true)
    }
    if (item == null) return SupplyNotice(items, today)
    val end = item.endsOn!!
    AlertDialog(
        onDismissRequest = { close(item) },
        title = {
            Text(when (val left = end - today) { 0L -> "${item.name} ends today"; 1L -> "${item.name} ends tomorrow"; else -> if (left < 0) "${item.name} is finished" else "${item.name} ends in $left days" })
        },
        text = { Text((if (end < today) "Its last day was ${dayText(end)}. " else "Its last day is ${dayText(end)}. ") + "Check with your doctor whether to continue.") },
        confirmButton = { TextButton({ close(item) }) { Text("OK") } },
        dismissButton = { TextButton({ close(item); extending = item.id }) { Text("Extend") } },
    )
}

/** Says once per pack that a medicine is running out. */
@Composable
private fun SupplyNotice(items: List<Item>, today: Long) {
    val app = LocalContext.current.app
    var seen by remember { mutableIntStateOf(0) }
    var refilling by rememberSaveable { mutableStateOf<Long?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    items.firstOrNull { it.id == refilling }?.let { old ->
        val left = text.toIntOrNull()
        return AlertDialog(
            onDismissRequest = { refilling = null },
            title = { Text(old.name) },
            text = {
                OutlinedTextField(
                    text, { new -> text = new.filter { it.isDigit() }.take(4) }, label = { Text("Doses you have now") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton({ refilling = null; app.scope.launch { saveCare(app, old, old.copy(stock = left), today) } }, enabled = left != null) { Text("Save") }
            },
            dismissButton = { TextButton({ refilling = null }) { Text("Cancel") } },
        )
    }
    val (item, days) = remember(items, today, seen) {
        items.filter { it.active && !it.isFinished(today) && !notices(app).getBoolean(supplyKey(it), false) }
            .firstNotNullOfOrNull { item -> item.supplyDays(today)?.takeIf { it <= NOTICE_DAYS }?.let { item to it } }
    } ?: return
    fun close() { notices(app).edit { putBoolean(supplyKey(item), true) }; seen++ }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(if (item.stock == 0) "${item.name} has run out" else "${item.name} is running out") },
        text = { Text(if (item.stock == 0) "No doses are left." else "${item.stock} ${if (item.stock == 1) "dose" else "doses"} left, enough for about $days ${if (days == 1) "more day" else "more days"} after today.") },
        confirmButton = { TextButton(::close) { Text("OK") } },
        dismissButton = { TextButton({ close(); text = ""; refilling = item.id }) { Text("Refilled") } },
    )
}
