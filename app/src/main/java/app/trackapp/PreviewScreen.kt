package app.trackapp

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Act.label get() = when (this) {
    Act.KNEE -> "Knee slide"; Act.EAR -> "Can't hear you"; Act.CORNER -> "Corner flag"; Act.SKY -> "Thank you, sky"
    Act.SHIRT -> "Shirt to the crowd"; Act.WINGERS -> "Wingers' dance"; Act.TROPHY -> "Lift the trophy"
}

private val Act.whenShown get() = when (this) {
    Act.KNEE, Act.EAR, Act.CORNER -> "Plays when one task is done."
    Act.SKY -> "Plays when the match is won."
    Act.SHIRT -> "Plays on big streaks: 7, 14, 30, 60, 100, 200 and 300 days."
    Act.WINGERS -> "Plays when care and a photo are done on one day."
    Act.TROPHY -> "Plays on the day a cup is won."
}

private val skies = listOf("Day" to 12, "Sunset" to 17, "Night" to 22, "Dawn" to 6)

/** Tries every stadium, crowd, cup and celebration. It reads and writes no journey, so nothing here is saved. */
@Composable
fun PreviewScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var stage by rememberSaveable { mutableIntStateOf(stageDays.lastIndex) }
    var streak by rememberSaveable { mutableIntStateOf(30) }
    var hour by rememberSaveable { mutableIntStateOf(22) }
    var cup by rememberSaveable { mutableStateOf(Cup.LIGA) }
    var morning by rememberSaveable { mutableStateOf(false) }
    var upgrading by rememberSaveable { mutableStateOf(false) }
    var play by remember { mutableStateOf<Play?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val progress = remember { Animatable(1f) }

    suspend fun perform(act: Act) {
        play = Play(act, cup)
        progress.snapTo(0f)
        progress.animateTo(1f, tween(if (play?.long == true) 4200 else 2600, easing = LinearEasing))
    }
    fun start(block: suspend () -> Unit) {
        job?.cancel()
        play = null
        morning = false
        job = scope.launch { block(); play = null }
    }

    if (upgrading) UpgradeMoment(stage, streak, streak, skyAt(hour)) { upgrading = false }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Preview") }, navigationIcon = { BackButton(onBack) },
            actions = {
                TextButton({
                    start {
                        for (step in stageDays.indices) { stage = step; delay(900) }
                        Act.entries.forEach { perform(it); delay(300) }
                        morning = true
                    }
                }) { Text("Play all") }
            },
        )
    }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            FootballScene(
                stage, streak, streak, skyAt(hour), play, { progress.value }, cup.takeIf { morning }, { true },
                Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "${stageName(stage, Theme.FOOTBALL)} preview" }, titled = false,
            )
            Column(Modifier.fillMaxWidth().height(300.dp).verticalScroll(rememberScrollState()).padding(vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
                Text(
                    play?.act?.whenShown ?: if (morning) "Shows on the morning after a cup." else "Nothing here changes your journey.",
                    Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2,
                )
                Choices("Celebration", Act.entries, { it.label }, { play?.act == it }) { act -> start { perform(act) } }
                Choices("Stadium and player", stageDays.indices.toList(), { "${stageName(it, Theme.FOOTBALL)}, ${stageDays[it]}" }, { stage == it }) { stage = it; morning = false }
                if (stage > 0) TextButton({ start {}; upgrading = true }, Modifier.padding(horizontal = 12.dp)) { Text("Play the upgrade to ${stageName(stage, Theme.FOOTBALL)}") }
                Heading("Streak of $streak: crowd and squad")
                Slider(
                    streak.toFloat(), { streak = it.roundToInt() },
                    Modifier.padding(horizontal = 24.dp).semantics { contentDescription = "Streak" }, valueRange = 0f..100f,
                )
                Choices("Cup", Cup.entries, { it.label }, { cup == it }) { cup = it; if (!morning) start { perform(Act.TROPHY) } }
                Choices("Time of day", skies, { it.first }, { !morning && hour == it.second }) { hour = it.second; morning = false }
                Choices("Morning after a cup", listOf(true, false), { if (it) "Asleep with it" else "Awake" }, { morning == it }) {
                    job?.cancel(); play = null; morning = it
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun <T> Choices(title: String, all: List<T>, label: (T) -> String, chosen: (T) -> Boolean, onPick: (T) -> Unit) {
    Heading(title)
    FlowRow(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp)) {
        all.forEach { FilterChip(chosen(it), { onPick(it) }, { Text(label(it)) }) }
    }
}
