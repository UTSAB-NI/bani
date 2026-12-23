package app.trackapp

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Weekly jobs that float in the gym like care tasks. Negative ids never meet a real item.
private const val WEIGH_IN = -1L
const val PHOTOS = -2L

/** Home page of an exercise journey: a character that gets fitter with every workout. */
@Composable
fun GymPage(journey: Journey, visible: () -> Boolean, onCamera: (Long, Long) -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val haptics = LocalHapticFeedback.current
    val today = rememberToday()
    val tracker = journey.tracker
    val workout = journey.workout ?: return
    val weight = journey.weight
    val goal = workout.weekly.coerceAtLeast(1)
    val log = remember(journey) { journey.workouts }
    val weights = remember(journey) { weight?.let { w -> journey.entries.filter { it.itemId == w.id } }.orEmpty() }
    val doneToday = log.any { it.day == today }
    val weekDone = weekCount(today, log.map { it.day }.toSet())
    val weeks = remember(journey, today) { gymWeeks(log, today) }
    val level = level(log.size)
    val body = remember(journey, today) { body(tracker.goal, log.size, weights, tracker.target, today) }
    val nextAngle = remember(journey, today) {
        val shot = journey.photos.filter { it.live && it.day >= weekStart(today) }.map { it.angleId }.toSet()
        journey.angles.firstOrNull { it.active && it.id !in shot }
    }

    if (visible()) CourseNotice(journey.items, today)
    var show by remember { mutableStateOf<CareShow?>(null) }
    var weighing by rememberSaveable { mutableStateOf(false) }
    val showing = remember { Animatable(1f) }
    LaunchedEffect(show) {
        if (show == null) return@LaunchedEffect
        showing.snapTo(0f)
        showing.animateTo(1f, tween(3200, easing = LinearEasing))
        delay(3000) // leaves time to reach Undo
        show = null
    }
    fun tick(item: Item, slot: Int, line: String) {
        show = CareShow(CareTask(item, slot), finale = false, line)
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        Reminders.dismiss(context, item.id)
        app.scope.launch { app.dao.setDone(item.id, today, slot, true) }
    }
    fun finish() {
        val after = gymWeeks(log + Entry(workout.id, today, 1.0, goal = goal), today)
        val total = log.size + 1
        val gift = Unlock.entries.firstOrNull { it.weeks in weeks.best + 1..after.best }
        tick(
            workout, 0,
            when {
                gift != null -> "${gift.label} unlocked! ${after.current} full weeks in a row."
                level(total) != level -> "I'm ${if (level(total) == Level.ATHLETE) "an" else "a"} ${level(total).label} now!".replace("a Steady", "Steady").replace("a Strong", "Strong")
                after.current > weeks.current -> "Full week! ${after.current} in a row."
                else -> "Nice! ${weekDone + 1} of $goal this week."
            },
        )
    }

    // Care tasks such as water float next to the weekly jobs.
    val masks = remember(journey, today) { journey.entries.filter { it.day == today }.associate { it.itemId to it.value.toInt() } }
    val habits = remember(journey, today) {
        journey.items.filter { it.active && it.kind == ItemKind.CHECK && it.id != workout.id && it.due(today, journey.entries.tickedDays(it.id)) != Due.NO }
    }
    val jobs = listOfNotNull(
        weight?.let { Item(WEIGH_IN, tracker.id, "Weigh-in", ItemKind.CHECK, care = Care.WEIGHT) },
        if (journey.angles.any { it.active }) Item(PHOTOS, tracker.id, "Photo", ItemKind.CHECK, care = Care.PHOTO) else null,
    )
    val tasks = remember(jobs, habits) { careTasks(jobs + habits) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            GymScene(
                gymLook(level, weeks.unlocks), weeks.unlocks, body, { if (show?.task?.item?.id == workout.id) showing.value else 1f }, visible,
                Modifier.fillMaxSize().semantics { contentDescription = "Your character, ${level.label}, ${log.size} workouts" },
            )
            show?.let { CareScene(it, { showing.value }, Modifier.fillMaxSize()) }
            CareTasks(
                tasks,
                isOpen = {
                    when (it.item.id) {
                        WEIGH_IN -> weights.none { w -> w.day >= weekStart(today) }
                        PHOTOS -> journey.photos.none { p -> p.live && p.day >= weekStart(today) }
                        else -> it.isOpen(masks)
                    }
                },
                onDone = { task ->
                    when (task.item.id) {
                        WEIGH_IN -> weighing = true
                        PHOTOS -> nextAngle?.let { onCamera(tracker.id, it.id) }
                        // Read live state: a fast second tap must not replay the scene.
                        else -> if (show?.task?.let { it.item.id == task.item.id && it.slot == task.slot } != true) tick(task.item, task.slot, "${task.item.name} done.")
                    }
                },
                week = { if (it.id < 0) "this week" else if (it.weekly == 0) null else "${weekCount(today, journey.entries.tickedDays(it.id))} of ${it.weekly}" },
                urgent = { it.id > 0 && it.weekly > 0 && it.due(today, journey.entries.tickedDays(it.id)) == Due.YES },
                Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp),
            )
            Column(Modifier.statusBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(tracker.name, Modifier.weight(1f, fill = false), color = Color.White, style = MaterialTheme.typography.headlineLarge)
                        IconButton({ onOpen("edit/${tracker.id}") }) {
                            Icon(painterResource(R.drawable.ic_edit), "Edit journey", Modifier.size(20.dp), tint = Color.White)
                        }
                    }
                    StreakPill(weeks.current, "${weeks.current} full weeks in a row") { onOpen("path/${tracker.id}") }
                }
                val latest = weights.firstOrNull()
                Text(
                    if (latest == null) journeyLabel(tracker.startDay, today)
                    else listOfNotNull("${numberText(latest.value)} ${journey.weightUnit}", weightTrend(weights, today, journey.weightUnit)).joinToString(", "),
                    if (latest == null) Modifier
                    else Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Open charts", role = Role.Button) { onOpen("charts/${tracker.id}") },
                    color = Color.White, style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(12.dp))
                val now = show
                val late = lateLine(journey.items, journey.entries, today, rememberMinute())
                Bubble(
                    now?.line ?: late ?: visitLine(journey.visits, today, ::timeText) ?: gymLine(
                        today - tracker.startDay, log.size, weekDone, goal, doneToday, (7 - (today - weekStart(today))).toInt(),
                        backupDue = journey.photos.size >= 10 && remember(journey) { Backup.isDue(context) },
                    ),
                    action = if (now != null) "Undo" else if (late != null) "Open" else null,
                ) {
                    if (show == null) onOpen("log/${tracker.id}")
                    show?.let { undone ->
                        show = null
                        app.scope.launch { app.dao.setDone(undone.task.item.id, today, undone.task.slot, false) }
                    }
                }
            }
        }
        Column(
            Modifier.navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                Column(
                    Modifier.weight(1f).padding(end = 12.dp).clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = "Open stages and unlocks", role = Role.Button) { onOpen("path/${tracker.id}") },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Crossfade(level.label, Modifier.weight(1f, fill = false), label = "level") { Text(it, style = MaterialTheme.typography.headlineSmall) }
                        Icon(painterResource(R.drawable.ic_chevron), null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        level.next?.let { (it.workouts - log.size).let { n -> "$n ${if (n == 1) "workout" else "workouts"} to ${level.next!!.label}" } } ?: "${log.size} workouts",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                WeekBells(weekDone, goal)
            }
            GameButton(
                if (doneToday) "Workout done ✓" else "Finish workout",
                {
                    // Tapping the green button only brings Undo back.
                    if (!doneToday) { if (show?.task?.item?.id != workout.id) finish() }
                    else show = CareShow(CareTask(workout, 0), finale = false, "Today's workout is logged.")
                },
                Modifier.fillMaxWidth(), done = doneToday,
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                listOf("Today" to "log", "History" to "history", "Album" to "album").forEach { (label, route) ->
                    TextButton({ onOpen("$route/${tracker.id}") }) { Text(label) }
                }
            }
        }
    }
    if (weighing && weight != null) WeighDialog(weight.name, weights.firstOrNull(), { value ->
        app.scope.launch { app.dao.put(Entry(weight.id, today, value)) }
    }) { weighing = false }
}

