package app.trackapp

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Swipe between journeys; the last page is an empty pot for a new one. */
@Composable
fun GardenScreen(onCamera: (Long, Long) -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.app
    val loaded by app.trackers.collectAsStateWithLifecycle()
    val trackers = loaded ?: return
    val pager = rememberPagerState { trackers.size + 1 }
    var known by remember { mutableIntStateOf(trackers.size) }
    LaunchedEffect(trackers.size) { // the pager would otherwise stay on the empty pot after planting
        if (trackers.size > known) pager.animateScrollToPage(trackers.lastIndex)
        known = trackers.size
    }
    LaunchedEffect(journeyToOpen, trackers) {
        val id = journeyToOpen ?: return@LaunchedEffect
        trackers.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { pager.scrollToPage(it) }
        journeyToOpen = null
    }
    var planting by rememberSaveable { mutableStateOf(false) }
    val hour = rememberMinute() / 60
    val sky = remember(hour) { skyAt(hour) }
    DarkStatusIcons(!sky.night && trackers.getOrNull(pager.currentPage)?.kind != Kind.EXERCISE)

    // The neighbour is built ahead of time, so a swipe never waits for it.
    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { trackers.getOrNull(it)?.id ?: -1L }) { page ->
        val tracker = trackers.getOrNull(page)
        val visible = remember(page) { derivedStateOf { abs(pager.getOffsetDistanceInPages(page)) < 1f } }
        if (tracker == null) EmptyPot(sky, visible::value, first = trackers.isEmpty(), onRestore = { onOpen("backup") }) { planting = true }
        else JourneyPage(tracker.id, sky, visible::value, onCamera, onOpen)
    }
    if (planting) PlantSheet(trackers.map { it.name }) { planting = false }
}

/** The garden's sky ignores the system theme, so status icons must follow the sky while it shows. */
@Composable
fun DarkStatusIcons(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    LifecycleStartEffect(dark) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = dark
        onStopOrDispose { bars.isAppearanceLightStatusBars = before }
    }
}

