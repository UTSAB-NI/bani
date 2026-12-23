package app.trackapp

import android.Manifest.permission.POST_NOTIFICATIONS
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

fun visitTime(visit: Visit) = dayText(visit.day) + visit.minute?.let { " at ${timeText(it)}" }.orEmpty()

/** Coming appointments, with a way to add one. Past ones are in the history of their day. */
@Composable
fun VisitPanel(j: Journey, today: Long) = Panel {
    var editing by rememberSaveable { mutableStateOf<Long?>(null) } // 0 adds a new one
    Text("Appointments", style = MaterialTheme.typography.titleLarge)
    j.visits.filter { it.day >= today }.forEach { visit ->
        Column(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Edit", role = Role.Button) { editing = visit.id },
        ) {
            Text(visit.title, style = MaterialTheme.typography.titleMedium)
            Text(visitTime(visit), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    OutlinedButton({ editing = 0 }) { Text("Add appointment") }
    editing?.let { id ->
        val old = j.visits.firstOrNull { it.id == id }
        if (id == 0L || old != null) VisitSheet(old ?: Visit(trackerId = j.tracker.id, title = "", day = today + 1), today) { editing = null }
    }
}

@Composable
private fun VisitSheet(visit: Visit, today: Long, onClose: () -> Unit) {
    val app = LocalContext.current.app
    var title by rememberSaveable { mutableStateOf(visit.title) }
    var day by rememberSaveable { mutableLongStateOf(visit.day) }
    var minute by rememberSaveable { mutableStateOf(visit.minute) }
    var pickingDay by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val askNotify = rememberLauncherForActivityResult(RequestPermission()) {}
    Sheet(onClose) { close ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (visit.id == 0L) "Add appointment" else "Edit appointment", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                title, { title = it }, Modifier.fillMaxWidth(), label = { Text("What for") }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
            if (title.isEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Doctor visit", "Blood test").forEach { AssistChip({ title = it }, { Text(it) }) }
            }
            OutlinedButton({ pickingDay = true }) { Text(dayText(day)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ pickingTime = true }) { Text(minute?.let(::timeText) ?: "Add a time") }
                if (minute != null) TextButton({ minute = null }) { Text("Remove time") }
            }
            Text("Reminds you at ${timeText(18 * 60)} the day before and at ${timeText(8 * 60)} on the day.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            GameButton("Save", {
                if (!saving) {
                    saving = true
                    app.scope.launch {
                        val new = visit.copy(title = title.trim(), day = day, minute = minute)
                        val id = if (new.id == 0L) app.dao.insert(new) else new.id.also { app.dao.update(new) }
                        Reminders.cancelVisit(app, id)
                        Reminders.scheduleVisit(app, new.copy(id = id))
                    }
                    if (Build.VERSION.SDK_INT >= 33) askNotify.launch(POST_NOTIFICATIONS)
                    close()
                }
            }, Modifier.fillMaxWidth(), enabled = title.isNotBlank() && !saving)
            if (visit.id != 0L) TextButton({
                Reminders.cancelVisit(app, visit.id)
                app.scope.launch { app.dao.delete(visit) }
                close()
            }) { Text("Delete appointment", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (pickingDay) DayDialog(maxOf(day, today), { day = it }, { pickingDay = false }, future = true)
    if (pickingTime) TimeDialog(minute ?: 600, { minute = it }, { pickingTime = false })
}
