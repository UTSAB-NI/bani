package app.trackapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val Tile = Color(0xFF23307A)
private val TileOff = Color(0xFF1B2560)
private val Grey = Color(0xFF6C78A8)
private val Won = Color(0xFF57B867)

/** The football path: this season's cups, the trophy room, the squad and the career. */
@Composable
fun SeasonScreen(j: Journey, today: Long, onBack: () -> Unit, onPreview: () -> Unit) = MaterialTheme(
    colorScheme = darkColors.copy(surface = Night, background = Night, surfaceContainer = Tile, surfaceContainerHighest = TileOff, onSurfaceVariant = Color(0xFFC6D0F5)),
    typography = MaterialTheme.typography, shapes = MaterialTheme.shapes,
) {
    DarkStatusIcons(false)
    val t = j.tracker
    val first = remember(j, today) { j.firstMatch(today) }
    val seasons = remember(j, today) { seasons(first, j.matchWins(today), today) }
    val season = seasons.last()
    val cabinet = t.trophies.trophyKeys() + trophyKeys(seasons)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val growth = growth(j.leafDays, t.startDay, today)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Season ${season.number}") }, navigationIcon = { BackButton(onBack) },
            actions = { Image(painterResource(R.drawable.fb_crest), null, Modifier.padding(end = 20.dp).size(40.dp)) },
        )
    }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 32.dp),
        ) {
            Text(
                "Day ${season.day} of $SEASON_DAYS. A day with all care done is a match won. If no care is due, a photo wins it.",
                Modifier.padding(bottom = 12.dp), color = quiet,
            )
            OutlinedButton(onPreview, Modifier.padding(bottom = 20.dp)) { Text("Preview stadiums and celebrations") }
            Road(season.runs, seasonStart(first, season.number))
            Text("Trophy room", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineSmall)
            Text("${cabinet.size} won. Trophies are never taken away.", Modifier.padding(bottom = 12.dp), color = quiet)
            Cup.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                    row.forEach { cup ->
                        val count = trophyCount(cabinet, cup)
                        Column(
                            Modifier.weight(1f).background(if (count > 0) wonTile else darkTile, RoundedCornerShape(20.dp))
                                .border(1.5.dp, if (count > 0) Gold else Color.Transparent, RoundedCornerShape(20.dp)).padding(8.dp)
                                .semantics(mergeDescendants = true) { stateDescription = if (count > 0) "Won $count ${if (count == 1) "time" else "times"}" else "Not won yet" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CupImage(cup, count > 0, Modifier.size(80.dp))
                            Text(if (count > 1) "${cup.label} ×$count" else cup.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, minLines = 2)
                        }
                    }
                }
            }
            Text("Your squad", Modifier.padding(top = 16.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Squad(careStreak(careDays(j.items, j.entries, today)).best)
            Text("Career", Modifier.padding(top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Career(stageIndex(growth))
            val elapsed = today - t.startDay
            val chapter = chapters(t.kind)[chapterIndex(elapsed)]
            Text(chapter.name, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineSmall)
            Text(chapter.about, color = quiet)
            Letter(t, elapsed)
        }
    }
}

@Composable
private fun CupImage(cup: Cup, won: Boolean, modifier: Modifier) =
    Image(painterResource(cup.art), null, if (won) modifier.drawBehind { drawCircle(cupGlow(center, size.width * 0.5f), size.width * 0.5f) } else modifier, colorFilter = if (won) null else ColorFilter.tint(Grey))

@Composable
private fun Road(runs: List<CupRun>, start: Long) = runs.forEachIndexed { i, run ->
    val indent = if (i % 2 == 0) 0.dp else 44.dp
    val next = if (i % 2 == 0) 44.dp else 0.dp
    val passed = run.state == CupState.WON || run.state == CupState.LOST || run.state == CupState.CLOSED
    val lit = run.state == CupState.WON || run.state == CupState.OPEN
    Row(
        Modifier.fillMaxWidth().heightIn(min = 92.dp).drawBehind {
            if (i == runs.lastIndex) return@drawBehind
            val r = 32.dp.toPx()
            val from = Offset(indent.toPx() + r, r)
            val to = Offset(next.toPx() + r, size.height + r)
            drawPath(Path().apply {
                moveTo(from.x, from.y); cubicTo(from.x, from.y + size.height * 0.6f, to.x, to.y - size.height * 0.6f, to.x, to.y)
            }, if (passed) Won else Color(0xFF2B3777), style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
        }.semantics(mergeDescendants = true) {},
    ) {
        Spacer(Modifier.width(indent))
        Box(
            Modifier.size(64.dp).background(if (lit) Tile else TileOff, CircleShape).border(3.dp, if (lit) Gold else Color(0xFF2B3777), CircleShape),
            Alignment.Center,
        ) { CupImage(run.cup, run.state == CupState.WON, Modifier.size(46.dp)) }
        Column(Modifier.padding(start = 14.dp, bottom = 16.dp)) {
            Text(run.cup.label, style = MaterialTheme.typography.titleLarge)
            Text(run.status(start), color = if (lit) Gold else MaterialTheme.colorScheme.onSurfaceVariant)
            if (run.state == CupState.OPEN || run.state == CupState.AHEAD)
                Text("${run.cup.rule}. Final on day ${run.cup.last}.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A won cup stands in warm light. */
private fun cupGlow(center: Offset, radius: Float) = Brush.radialGradient(listOf(Color(0x66FFD66B), Color.Transparent), center, radius)

private val litTile = Brush.verticalGradient(listOf(Color(0xFF6E88F0), Color(0xFF26367F)))
private val darkTile = Brush.verticalGradient(listOf(TileOff, TileOff))
private val wonTile = Brush.verticalGradient(listOf(Color(0xFF34459C), Color(0xFF1C2861)))

/** The squad arrives with the best care streak, like the garden friends. */
@Composable
fun Squad(best: Int) {
    val context = LocalContext.current
    val players = remember { Friend.entries.map { it to Player.squad(context, it) } }
    players.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
            row.forEach { (friend, player) ->
                val here = best >= friend.days
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) { stateDescription = if (here) "In the squad" else "Not signed yet" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.size(76.dp).clip(RoundedCornerShape(24.dp)).background(if (here) litTile else darkTile)) {
                        if (here) drawBust(player, lit = true)
                        else drawIntoCanvas { canvas ->
                            canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = ColorFilter.tint(Grey) })
                            drawBust(player)
                            canvas.restore()
                        }
                    }
                    Text(friend.squadName, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    Text(if (here) "In the squad" else "${friend.days} days", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Career(stage: Int) {
    val context = LocalContext.current
    val players = remember { stageDays.indices.map { Player.atStage(context, it) } }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        players.forEachIndexed { i, player ->
            Column(
                Modifier.width(104.dp).semantics(mergeDescendants = true) { stateDescription = if (i == stage) "You are here" else if (i < stage) "Reached" else "Ahead" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(
                    Modifier.size(104.dp, 160.dp).clip(RoundedCornerShape(20.dp)).background(if (i <= stage) litTile else darkTile)
                        .border(3.dp, if (i == stage) Gold else Color.Transparent, RoundedCornerShape(20.dp)),
                ) {
                    val s = size.height / 306
                    val paint: () -> Unit = { withTransform({ translate(size.width / 2 - 100 * s, 0f); scale(s, s, Offset.Zero) }) { with(player) { if (i <= stage) drawLit() else draw() } } }
                    if (i <= stage) paint()
                    else drawIntoCanvas { canvas ->
                        canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = ColorFilter.tint(Grey) })
                        paint()
                        canvas.restore()
                    }
                }
                Text(stageName(i, Theme.FOOTBALL), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                Text(if (i == 0) "Day one" else "${stageDays[i]} logged", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