@Composable
private fun JourneyPage(
    trackerId: Long, sky: Sky, visible: () -> Boolean,
    onCamera: (Long, Long) -> Unit, onOpen: (String) -> Unit,
) {
    val context = LocalContext.current
    val dao = context.app.dao
    val haptics = LocalHapticFeedback.current
    val today = rememberToday()
    val loaded by context.app.journey(trackerId).collectAsStateWithLifecycle()
    val journey = loaded ?: return
    if (journey.tracker.kind == Kind.EXERCISE) return GymPage(journey, visible, onCamera, onOpen)
    val tracker = journey.tracker
    val football = tracker.theme == Theme.FOOTBALL
    val photos = journey.photos
    val days = journey.leafDays
    val angles = remember(journey) { journey.angles.filter { it.active } }
    val leaves = remember(journey, today) { growth(days, tracker.startDay, today) }
    val doneToday = remember(journey, today) {
        val active = angles.map { it.id }.toSet()
        photos.takeWhile { it.day >= today }.filter { it.day == today && it.angleId in active }.map { it.angleId }.toSet()
    }
    val nextUp = angles.firstOrNull { it.id !in doneToday }
    val elapsed = today - tracker.startDay
    val minute = rememberMinute()
    val late = remember(journey, today, minute < LATE_TICKS) { lateLine(journey.items, journey.entries, today, minute) }
    val doneMasks = remember(journey, today) { journey.entries.filter { it.day == today }.associate { it.itemId to it.value.toInt() } }
    val dueBy = remember(journey, today) {
        journey.items.filter { it.active && it.kind == ItemKind.CHECK }
            .groupBy { it.due(today, journey.entries.tickedDays(it.id)) }
    }
    val mustToday = dueBy[Due.YES].orEmpty()
    val dueToday = remember(dueBy) { mustToday + dueBy[Due.OPTIONAL].orEmpty() }
    // A photo stays optional: one button after the care tasks, gone once the day has any photo. It never counts as due.
    val tasks = remember(dueToday, angles) {
        homeTasks(journey, dueToday)
    }
    val own = remember(journey, today) { if (tracker.ownOrder) places(homeTasks(journey, journey.homeCare(today)), tracker.layout) else null }
    val now = nowPart(minute)
    val nowTasks = nowLine(tasks, now) { it.isOpen(doneMasks) }
    val careDays = remember(journey, today) { careDays(journey.items, journey.entries, today) }
    val streak = remember(careDays) { careStreak(careDays) }
    if (visible()) CourseNotice(journey.items, today)
    var streakOpen by rememberSaveable { mutableStateOf(false) }
    val first = remember(journey, today) { journey.firstMatch(today) }
    val wins = remember(journey, today) { if (football) journey.matchWins(today) else emptySet() }
    val seasons = remember(wins, first, today) { if (football) seasons(first, wins, today) else emptyList() }
    LaunchedEffect(seasons) { // kept once the day is over, so an undo today still counts
        val old = tracker.trophies.trophyKeys()
        val all = old + trophyKeys(seasons, before = today)
        if (all != old) dao.setTrophies(tracker.id, all.joinToString(","))
    }
    fun cupToday(wins: Set<Long>) = seasons(first, wins, today).last().runs.lastOrNull { it.wonOn == today }?.cup
    var play by remember { mutableStateOf<Play?>(null) }
    var show by remember { mutableStateOf<CareShow?>(null) }
    val showing = remember { Animatable(1f) }
    LaunchedEffect(show) {
        if (show == null) return@LaunchedEffect
        showing.snapTo(0f)
        showing.animateTo(1f, tween(if (show?.finale == true) 4200 else 2600, easing = LinearEasing))
        delay(2500) // leaves time to reach Undo
        show = null
    }
    fun complete(task: CareTask) {
        // Read live state: a fast second tap must not replay the scene.
        if (show?.task?.let { it.item.id == task.item.id && it.slot == task.slot } == true) return
        val mask = (doneMasks[task.item.id] ?: 0) or (1 shl task.slot)
        // An optional weekly task neither holds up the finale nor replays it.
        val finale = (mustToday.isEmpty() || mustToday.any { it.id == task.item.id }) &&
            mustToday.all { it.isComplete(if (it.id == task.item.id) mask else doneMasks[it.id] ?: 0) }
        val entries = journey.entries.filterNot { it.itemId == task.item.id && it.day == today } + Entry(task.item.id, today, mask.toDouble())
        val after = careStreak(careDays(journey.items, entries, today))
        val reached = after.current
        val friend = Friend.entries.firstOrNull { it.days in streak.best + 1..after.best }
        val cup = if (football && finale) cupToday(journey.matchWins(today, entries)).takeIf { today !in wins } else null
        val goals = (doneMasks + (task.item.id to mask)).values.sumOf { it.countOneBits() }
        if (football) play = when {
            !finale -> Play(listOf(Act.KNEE, Act.EAR, Act.CORNER)[goals % 3])
            cup != null -> Play(Act.TROPHY, cup = cup)
            reached > streak.current && reached in shirtDays -> Play(Act.SHIRT)
            today in days -> Play(Act.WINGERS)
            else -> Play(Act.SKY)
        }
        val goal = if (football) "Goal! " else ""
        show = CareShow(
            task, finale,
            when {
                football && cup != null -> "You won the ${cup.label}!"
                football && finale && friend != null -> "${friend.squadName} joined the squad!"
                football && finale -> "Match won, $goals to 0!" // the streak shows in the corner
                !finale && task.item.weekly > 0 ->
                    "$goal${task.item.name} done. ${weekCount(today, entries.tickedDays(task.item.id))} of ${task.item.weekly} this week."
                !finale -> "$goal${task.item.name} done."
                friend != null -> "The ${friend.label.lowercase()} moved in! $reached-day care streak."
                reached > maxOf(1, streak.current) -> "All care done! $reached-day streak."
                else -> "All care done for today!"
            },
        )
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        Reminders.dismiss(context, task.item.id)
        context.app.scope.launch { dao.setDone(task.item.id, today, task.slot, true) }
    }

    fun undo() {
        val undone = show ?: return
        show = null
        context.app.scope.launch { dao.setDone(undone.task.item.id, today, undone.task.slot, false) }
    }

    // Remembering what was last seen lets the new leaf unfold after the camera closes.
    var seen by rememberSaveable(tracker.id) { mutableIntStateOf(leaves) }
    val grown = remember(tracker.id) { Animatable(seen.toFloat()) }
    var news by remember { mutableStateOf<String?>(null) }
    var upgrade by rememberSaveable(tracker.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(leaves) {
        if (today in days) Reminders.dismissPhoto(context, tracker.id)
        val before = seen
        seen = leaves
        if (leaves <= before) { grown.snapTo(leaves.toFloat()); return@LaunchedEffect }
        delay(350) // let the screen settle so the leaf is not missed
        if (football) {
            if (stageIndex(leaves) > stageIndex(before)) {
                upgrade = stageIndex(leaves)
                snapshotFlow { upgrade }.first { it == null } // the celebration waits behind it
            }
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            grown.snapTo(leaves.toFloat())
            val cup = if (mustToday.isEmpty()) cupToday(wins) else null
            val duo = careDays.lastOrNull() == CareDay.KEPT
            play = when {
                cup != null -> Play(Act.TROPHY, cup = cup)
                duo -> Play(Act.WINGERS)
                mustToday.isEmpty() -> Play(Act.SKY)
                else -> Play(Act.KNEE)
            }
            news = when {
                cup != null -> "You won the ${cup.label}!"
                stageIndex(leaves) != stageIndex(before) -> "${stage(leaves, Theme.FOOTBALL)} now! Stadium grew."
                duo -> "Photo and care done. What a duo!"
                mustToday.isEmpty() -> "Match won! ${logged(leaves)}."
                else -> "Goal! ${logged(leaves)}."
            }
            showing.snapTo(0f)
            showing.animateTo(1f, tween(if (play?.long == true) 4200 else 2600, easing = LinearEasing))
            delay(1500)
            news = null
            return@LaunchedEffect
        }
        news = if (stage(leaves) != stage(before)) "I'm a ${stage(leaves).lowercase()} now!"
        else if (leaves == before + 1) "A new leaf! That makes $leaves." else "${leaves - before} new leaves!"
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        grown.animateTo(leaves.toFloat(), tween(1600, easing = FastOutSlowInEasing))
        delay(3500)
        news = null
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (football) FootballScene(
                stageIndex(leaves), streak.current, streak.best, sky, play, { showing.value },
                asleep = seasons.last().runs.firstOrNull { it.wonOn == today - 1 }?.cup
                    ?.takeIf { !sky.night && minute < 11 * 60 && doneMasks.isEmpty() && today !in days && show == null },
                visible, Modifier.fillMaxSize().semantics { contentDescription = "${stage(leaves, Theme.FOOTBALL)} in a stadium, ${logged(leaves)}" },
            ) else GardenScene(
                { grown.value }, sky, happy = news != null || show != null || (nextUp == null && today in days), ground = 0.9f,
                visible = visible,
                hop = { if (show == null) 0f else potHop(showing.value) },
                modifier = Modifier.fillMaxSize().semantics { contentDescription = "${stage(leaves)} with $leaves ${if (leaves == 1) "leaf" else "leaves"}" },
            )
            if (!football) FriendsLayer(streak.best, visible, Modifier.fillMaxSize())
            if (!football) show?.let { CareScene(it, { showing.value }, Modifier.fillMaxSize()) }
            CareTasks(
                tasks, own, now,
                isOpen = { if (it.item.id == PHOTOS) doneToday.isEmpty() else it.isOpen(doneMasks) },
                onDone = { task -> if (task.item.id == PHOTOS) nextUp?.let { onCamera(tracker.id, it.id) } else complete(task) },
                week = { if (it.weekly == 0) null else "${weekCount(today, journey.entries.tickedDays(it.id))} of ${it.weekly}" },
                urgent = { it.weekly > 0 && it in mustToday },
                onEdit = { onOpen("edit/${tracker.id}?item=${it.id}") }, onMore = { onOpen("log/${tracker.id}") },
                Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp), stadium = football,
            )
            val titleColor = if (football) Color.White else sky.text
            Column(Modifier.statusBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(tracker.name, Modifier.weight(1f, fill = false), color = titleColor, style = MaterialTheme.typography.headlineLarge)
                        IconButton({ onOpen("edit/${tracker.id}") }) {
                            Icon(painterResource(R.drawable.ic_edit), "Edit journey", Modifier.size(20.dp), tint = titleColor)
                        }
                    }
                    if (journey.items.any { it.active && it.kind == ItemKind.CHECK }) StreakPill(streak.current, "Care streak, ${streak.current} days", stadium = football) { streakOpen = true }
                }
                if (!football) {
                    Text(journeyLabel(tracker.startDay, today), color = sky.text, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    Bubble(
                        show?.line ?: late ?: news ?: visitLine(journey.visits, today, ::timeText) ?: nowTasks ?: potLine(
                            tracker.kind, elapsed, doneToday.size, angles.size, today in days,
                            backupDue = photos.size >= 10 && remember(journey) { Backup.isDue(context) },
                        ),
                        action = if (show != null) "Undo" else if (late != null) "Open" else null, { if (show != null) undo() else onOpen("log/${tracker.id}") },
                    )
                }
            }
        }
        if (football) {
            val season = seasons.last()
            Scoreboard(
                show?.line ?: late ?: news ?: visitLine(journey.visits, today, ::timeText) ?: nowTasks ?: matchLine(
                    openDoses(mustToday, doneMasks), angles.size - doneToday.size, today in days, today in wins,
                    backupDue = photos.size >= 10 && remember(journey) { Backup.isDue(context) },
                ),
                "Day ${season.day}", "Season ${season.number}, matchday ${season.day}", if (show != null) "Undo" else if (late != null) "Open" else null, { if (show != null) undo() else onOpen("log/${tracker.id}") },
            )
        }
        Column(
            Modifier.navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, if (football) Alignment.CenterVertically else Alignment.Bottom) {
                if (football) {
                    NextStadium(stageIndex(leaves))
                    Spacer(Modifier.width(14.dp))
                }
                Column(
                    Modifier.weight(1f).padding(end = if (football) 0.dp else 12.dp).clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = "Open path", role = Role.Button) { onOpen("path/${tracker.id}") },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Crossfade(stage(leaves, tracker.theme), Modifier.weight(1f, fill = false), label = "stage") { Text(it, style = MaterialTheme.typography.headlineSmall) }
                        Icon(painterResource(R.drawable.ic_chevron), null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        nextStage(leaves, tracker.theme)?.let { (n, name) ->
                            if (football) "$n logged ${if (n == 1) "day" else "days"} to $name" else "$n more ${if (n == 1) "leaf" else "leaves"} to ${name.lowercase()}"
                        } ?: if (football) logged(leaves) else "$leaves leaves",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (football) StageBar(leaves)
                }
                if (!football) WeekDrops(days, tracker.startDay, today)
            }
            if (football) WeekForm(wins, first, today)
            GameButton(
                nextUp?.let { "Take ${it.name.lowercase()} photo" }
                    ?: if (angles.isEmpty()) "Log today" else "Take another photo",
                {
                    val angle = nextUp ?: angles.firstOrNull()
                    if (angle == null) onOpen("log/${tracker.id}") else onCamera(tracker.id, angle.id)
                },
                Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                listOf("Today" to "log", "History" to "history", "Album" to "album").forEach { (label, route) ->
                    TextButton({ onOpen("$route/${tracker.id}") }) { Text(label) }
                }
            }
        }
    }
    upgrade?.let { UpgradeMoment(it, streak.current, streak.best, sky) { upgrade = null } }
    if (streakOpen) StreakSheet(careDays, today, tracker.theme) { streakOpen = false }
}

