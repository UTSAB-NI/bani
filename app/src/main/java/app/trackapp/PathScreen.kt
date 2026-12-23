package app.trackapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun PathScreen(trackerId: Long, onBack: () -> Unit, onPreview: () -> Unit) {
    val app = LocalContext.current.app
    val journey by app.journey(trackerId).collectAsStateWithLifecycle()
    val today = rememberToday()
    val gym = journey?.takeIf { it.tracker.kind == Kind.EXERCISE }
    if (gym != null) return GymPathScreen(gym, today, onBack)
    journey?.takeIf { it.tracker.theme == Theme.FOOTBALL }?.let { return SeasonScreen(it, today, onBack, onPreview) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Your path") }, navigationIcon = { BackButton(onBack) })
    }) { inner ->
        val j = journey ?: return@Scaffold
        val t = j.tracker
        val angles = j.angles.filter { it.active }.map { it.id }
        val journeyPhotos = j.photos.filter { it.day in t.startDay..today }
        val days = j.leafDays.filter { it in t.startDay..today }.toSet()
        val fullSet = angles.isNotEmpty() &&
            journeyPhotos.filter { it.live }.groupBy { it.day }.values.any { day -> day.map { it.angleId }.containsAll(angles) }
        val elapsed = today - t.startDay
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 32.dp),
        ) {
            Trail(chapters(t.kind), chapterIndex(elapsed))
            Text("Badges", Modifier.padding(top = 24.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            badges(days, journeyPhotos.size, fullSet, weekStreak(days, t.startDay, today)).chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
                    row.forEach { BadgeView(it, Modifier.weight(1f)) }
                }
            }
            Letter(t, elapsed)
        }
    }
}

/** Stops swing left and right along a dashed path; walked stretches are solid. */
@Composable
private fun Trail(chapters: List<Chapter>, current: Int) {
    val walked = MaterialTheme.colorScheme.primary
    val ahead = MaterialTheme.colorScheme.outlineVariant
    val page = MaterialTheme.colorScheme.surface
    chapters.forEachIndexed { i, chapter ->
        val indent = if (i % 2 == 0) 0.dp else 40.dp
        val nextIndent = if (i % 2 == 0) 40.dp else 0.dp
        Row(
            Modifier.fillMaxWidth().heightIn(min = 112.dp).drawBehind {
                if (i == chapters.lastIndex) return@drawBehind
                val r = 22.dp.toPx()
                val from = Offset(indent.toPx() + r, r)
                val to = Offset(nextIndent.toPx() + r, size.height + r)
                val path = Path().apply {
                    moveTo(from.x, from.y)
                    cubicTo(from.x, from.y + size.height * 0.6f, to.x, to.y - size.height * 0.6f, to.x, to.y)
                }
                drawPath(path, if (i < current) walked else ahead, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
            }.semantics(mergeDescendants = true) {
                stateDescription = if (i < current) "Finished" else if (i == current) "You are here" else "Ahead"
            },
        ) {
            Canvas(Modifier.padding(start = indent).size(44.dp)) {
                drawCircle(if (i <= current) walked else ahead)
                if (i == current) drawFlower(center, size.width * 0.42f)
                else drawCircle(page, size.width * 0.2f)
            }
            Column(Modifier.padding(start = if (i % 2 == 0) 56.dp else 16.dp, bottom = 20.dp)) {
                Text(chapter.name, style = MaterialTheme.typography.titleLarge)
                Text(chapter.about, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BadgeView(badge: Badge, modifier: Modifier) {
    val blank = MaterialTheme.colorScheme.surfaceContainerHighest
    val page = MaterialTheme.colorScheme.surface
    Column(
        modifier.semantics(mergeDescendants = true) { stateDescription = if (badge.earned) "Earned" else "Not earned yet" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(72.dp)) {
            if (badge.earned) drawFlower(center, size.width * 0.48f, badge.petals)
            else drawFlower(center, size.width * 0.48f, badge.petals, blank, page)
        }
        Text(badge.name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        Text(
            badge.how, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun Letter(tracker: Tracker, elapsed: Long) {
    val dao = LocalContext.current.app.dao
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    val opensOn = tracker.startDay + LETTER_DAY - 1
    Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
        Text("Letter to yourself", style = MaterialTheme.typography.headlineSmall)
        val letter = tracker.letter
        when {
            letter != null && elapsed >= LETTER_DAY - 1 -> Text(letter, style = MaterialTheme.typography.bodyLarge)
            letter != null -> Text("Sealed. It opens on ${dayText(opensOn)}.", style = MaterialTheme.typography.bodyLarge)
            elapsed < LETTER_DAY - 1 -> {
                Text("Write how today feels. It stays sealed until ${dayText(opensOn)}, and you can't edit it.")
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 4, label = { Text("Your letter") })
                GameButton(
                    "Seal letter", { scope.launch { dao.setLetter(tracker.id, draft.trim()) } },
                    Modifier.fillMaxWidth(), enabled = draft.isNotBlank(),
                )
            }
            else -> Text("Letters are for the first $LETTER_DAY days.")
        }
    }
}
