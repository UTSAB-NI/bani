package app.trackapp

import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Which home buttons stand left and right of the plant or player, from the top, and in which order. */
@Composable
fun ArrangeScreen(trackerId: Long, onBack: () -> Unit) {
    val app = LocalContext.current.app
    val live by app.journey(trackerId).collectAsStateWithLifecycle()
    val journey = rememberLast(live)
    val today = rememberToday()
    Scaffold(topBar = { TopAppBar(title = { Text("Arrange home page") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        val j = journey ?: return@Scaffold
        val all = remember(j, today) { homeTasks(j, j.homeCare(today)) }
        val own = j.tracker.ownOrder
        // Not keyed by the saved layout, or saving one move would interrupt the next.
        var places by remember(all, own) { mutableStateOf(places(all, j.tracker.layout.takeIf { own })) }
        fun save(own: Boolean, layout: String) { app.scope.launch { app.dao.setLayout(trackerId, own, layout) } }
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 32.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                // Going back to automatic keeps the user's order for later.
                SegmentedButton(!own, { save(false, j.tracker.layout) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Automatic") }
                SegmentedButton(own, { save(true, places(all, j.tracker.layout.ifEmpty { null }).layoutText()) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("My order") }
            }
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Text(if (own) "Hold a task and drag it up, down or to the other side." else "Morning tasks come first, then afternoon, evening and any time.", color = quiet)
            Row(horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                for (name in listOf("Left side", "Right side")) Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            }
            Places(all, places, own, onMove = { places = it }, onDrop = { save(true, places.layoutText()) })
            Text("Each side shows up to $PER_SIDE tasks. If there are more, those due now come first, and a button opens the rest.", color = quiet)
        }
    }
}

private const val GAP = 10

@Composable
private fun Places(all: List<CareTask>, places: Places, movable: Boolean, onMove: (Places) -> Unit, onDrop: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val width = (maxWidth - GAP.dp) / 2
    val tall = (62 * maxOf(1f, density.fontScale)).dp
    val fold = 36.dp
    fun top(row: Int) = (tall + GAP.dp) * row + if (row >= PER_SIDE) fold else 0.dp
    val rows = maxOf(places.left.size, places.right.size)
    var held by remember { mutableStateOf<String?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    val now by rememberUpdatedState(places)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)
    Box(Modifier.fillMaxWidth().height(top(rows))) {
        if (rows > PER_SIDE) Row(
            Modifier.absoluteOffset(y = top(PER_SIDE) - fold - GAP.dp / 2).fillMaxWidth().height(fold),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            HorizontalDivider(Modifier.weight(1f))
            Text("Shown when there is room", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            HorizontalDivider(Modifier.weight(1f))
        }
        // In a fixed order, so a tile keeps its gesture while it changes places.
        all.forEach { task ->
            key(task.key) {
                val right = task in places.right
                val row = (if (right) places.right else places.left).indexOf(task)
                val home by rememberUpdatedState(with(density) { Offset(if (right) (width + GAP.dp).toPx() else 0f, top(row).toPx()) })
                val lifted = held == task.key
                val at = animateOffsetAsState(if (lifted) finger else home, if (lifted) snap() else spring(), label = "tile")
                val dots = MaterialTheme.colorScheme.onSurfaceVariant
                Row(
                    Modifier.zIndex(if (lifted) 1f else 0f).absoluteOffset { at.value.round() }.size(width, tall)
                        .graphicsLayer { rotationZ = if (lifted) -2f else 0f }
                        .shadow(if (lifted) 12.dp else 2.dp, RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                        .then(
                            if (!movable) Modifier.semantics(mergeDescendants = true) {}
                            else Modifier.semantics(mergeDescendants = true) {
                                fun action(label: String, side: Boolean, to: Int) = CustomAccessibilityAction(label) { move(now.moved(task, side, to)); drop(); true }
                                customActions = listOfNotNull(
                                    if (row > 0) action("Move up", right, row - 1) else null,
                                    if (row < (if (right) places.right else places.left).lastIndex) action("Move down", right, row + 1) else null,
                                    action(if (right) "Move to the left side" else "Move to the right side", !right, row),
                                )
                            }.pointerInput(task.key, density, width) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { finger = home; held = task.key; haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragEnd = { held = null; drop() }, onDragCancel = { held = null; drop() },
                                ) { change, by ->
                                    change.consume()
                                    finger += by
                                    val side = finger.x > (width + GAP.dp).toPx() / 2
                                    val to = (0..(if (side) now.right else now.left).size).minBy { abs(top(it).toPx() - finger.y) }
                                    val next = now.moved(task, side, to)
                                    if (next != now) { move(next); haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                                }
                            },
                        ).padding(horizontal = 9.dp),
                    Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
                ) {
                    Box {
                        CareIcon(task.item.care, Modifier.size(40.dp))
                        PartBadge(task.part, Modifier.align(Alignment.TopEnd).size(16.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(task.item.name, style = MaterialTheme.typography.titleSmall, maxLines = if (task.turn == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                        task.turn?.let { Text(it, color = dots, style = MaterialTheme.typography.labelMedium) }
                    }
                    if (movable) Box(Modifier.size(10.dp, 18.dp).drawBehind {
                        for (x in 0..1) for (y in 0..2) drawCircle(dots, 1.6.dp.toPx(), Offset((2 + 6 * x).dp.toPx(), (3 + 6 * y).dp.toPx()))
                    })
                }
            }
        }
    }
}