/** The pot's speech. A new line pops out of the tail while the old one fades. */
@Composable
fun Bubble(text: String, action: String? = null, onAction: () -> Unit = {}) {
    AnimatedContent(
        text to action,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(bouncy(), 0.8f, TransformOrigin(0.1f, 1f))) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false)
        },
        label = "speech",
    ) { (line, button) ->
        Column {
            Row(
                Modifier.background(Color.White, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    line, Modifier.weight(1f, fill = false).padding(vertical = 10.dp),
                    color = Ink, style = MaterialTheme.typography.bodyLarge,
                )
                if (button != null) TextButton(onAction) { Text(button, color = Cobalt) }
            }
            Canvas(Modifier.padding(start = 28.dp).size(18.dp, 10.dp)) {
                drawPath(Path().apply { lineTo(size.width, 0f); lineTo(size.width * 0.8f, size.height); close() }, Color.White)
            }
        }
    }
}

private fun logged(days: Int) = "$days logged ${if (days == 1) "day" else "days"}"

/** Streaks big enough to hold the shirt up to the crowd. */
private val shirtDays = setOf(7, 14, 30, 60, 100, 200, 300)

/** This week's results, Monday to Sunday: won, lost or still to play. */
@Composable
private fun WeekForm(wins: Set<Long>, first: Long, today: Long) {
    val week = weekStart(today)..weekStart(today) + 6
    val count = week.count { it in wins }
    val label = "$count ${if (count == 1) "win" else "wins"} this week"
    val open = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            week.forEach { day ->
                val won = day in wins
                val lost = !won && day in first..<today
                Box(
                    Modifier.size(20.dp).then(
                        when {
                            won -> Modifier.background(Color(0xFF2E8B4C), CircleShape)
                            lost -> Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                            else -> Modifier.border(2.dp, if (day == today) Marigold else open.copy(alpha = 0.45f), CircleShape)
                        },
                    ),
                    Alignment.Center,
                ) {
                    // Sized to its circle, so it ignores the font setting.
                    if (won || lost) Text(if (won) "W" else "L", color = if (won) Color.White else quiet, style = MaterialTheme.typography.labelSmall.copy(fontSize = with(LocalDensity.current) { 12.dp.toSp() }))
                }
            }
        }
        Text(label, Modifier.padding(start = 12.dp), color = quiet, textAlign = TextAlign.End)
    }
}

