package app.trackapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
        val items = j.items.filter { it.active }
        val entries = j.entries
        val notes = j.notes
        val start = j.tracker.startDay
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 32.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Text("Today locks at midnight. What is not ticked by then stays missed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (items.isEmpty()) Text("To log medicines or numbers, add them with the pencil on the home page.")
            // Tasks not due today stay at the end, because they can still be done early.
            items.filter { it.kind == ItemKind.CHECK }.sortedBy { it.due(day, entries.tickedDays(it.id)) == Due.NO }.forEach { item ->
                val mine = entries.filter { it.itemId == item.id }.associate { it.day to it.value.toInt() }
                val mask = mine[day] ?: 0
                // Counts only due days since the start, so week one does not read as missed doses.
                val due = (maxOf(start, today - 13)..today).filter { item.due(it, mine.keys) == Due.YES }
                val dueNow = item.due(day, mine.keys)
                val kept = due.count { item.isComplete(mine[it] ?: 0) }
                val times = item.timeList()
                val rounded = MaterialTheme.shapes.small
                fun tick(slot: Int, label: String) = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(rounded)
                    .toggleable(mask and (1 shl slot) != 0, role = Role.Checkbox) { on ->
                        app.scope.launch { app.dao.setDone(item.id, day, slot, on) }
                        if (on) Reminders.dismiss(app, item.id)
                    }.semantics { contentDescription = label }
                Column {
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
                                        item.weekly > 0 -> "${weekCount(day, mine.keys)} of ${item.weekly} this week" + if (dueNow == Due.YES) ", due today" else ""
                                        dueNow == Due.NO -> "Not due today"
                                        else -> ""
                                    },
                                    item.hint,
                                    when (if (item.weekly > 0) 0 else due.size) { 0 -> ""; 1 -> "Done $kept of 1 day"; else -> "Done $kept of ${due.size} days" },
                                ).filter { it.isNotEmpty() }.joinToString(". "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (times.size <= 1) Checkbox(mask and 1 != 0, onCheckedChange = null, Modifier.padding(end = 8.dp))
                    }
                    if (times.size > 1) times.forEachIndexed { slot, minutes ->
                        val time = timeText(minutes)
                        Row(tick(slot, "${item.name} $time").padding(start = 56.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(time, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Checkbox(mask and (1 shl slot) != 0, onCheckedChange = null)
                        }
                    }
                }
            }
            items.filter { it.kind == ItemKind.NUMBER }.forEach { item ->
                key(item.id, day) { NumberField(item, day, entries.filter { it.itemId == item.id }) }
            }
            if (j.tracker.kind == Kind.EXERCISE) LiftSection(j, day)
            key(day) { NoteField(j.tracker, day, notes) }
        }
    }
}

/** Notes stay open on past days: they change no result, and are the place to say "took it, forgot to tick". */
@Composable
fun NoteField(tracker: Tracker, day: Long, notes: List<Note>) {
    val app = LocalContext.current.app
    var text by rememberSaveable { mutableStateOf(notes.firstOrNull { it.day == day }?.text.orEmpty()) }
    OutlinedTextField(
        text,
        { new ->
            text = new
            app.scope.launch {
                if (new.isBlank()) app.dao.clearNote(tracker.id, day) else app.dao.put(Note(tracker.id, day, new))
            }
        },
        Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 3,
        supportingText = { Text(if (tracker.kind == Kind.EXERCISE) "How it felt, aches, anything to remember" else "Side effects, shedding, anything to tell your doctor") },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
    )
}

@Composable
private fun NumberField(item: Item, day: Long, entries: List<Entry>) {
    val app = LocalContext.current.app
    var text by rememberSaveable { mutableStateOf(entries.firstOrNull { it.day == day }?.let { numberText(it.value) }.orEmpty()) }
    val invalid = text.isNotBlank() && parseNumber(text) == null
    val previous = entries.firstOrNull { it.day < day }
    OutlinedTextField(
        text,
        { new ->
            text = new
            val value = parseNumber(new)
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