@Composable
private fun GymScene(look: Look, unlocks: Set<Unlock>, body: Body, progress: () -> Float, visible: () -> Boolean, modifier: Modifier) {
    val time = rememberLoop(12_000, visible, fast = { progress() < 1f })
    val fit = animateFloatAsState(body.fit, tween(1600, easing = FastOutSlowInEasing), label = "fit")
    val size = animateFloatAsState(body.size, tween(1600, easing = FastOutSlowInEasing), label = "size")
    val room = ImageBitmap.imageResource(gymRoom(unlocks))
    Box(modifier) {
        // The room never moves, so it is drawn once into its own texture.
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawGymRoom(room)
            drawTitleShade(night = true)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val now = if (visible()) time.value else 0f
            val p = progress()
            val flex = if (p >= 1f) 0f else (min(p, 1 - p) * 9).coerceAtMost(1f)
            drawGymCast(
                look, unlocks, fit.value, size.value, flex * (1 - 0.07f * (1 + sin(p * 12 * PI.toFloat()))),
                wave(now, 4f), wave(now, if (flex > 0f) 0.4f else 1f), blink = now % 0.33f > 0.318f,
            )
        }
    }
}

/** One dumbbell per planned workout of this week. */
@Composable
private fun WeekBells(done: Int, goal: Int) {
    val label = "$done of $goal this week"
    Column(Modifier.clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.End) {
        Row(horizontalArrangement = Arrangement.spacedBy(if (goal > 4) 0.dp else 4.dp)) {
            repeat(goal) { i ->
                val color = if (i < done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Canvas(Modifier.size(if (goal > 4) 22.dp else 30.dp)) {
                    withTransform({ scale(this@Canvas.size.width / 50f, this@Canvas.size.width / 50f, Offset.Zero) }) { drawBell(Offset(25f, 25f), turn = -28f, color = color, bar = color) }
                }
            }
        }
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WeighDialog(name: String, last: Entry?, onSave: (Double) -> Unit, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val value = parseWeight(text)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Weigh-in") },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(name) }, singleLine = true, isError = text.isNotBlank() && value == null,
                supportingText = {
                    if (text.isNotBlank() && value == null) Text("Enter a number, such as 72.5")
                    else last?.let { Text("${numberText(it.value)} on ${dayText(it.day)}") }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton({ value?.let(onSave); onClose() }, enabled = value != null) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun GoalPicker(goal: Goal, target: String, onGoal: (Goal) -> Unit, onTarget: (String) -> Unit) = Column {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Goal.entries.forEach { FilterChip(goal == it, { onGoal(it) }, { Text(it.label) }) }
    }
    if (goal == Goal.LOSE) {
        val wrong = target.isNotBlank() && parseWeight(target) == null
        OutlinedTextField(
            target, onTarget, Modifier.fillMaxWidth(), label = { Text("Goal weight") }, singleLine = true, isError = wrong,
            supportingText = { Text(if (wrong) "Enter a number, such as 72.5" else "The character slims as your average weight nears this.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
}

/** Stages by workouts, and unlocks by full weeks in a row. */
@Composable
fun GymPathScreen(journey: Journey, today: Long, onBack: () -> Unit) {
    val log = remember(journey) { journey.workouts }
    val weeks = remember(journey, today) { gymWeeks(log, today) }
    val now = level(log.size)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Scaffold(topBar = { TopAppBar(title = { Text("Stages and unlocks") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val side = Modifier.padding(horizontal = 24.dp)
            Text("${log.size} ${if (log.size == 1) "workout" else "workouts"} so far. Stages are never lost.", side, color = quiet)
            val here = with(LocalDensity.current) { (124.dp * (now.ordinal - 1).coerceAtLeast(0)).roundToPx() }
            Row(Modifier.horizontalScroll(rememberScrollState(here)).padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
                Level.entries.forEach { level ->
                    val reached = level <= now
                    Column(
                        Modifier.width(112.dp).semantics(mergeDescendants = true) {
                            stateDescription = if (level == now) "You are here" else if (reached) "Reached" else "Ahead"
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val card = MaterialTheme.colorScheme.run { if (level == now) secondaryContainer else surfaceContainerHighest }
                        Canvas(Modifier.fillMaxWidth().height(150.dp).background(card, RoundedCornerShape(22.dp)).alpha(if (reached) 1f else 0.45f)) {
                            val s = size.height / 300f
                            withTransform({ translate(size.width / 2 - 100 * s, 0f); scale(s, s, Offset.Zero) }) {
                                val shape = if (journey.tracker.goal == Goal.BUILD) buildSize(level.fit) else level.size
                                drawPerson(gymLook(level, if (level == Level.STARTER) emptySet() else setOf(Unlock.SHOES)), level.fit, shape)
                            }
                        }
                        Text(level.label, style = MaterialTheme.typography.titleMedium)
                        Text(if (level.workouts == 0) "Day one" else "${level.workouts} workouts", color = quiet, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text("This is a fun character, not a prediction of your own body.", side, color = quiet, style = MaterialTheme.typography.bodySmall)

            Text("Unlocks", side.padding(top = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Text(
                "Meet your weekly goal several weeks in a row. Now ${weeks.current}, best ${weeks.best}. What you unlock stays yours.", side, color = quiet,
            )
            Unlock.entries.chunked(2).forEach { row ->
                Row(side.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    row.forEach { UnlockCard(it, it in weeks.unlocks, Modifier.weight(1f)) }
                }
            }
            Box(side) { Letter(journey.tracker, today - journey.tracker.startDay) }
        }
    }
}

@Composable
private fun UnlockCard(unlock: Unlock, earned: Boolean, modifier: Modifier) = Column(
    modifier.semantics(mergeDescendants = true) { stateDescription = if (earned) "Unlocked" else "Locked" },
) {
    // The card shows the real thing in the real room, zoomed in on what is new.
    val level = if (unlock == Unlock.GOLD) Level.LEGEND else Level.STRONG
    val (zoom, focus) = when (unlock) {
        Unlock.SHOES -> 3f to Offset(180f, 452f)
        Unlock.RACK -> 2.1f to Offset(276f, 370f)
        Unlock.DOG -> 2.3f to Offset(130f, 440f)
        Unlock.GOLD -> 1.3f to Offset(180f, 320f)
        else -> 1f to Offset(180f, 340f)
    }
    val room = ImageBitmap.imageResource(gymRoom(setOf(unlock)))
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(22.dp)).alpha(if (earned) 1f else 0.35f)) {
        val board = size.width * GYM_H / GYM_W
        withTransform({
            scale(zoom, zoom, Offset.Zero)
            translate(size.width / 2 / zoom - focus.x * size.width / GYM_W, size.height / 2 / zoom - focus.y * size.width / GYM_W)
        }) {
            inset(0f, 0f, 0f, size.height - board) {
                drawGymRoom(room)
                drawGymCast(gymLook(level, setOf(unlock)), setOf(unlock), level.fit, level.size)
            }
        }
    }
    Text(unlock.label, style = MaterialTheme.typography.titleMedium)
    Text(
        if (earned) "Unlocked" else "${unlock.weeks} full weeks in a row",
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
    )
}

private val commonLifts = listOf("Squat", "Bench press", "Deadlift", "Shoulder press", "Row", "Pull-ups", "Push-ups", "Lunges")

/** Optional: which exercises today's workout had. One tap on "Finish workout" is still enough. */
@Composable
fun LiftSection(journey: Journey, day: Long) {
    var editing by rememberSaveable { mutableStateOf<Long?>(null) } // 0 adds a new one
    val unit = journey.weightUnit
    val mine = journey.lifts.filter { it.day == day }
    Text("Exercises (optional)", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge)
    mine.forEach { lift ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Edit", role = Role.Button) { editing = lift.id },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(lift.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(lift.text(unit))
        }
    }
    OutlinedButton({ editing = 0 }) { Text("Add exercise") }
    editing?.let { id ->
        val old = mine.firstOrNull { it.id == id }
        if (id == 0L || old != null) LiftSheet(old ?: Lift(trackerId = journey.tracker.id, day = day, name = "", sets = 3, reps = 10, weight = 0.0), journey.lifts, unit) { editing = null }
    }
}

@Composable
private fun LiftSheet(lift: Lift, history: List<Lift>, unit: String, onClose: () -> Unit) {
    val app = LocalContext.current.app
    var name by rememberSaveable { mutableStateOf(lift.name) }
    var sets by rememberSaveable { mutableStateOf("${lift.sets}") }
    var reps by rememberSaveable { mutableStateOf("${lift.reps}") }
    var weight by rememberSaveable { mutableStateOf(if (lift.weight > 0) numberText(lift.weight) else "") }
    var saving by remember { mutableStateOf(false) }
    val setCount = sets.toIntOrNull()?.takeIf { it in 1..99 }
    val repCount = reps.toIntOrNull()?.takeIf { it in 1..999 }
    val load = if (weight.isBlank()) 0.0 else parseWeight(weight)
    // Own exercises come first, newest first; the common ones only fill the gap.
    val names = remember(history) { (history.map { it.name } + commonLifts).distinctBy { it.lowercase() }.take(10) }
    fun pick(choice: String) {
        name = choice
        history.firstOrNull { it.name.equals(choice, ignoreCase = true) }?.let {
            sets = "${it.sets}"; reps = "${it.reps}"; weight = if (it.weight > 0) numberText(it.weight) else ""
        }
    }
    Sheet(onClose) { close ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).imePadding(),
            Arrangement.spacedBy(12.dp),
        ) {
            Text(if (lift.id == 0L) "Add exercise" else "Edit exercise", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Exercise") }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
            if (lift.id == 0L) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { AssistChip({ pick(it) }, { Text(it) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun number(value: String, label: String, wrong: Boolean, type: KeyboardType, set: (String) -> Unit) = OutlinedTextField(
                    value, set, Modifier.weight(1f), label = { Text(label, maxLines = 1) }, singleLine = true, isError = wrong,
                    keyboardOptions = KeyboardOptions(keyboardType = type),
                )
                number(sets, "Sets", setCount == null, KeyboardType.Number) { sets = it }
                number(reps, "Reps", repCount == null, KeyboardType.Number) { reps = it }
                number(weight, unit, load == null, KeyboardType.Decimal) { weight = it }
            }
            Text("Leave the weight empty if you used none.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            GameButton(
                "Save",
                {
                    if (!saving && setCount != null && repCount != null && load != null) {
                        saving = true
                        app.scope.launch { app.dao.put(lift.copy(name = name.trim(), sets = setCount, reps = repCount, weight = load)) }
                        close()
                    }
                },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank() && setCount != null && repCount != null && load != null && !saving,
            )
            if (lift.id != 0L) TextButton({ app.scope.launch { app.dao.delete(lift) }; close() }) { Text("Delete exercise", color = MaterialTheme.colorScheme.error) }
        }
    }
}
