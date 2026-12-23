package app.trackapp

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException

/** One place a backup goes to, as the screen shows it. */
class BackupStep(val name: String) {
    enum class State { WAITING, RUNNING, DONE, FAILED }

    var state by mutableStateOf(State.WAITING)
        private set
    var percent by mutableIntStateOf(0)
        private set
    var line by mutableStateOf("Waiting")
        private set

    fun show(percent: Int, line: String) { this.percent = percent; this.line = line }

    /** Runs [work] and shows how it ended. A failure stays in this step, so the next one still runs. */
    suspend fun follow(work: suspend (show: (Int, String) -> Unit) -> String) {
        state = State.RUNNING
        show(0, "Getting ready")
        try {
            line = work(::show)
            state = State.DONE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            line = e.message ?: "Something went wrong."
            state = State.FAILED
        }
    }
}

/** Counts bytes into a percentage. It stays under 100, because the last answer or check is still to come. */
class Meter(private val total: Long, private val show: (percent: Int) -> Unit) {
    private var done = 0L
    fun add(bytes: Int) { done += bytes; show(if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 99).toInt()) }
}

fun InputStream.pour(out: OutputStream?, moved: (Int) -> Unit) {
    val buffer = ByteArray(65536)
    while (true) {
        val count = read(buffer)
        if (count < 0) return
        out?.write(buffer, 0, count)
        moved(count)
    }
}

@Composable
fun BackupProgress(steps: List<BackupStep>, onClose: () -> Unit) {
    val ended = steps.all { it.state == BackupStep.State.DONE || it.state == BackupStep.State.FAILED }
    val failed = steps.any { it.state == BackupStep.State.FAILED }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 16.dp).animateContentSize(),
            Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    if (!ended) "Backing up" else if (failed) "Backup not complete" else "Backup up to date",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge,
                )
                if (ended) TextButton(onClose) { Text("Close") }
                else Text("Keep the app open", Modifier.padding(end = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            steps.forEach { StepRow(it) }
        }
    }
}

@Composable
private fun StepRow(step: BackupStep) = Row(Modifier.fillMaxWidth().padding(end = 12.dp), Arrangement.spacedBy(14.dp)) {
    val failed = step.state == BackupStep.State.FAILED
    if (failed) Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.error, CircleShape), Alignment.Center) {
        Text("!", color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.titleMedium)
    } else Tick(step.state == BackupStep.State.DONE)
    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(step.name, style = MaterialTheme.typography.titleMedium)
            if (step.state == BackupStep.State.RUNNING) Text("${step.percent}%", style = MaterialTheme.typography.titleMedium)
        }
        if (step.state == BackupStep.State.RUNNING) {
            val filled by animateFloatAsState(step.percent / 100f, tween(300), label = "backup")
            LinearProgressIndicator(
                { filled }, Modifier.fillMaxWidth().height(10.dp), color = Leaf,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
        Text(step.line, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
