package app.trackapp

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/** An angle or log item, reduced to what the editor needs. */
private class Named(val id: Long, val name: String, val active: Boolean, val note: String = "")

/** [openItem] is the care task to open at once, or 0. */
@Composable
fun EditScreen(trackerId: Long, onBack: () -> Unit, onBackup: () -> Unit, onArrange: () -> Unit, openItem: Long) {
    val context = LocalContext.current
    val app = context.app
    val dao = app.dao
    val live by app.journey(trackerId).collectAsStateWithLifecycle()
    val journey = rememberLast(live)
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var editingItem by rememberSaveable { mutableStateOf<Long?>(openItem.takeIf { it > 0 }) }
    fun save(block: suspend () -> Unit) { app.scope.launch { block() } }
    fun today() = LocalDate.now().toEpochDay()

    val askNotify = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (!ok) Toast.makeText(context, "Allow notifications in Android settings to get the reminder", Toast.LENGTH_LONG).show()
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Edit journey") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        val j = journey ?: return@Scaffold
        val t = j.tracker
        val angles = j.angles
        val items = j.items
        val photos = j.photos
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 32.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            if (t.remindAt != null || items.any { it.active && it.times.isNotEmpty() && !it.isFinished(today()) }) NotificationsOff()
            var name by rememberSaveable { mutableStateOf(t.name) }
            val trackers by app.trackers.collectAsStateWithLifecycle()
            fun taken(text: String) = trackers.orEmpty().any { it.id != t.id && it.name.equals(text.trim(), ignoreCase = true) }
            Panel {
            OutlinedTextField(
                name,
                { new -> name = new; if (new.isNotBlank() && !taken(new)) save { dao.renameTracker(t.id, new.trim()) } },
                Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = name.isBlank() || taken(name),
                supportingText = if (taken(name)) { { Text("Another journey has this name, so it was not saved") } } else null,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
            OutlinedButton({ pickingDate = true }) { Text("Started ${dayText(t.startDay)}") }
            }

            val gym = t.kind == Kind.EXERCISE
            if (!gym) Panel {
                Text("Look", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Theme.entries.forEach { theme -> FilterChip(t.theme == theme, { save { dao.setTheme(t.id, theme) } }, { Text(theme.label) }) }
                }
                Text("Both looks share the same progress, so you can switch at any time.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (t.kind == Kind.WEIGHT) Panel {
                Text("This journey can move to the new gym", style = MaterialTheme.typography.titleLarge)
                Text(
                    "A character that gets fitter replaces the plant. Photos, numbers and notes stay. The daily photo reminder is " +
                        "turned off, because the gym asks for photos once a week. You cannot move it back.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton({ save { Reminders.cancel(context, t.id); Reminders.dismissPhoto(context, t.id); dao.moveToGym(t.id) } }) { Text("Move to the gym") }
            }
            if (gym) Panel {
                var target by rememberSaveable { mutableStateOf(t.target?.let(::numberText).orEmpty()) }
                Text("Your goal", style = MaterialTheme.typography.titleLarge)
                GoalPicker(
                    t.goal, target,
                    onGoal = { save { dao.setGoal(t.id, it, parseWeight(target)) } },
                    onTarget = { new -> target = new; if (new.isBlank() || parseWeight(new) != null) save { dao.setGoal(t.id, t.goal, parseWeight(new)) } },
                )
                j.workout?.let { w ->
                    OutlinedButton({ editingItem = w.id }) {
                        Text("${w.weekly} ${if (w.weekly == 1) "workout" else "workouts"} a week" + (w.timeList().firstOrNull()?.let { ", reminder at ${timeText(it)}" } ?: ", no reminder"))
                    }
                }
            }

            Panel { Section(
                "Photo angles", "Add an angle", angles.map { Named(it.id, it.name, it.active) },
                add = { save { dao.addAngle(Angle(trackerId = t.id, name = it)) } },
                rename = { id, new -> save { dao.renameAngle(id, new) } },
                remove = { save { dao.removeAngle(it) } },
                restore = { save { dao.setAngleActive(it, true) } },
            ) }
            val care = items.filter { it.kind == ItemKind.CHECK && it.care != Care.WORKOUT }
            val (finished, current) = care.partition { it.active && it.isFinished(today()) }
            Panel {
            Section(
                "Care tasks", if (gym) "Add a habit, such as Drink water" else "Add a medicine or habit", current.map { Named(it.id, it.name, it.active, it.endsOn?.let { end -> ", ends ${dayText(end)}" }.orEmpty()) },
                add = { save { editingItem = dao.addItem(Item(trackerId = t.id, name = it, kind = ItemKind.CHECK)) } },
                rename = { _, _ -> }, remove = {},
                restore = { save { dao.restoreItem(it, today()); dao.item(it)?.let { item -> Reminders.scheduleItem(app, item, before = null) } } },
                onEdit = { editingItem = it },
            )
            OutlinedButton(onArrange) { Text("Arrange home page") }
            if (finished.isNotEmpty()) {
                Text("Finished, history kept. Tap to start again.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    finished.forEach { AssistChip({ editingItem = it.id }, { Text(it.name) }) }
                }
            }
            val ideas = if (t.kind == Kind.HAIR) hairCare.filter { idea -> care.none { it.name.equals(idea.name, ignoreCase = true) } } else emptyList()
            if (ideas.isNotEmpty()) {
                Text("Quick add. Set each one as your doctor prescribed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ideas.forEach { idea ->
                        AssistChip({ save { editingItem = dao.addItem(idea.copy(trackerId = t.id)) } }, { Text("+ ${idea.name}") })
                    }
                }
            }
            }
            Panel { Section(
                "Numbers", "Add a number, such as Weight (kg)",
                items.filter { it.kind == ItemKind.NUMBER }.map { Named(it.id, it.name, it.active) },
                add = { save { dao.addItem(Item(trackerId = t.id, name = it, kind = ItemKind.NUMBER)) } },
                rename = { id, new -> save { dao.renameItem(id, new) } },
                remove = { save { dao.removeItem(it, today()) } },
                restore = { save { dao.restoreItem(it, today()) } },
            ) }

            if (!gym || t.remindAt != null) Panel {
            if (!gym) Text("Photo reminder", style = MaterialTheme.typography.titleLarge)
            if (!gym) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ pickingTime = true }) { Text(t.remindAt?.let { "Daily at ${timeText(it)}" } ?: "Set a daily reminder") }
                if (t.remindAt != null) TextButton({
                    save { dao.setReminder(t.id, null); Reminders.cancel(context, t.id); Reminders.dismissPhoto(context, t.id) }
                }) { Text("Turn off") }
            }

            t.remindAt?.let { at ->
                RepeatChips(t.remindEvery) { every -> save { dao.setRemindEvery(t.id, every); Reminders.schedule(app, t.id, at, every) } }
            }

            }

            Panel {
            Text("Safety", style = MaterialTheme.typography.titleLarge)
            LockSwitch()
            OutlinedButton(onBackup) { Text("Backup and restore") }
            TextButton({ deleting = true }) { Text("Delete journey", color = MaterialTheme.colorScheme.error) }
            }
        }

        items.firstOrNull { it.id == editingItem }?.let { item ->
            CareSheet(
                item,
                // A course counts from its first dose, but a restarted one from today.
                started = if (item.isFinished(today()) || item.history.isNotEmpty()) null else j.entries.filter { it.itemId == item.id }.minOfOrNull { it.day },
                taken = { name -> items.any { it.id != item.id && it.kind == ItemKind.CHECK && it.name.equals(name.trim(), ignoreCase = true) } },
                onSave = { new ->
                    save { saveCare(app, item, new, today()) }
                    if (new.times.isNotEmpty() && Build.VERSION.SDK_INT >= 33) askNotify.launch(POST_NOTIFICATIONS)
                },
                onRemove = { Reminders.cancelItem(context, item.id); save { dao.removeItem(item.id, today()) } },
                onClose = { editingItem = null },
            )
        }
        if (pickingDate) DayDialog(t.startDay, { save { dao.setStartDay(t.id, it) } }, { pickingDate = false })
        if (pickingTime) {
            TimeDialog(
                t.remindAt ?: 1200,
                onPick = { minutes ->
                    save { dao.setReminder(t.id, minutes); Reminders.setPhotoTime(app, t.id, minutes, t.remindEvery) }
                    if (Build.VERSION.SDK_INT >= 33) askNotify.launch(POST_NOTIFICATIONS)
                },
                onClose = { pickingTime = false },
            )
        }
        if (deleting) AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${t.name}?") },
            text = { Text("This erases its ${photos.size} photos, daily log and notes from this phone. It cannot be undone.") },
            confirmButton = {
                TextButton({
                    deleting = false
                    Reminders.cancel(context, t.id)
                    items.forEach { Reminders.cancelItem(context, it.id) }
                    save { app.photos.deleteTracker(t.id) }
                    onBack()
                }) { Text("Delete journey", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
    }
}

/** Without permission every reminder fails silently, so say it where reminders are set. */
@Composable
private fun NotificationsOff() {
    val context = LocalContext.current
    fun allowed() = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    var on by remember { mutableStateOf(allowed()) }
    LifecycleResumeEffect(Unit) { on = allowed(); onPauseOrDispose {} }
    if (!on) Panel {
        Text("Reminders cannot ring", style = MaterialTheme.typography.titleLarge)
        Text("Notifications for Bani are off in Android settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton({
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("Open settings") }
    }
}

@Composable
fun TimeDialog(minutes: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val time = rememberTimePickerState(minutes / 60, minutes % 60)
    AlertDialog(
        onDismissRequest = onClose,
        text = { TimePicker(time) },
        confirmButton = { TextButton({ onPick(time.hour * 60 + time.minute); onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

fun timeText(minutes: Int) =
    LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** Tap a chip to rename or remove it. Removed entries that hold history can be brought back. */
@Composable
private fun Section(
    title: String, hint: String, rows: List<Named>,
    add: (String) -> Unit, rename: (Long, String) -> Unit, remove: (Long) -> Unit, restore: (Long) -> Unit,
    onEdit: ((Long) -> Unit)? = null,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val (active, stopped) = rows.partition { it.active }
    fun submit() {
        val name = typed.trim()
        val match = rows.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (name.isNotEmpty() && match == null) add(name) else if (match?.active == false) restore(match.id)
        typed = ""
    }

    Text(title, style = MaterialTheme.typography.titleLarge)
    if (active.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        active.forEach { AssistChip({ onEdit?.invoke(it.id) ?: run { editing = it.id } }, { Text(it.name + it.note) }) }
    }
    OutlinedTextField(
        typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text(hint) }, singleLine = true,
        trailingIcon = { TextButton(::submit, enabled = typed.isNotBlank()) { Text("Add") } },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { submit() },
    )
    if (stopped.isNotEmpty()) {
        Text("Removed, history kept. Tap to bring back.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            stopped.forEach { AssistChip({ restore(it.id) }, { Text(it.name) }) }
        }
    }

    active.firstOrNull { it.id == editing }?.let { row ->
        var name by rememberSaveable(row.id) { mutableStateOf(row.name) }
        val twin = rows.any { it.id != row.id && it.name.equals(name.trim(), ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit ${row.name}") },
            text = {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Name") }, singleLine = true, isError = twin,
                    supportingText = if (twin) { { Text("This name is already used") } } else null,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                )
            },
            confirmButton = {
                TextButton({ rename(row.id, name.trim()); editing = null }, enabled = name.isNotBlank() && !twin) { Text("Save") }
            },
            dismissButton = {
                TextButton({ remove(row.id); editing = null }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}
