package app.trackapp

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** Ticks, numbers and a note for today. Past days are read-only in [HistoryScreen]. */
@Composable
fun LogScreen(trackerId: Long, onBack: () -> Unit, onHistory: () -> Unit) {
    val app = LocalContext.current.app
    val today = rememberToday()
    val day = today
    val journey by app.journey(trackerId).collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(
        title = { Text("Today") }, navigationIcon = { BackButton(onBack) },
        actions = { TextButton(onHistory) { Text("History") } },
    ) }) { inner ->
        val j = journey ?: return@Scaffold
        val items = j.items.filter { it.active && !it.isFinished(day) }
        val entries = j.entries
        val notes = j.notes
        val start = j.tracker.startDay
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 32.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val must = items.filter { it.kind == ItemKind.CHECK && it.due(day, entries.tickedDays(it.id)) == Due.YES }
            val all = careTasks(must).size
            val left = openDoses(must, entries.filter { it.day == day }.associate { it.itemId to it.value.toInt() })
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    DayRing(all - left, all)
                    Column(Modifier.weight(1f)) {
                        Text(
                            when { all == 0 -> "No care due today"; left == 0 -> "All care done"; else -> "$left left today" },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text("Tick today's care until ${timeText(LATE_TICKS)} tomorrow. After that it stays missed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            YesterdayPanel(j.items, entries, today)
            if (items.isEmpty()) Text("To log medicines or numbers, add them with the pencil on the home page.")
            // Tasks not due today stay at the end, because they can still be done early.
            items.filter { it.kind == ItemKind.CHECK }.sortedBy { it.due(day, entries.tickedDays(it.id)) == Due.NO }.forEach { item ->
                val mine = entries.filter { it.itemId == item.id }.associate { it.day to it.value.toInt() }
                val mask = mine[day] ?: 0
                val plan = item.byDay()
                // Counts only due days since the start, so week one does not read as missed doses.
                fun kept(on: Long) = plan(on).isComplete(mine[on] ?: 0)
                // Today joins once it is done; until then it is not a miss.
                val due = (maxOf(start, today - 13)..today).filter { plan(it).due(it, mine.keys) == Due.YES && (it < today || kept(it)) }
                val dueNow = item.due(day, mine.keys)
                val kept = due.count(::kept)
                val times = item.timeList()
                val rounded = MaterialTheme.shapes.small
                fun tick(slot: Int, label: String) = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(rounded)
                    .toggleable(mask and (1 shl slot) != 0, role = Role.Checkbox) { on ->
                        app.scope.launch { app.dao.setDone(item.id, day, slot, on) }
                        if (on) Reminders.dismiss(app, item.id)
                    }.semantics { contentDescription = label }
                Panel(gap = 0.dp) {
                    // One checkbox column on the right: a single time joins the text, several get a line each.
                    Row(
                        if (times.size > 1) Modifier.fillMaxWidth() else tick(0, item.name),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        CareIcon(item.care, Modifier.size(44.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                listOf(
                                    times.singleOrNull()?.let(::timeText).orEmpty(),
                                    when {
                                        item.weekly > 0 -> "${weekCount(day, mine.keys)} of ${item.weekly} this week" + when {
                                            day !in mine.keys && dueNow == Due.YES -> ", due today"
                                            day !in mine.keys && dueNow != Due.NO -> ""
                                            else -> (day + 1..day + 7).firstOrNull { item.due(it, mine.keys) != Due.NO }?.let { ". Next on ${dayText(it)}" }.orEmpty()
                                        }
                                        dueNow == Due.NO -> "Not due today" + (if (item.every != 0) item.nextDue(day)?.let { ". Next on ${dayText(it)}" } else null).orEmpty()
                                        else -> ""
                                    },
                                    item.hint,
                                    item.stock?.let { "$it ${if (it == 1) "dose" else "doses"} left" }.orEmpty(),
                                    when (if (item.weekly > 0) 0 else due.size) { 0 -> ""; 1 -> "Done $kept of 1 day"; else -> "Done $kept of ${due.size} days" },
                                ).filter { it.isNotEmpty() }.joinToString(". "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (times.size <= 1) Tick(mask and 1 != 0, Modifier.padding(end = 4.dp))
                    }
                    if (times.size > 1) times.forEachIndexed { slot, minutes ->
                        val time = timeText(minutes)
                        Row(tick(slot, "${item.name} $time").padding(start = 56.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(time, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Tick(mask and (1 shl slot) != 0)
                        }
                    }
                }
            }
            val numbers = items.filter { it.kind == ItemKind.NUMBER }
            if (numbers.isNotEmpty()) Panel {
                numbers.forEach { item -> key(item.id, day) { NumberField(item, day, entries.filter { it.itemId == item.id }) } }
            }
            if (j.tracker.kind == Kind.EXERCISE) Panel { LiftSection(j, day) }
            Panel { key(day) { NoteField(j.tracker, day, notes) } }
            VisitPanel(j, day)
        }
    }
}

/** Today's care as a ring that closes when everything due is done. */
@Composable
private fun DayRing(done: Int, all: Int) {
    val part by animateFloatAsState(if (all == 0) 1f else done / all.toFloat(), tween(600), label = "ring")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(Modifier.size(72.dp).clearAndSetSemantics { contentDescription = "$done of $all done" }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val pen = Stroke(9.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(track, style = pen)
            if (part > 0f) drawArc(if (part >= 1f) Leaf else Marigold, -90f, 360f * part, false, style = pen)
        }
        // Sized to its ring, so it ignores the font setting.
        Text("$done/$all", style = MaterialTheme.typography.titleMedium.copy(fontSize = with(LocalDensity.current) { 18.dp.toSp() }))
    }
}

private val tellDoctor = setOf("Dizziness", "Fast heartbeat", "Swelling", "Low mood")

private fun symptoms(kind: Kind) = when (kind) {
    Kind.HAIR -> listOf("Shedding", "Itching", "Flaking", "Redness", "Headache", "Dizziness", "Fast heartbeat", "Swelling", "Low mood", "Low libido")
    Kind.EXERCISE, Kind.WEIGHT -> listOf("Sore muscles", "Joint pain", "Tired", "Poor sleep", "Dizziness")
    Kind.CUSTOM -> listOf("Tired", "Headache", "Nausea", "Poor sleep", "Dizziness", "Low mood")
}

/** Notes stay open on past days: they change no result, and are the place to say "took it, forgot to tick". */
@Composable
fun NoteField(tracker: Tracker, day: Long, notes: List<Note>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val app = LocalContext.current.app
    var tags by rememberSaveable { mutableStateOf(notes.firstOrNull { it.day == day }?.tags.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(notes.firstOrNull { it.day == day }?.text.orEmpty()) }
    fun save() {
        val note = Note(tracker.id, day, text, tags)
        app.scope.launch { if (note.text.isBlank() && note.tags.isEmpty()) app.dao.clearNote(tracker.id, day) else app.dao.put(note) }
    }
    val picked = tags.split(',').filter { it.isNotEmpty() }
    Text("How do you feel?", style = MaterialTheme.typography.titleLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        symptoms(tracker.kind).forEach { tag ->
            FilterChip(tag in picked, { tags = (if (tag in picked) picked - tag else picked + tag).joinToString(","); save() }, { Text(tag) })
        }
    }
    if (picked.any { it in tellDoctor }) Text("Contact your doctor about this.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        text, { text = it; save() },
        Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 3,
        supportingText = { Text(if (tracker.kind == Kind.EXERCISE) "How it felt, aches, anything to remember" else "Side effects, shedding, anything to tell your doctor") },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
    )
}

@Composable
private fun NumberField(item: Item, day: Long, entries: List<Entry>) {
    val app = LocalContext.current.app
    var text by rememberSaveable { mutableStateOf(entries.firstOrNull { it.day == day }?.let { numberText(it.value) }.orEmpty()) }
    fun parse(text: String) = if (item.care == Care.WEIGHT) parseWeight(text) else parseNumber(text)
    val invalid = text.isNotBlank() && parse(text) == null
    val previous = entries.firstOrNull { it.day < day }
    OutlinedTextField(
        text,
        { new ->
            text = new
            val value = parse(new)
            app.scope.launch {
                if (value != null) app.dao.put(Entry(item.id, day, value))
                else if (new.isBlank()) app.dao.clearEntry(item.id, day)
            }
        },
        Modifier.fillMaxWidth(), label = { Text(item.name) }, singleLine = true, isError = invalid,
        supportingText = {
            if (invalid) Text("Enter a number, such as 72.5")
            else previous?.let { Text("${numberText(it.value)} on ${dayText(it.day)}") }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** Yesterday's open care, for a few hours after midnight. A task ticked here stays in view, so a slip can be undone. */
@Composable
private fun YesterdayPanel(items: List<Item>, entries: List<Entry>, today: Long) {
    val app = LocalContext.current.app
    val day = today - 1
    val masks = entries.masksOn(day)
    val touched = remember(today) { mutableStateListOf<Pair<Long, Int>>() }
    val tasks = lateTasks(items, entries, today, rememberMinute(), optional = true)
        .filter { it.isOpen(masks) || (it.item.id to it.slot) in touched }
    if (tasks.isEmpty()) return
    Panel {
        Text("Yesterday", style = MaterialTheme.typography.titleLarge)
        Text(
            "Did it but forgot to tick? You can until ${timeText(LATE_TICKS)}. Never take a dose now to catch up.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        tasks.forEach { task ->
            val done = !task.isOpen(masks)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).toggleable(done, role = Role.Checkbox) { on ->
                    touched += task.item.id to task.slot
                    app.scope.launch { app.dao.setDone(task.item.id, day, task.slot, on) }
                },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                CareIcon(task.item.care, Modifier.size(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(task.item.name, style = MaterialTheme.typography.titleMedium)
                    task.at?.let { Text(timeText(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Tick(done, Modifier.padding(end = 4.dp))
            }
        }
    }
}