/** One water drop per day of this journey week. */
@Composable
private fun WeekDrops(days: Set<Long>, start: Long, today: Long) {
    if (today < start) return
    val first = start + (today - start) / 7 * 7
    val count = (0L..6L).count { first + it in days }
    val streak = weekStreak(days, start, today)
    val label = when {
        streak > 1 -> "$streak-week streak"
        count >= WEEK_GOAL -> "Good week, $count of 7"
        else -> "$count of $WEEK_GOAL this week"
    }
    val full = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.End) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0L..6L) {
                val fill by animateFloatAsState(if (first + i in days) 1f else 0f, tween(700), label = "drop")
                Canvas(Modifier.size(15.dp, 20.dp)) {
                val drop = Path().apply {
                    moveTo(size.width / 2, 1f)
                    cubicTo(size.width * 0.7f, size.height * 0.3f, size.width, size.height * 0.45f, size.width, size.height * 0.66f)
                    cubicTo(size.width, size.height * 1.1f, 0f, size.height * 1.1f, 0f, size.height * 0.66f)
                    cubicTo(0f, size.height * 0.45f, size.width * 0.3f, size.height * 0.3f, size.width / 2, 1f)
                }
                if (first + i == today) drawPath(drop, full, style = Stroke(2.dp.toPx())) else drawPath(drop, empty)
                // Water rises inside the drop.
                if (fill > 0f) clipRect(top = size.height * (1 - fill)) { drawPath(drop, full) }
                }
            }
        }
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyPot(sky: Sky, visible: () -> Boolean, first: Boolean, onRestore: () -> Unit, onPlant: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        GardenScene({ 0f }, sky, happy = false, ground = 0.7f, Modifier.fillMaxSize(), visible = visible)
        Column(Modifier.statusBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
            Text(if (first) "Grow something" else "Room for one more", color = sky.text, style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(12.dp))
            Bubble(if (first) "Plant a journey. Every day you take a photo, I grow a leaf." else "What else would you like to track?")
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GameButton("Plant a journey", onPlant, Modifier.fillMaxWidth())
            TextButton(onRestore) { Text(if (first) "Restore a backup" else "Backup and restore", color = sky.text) }
        }
    }
}

private class Template(
    val kind: Kind, val label: String, val name: String, val angles: List<String>, val items: List<Item>,
)

private val templates = listOf(
    Template(Kind.HAIR, "Hair", "Hair", listOf("Hairline", "Crown", "Top", "Left temple", "Right temple"),
        hairCare),
    Template(Kind.EXERCISE, "Exercise", "Exercise", listOf("Front", "Side"), gymItems),
    Template(Kind.CUSTOM, "Something else", "", emptyList(), emptyList()),
)

@Composable
private fun PlantSheet(taken: List<String>, onClose: () -> Unit) {
    val dao = LocalContext.current.app.dao
    val scope = rememberCoroutineScope()
    val today = rememberToday()
    var kind by rememberSaveable { mutableStateOf(Kind.HAIR) }
    var name by rememberSaveable { mutableStateOf(templates[0].name) }
    var angles by rememberSaveable { mutableStateOf(templates[0].angles) }
    var typed by rememberSaveable { mutableStateOf("") }
    var startDay by rememberSaveable { mutableLongStateOf(today) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var goal by rememberSaveable { mutableStateOf(Goal.FIT) }
    var target by rememberSaveable { mutableStateOf("") }
    val gym = kind == Kind.EXERCISE
    // An angle still in the text box counts, so nobody loses one by skipping "Add".
    val items = templates.first { it.kind == kind }.items
    // Ignored once saving, or the new journey would flag its own name while the sheet slides away.
    val duplicate = !saving && taken.any { it.equals(name.trim(), ignoreCase = true) }
    val allAngles = (angles + typed.trim()).filter { it.isNotEmpty() }.distinct()

    Sheet(onClose) { close ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            Text(if (gym) "What are you training for?" else "What are you growing?", style = MaterialTheme.typography.headlineSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                templates.forEach {
                    FilterChip(kind == it.kind, { kind = it.kind; name = it.name; angles = it.angles; typed = "" }, { Text(it.label) })
                }
            }
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = duplicate,
                supportingText = if (duplicate) { { Text("You already have a journey with this name") } } else null,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
            if (gym) GoalPicker(goal, target, { goal = it }, { target = it })
            Text("Photos to take each time", style = MaterialTheme.typography.titleMedium)
            if (angles.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                angles.forEach { angle ->
                    InputChip(
                        false, { angles = angles - angle }, { Text(angle) },
                        Modifier.semantics { contentDescription = "Remove $angle" }, trailingIcon = { Text("×") },
                    )
                }
            }
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Add an angle") }, singleLine = true,
                trailingIcon = { TextButton({ angles = allAngles; typed = "" }, enabled = typed.isNotBlank()) { Text("Add") } },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { angles = allAngles; typed = "" },
            )
            OutlinedButton({ pickingDate = true }) { Text("Started ${dayText(startDay)}") }
            Text(
                (if (gym) "Aim for ${workoutItem.weekly} workouts a week, with a weigh-in and photos once a week. " else if (items.isEmpty()) "" else "Your care list starts with ${items.joinToString(", ") { it.name }}. ") +
                    "You can change everything later with the pencil.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val trackable = allAngles.isNotEmpty() || items.any { it.kind == ItemKind.NUMBER }
            if (!trackable) Text("Add at least one angle to start: a daily photo is what makes the plant grow.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            GameButton(
                if (gym) "Start training" else "Plant it",
                {
                    // Checked here too: a fast second tap can land before the button is redrawn as disabled.
                    if (!saving) {
                        saving = true
                        scope.launch {
                            dao.createTracker(
                                Tracker(name = name.trim(), startDay = startDay, kind = kind, goal = goal, target = parseWeight(target).takeIf { goal == Goal.LOSE }),
                                allAngles, items,
                            )
                            close()
                        }
                    }
                },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !duplicate && !saving && trackable,
            )
        }
    }
    if (pickingDate) DayDialog(startDay, onPick = { startDay = it }, onClose = { pickingDate = false })
}
