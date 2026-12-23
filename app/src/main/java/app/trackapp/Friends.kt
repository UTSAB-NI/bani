package app.trackapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val TAU = 2 * PI.toFloat()
private val Red = Color(0xFFE5533D)
private val BirdBlue = Color(0xFF5AA9E6)
private val Glow = Color(0xFFFFF0A0)

/** Friends live around the plant, in the same frame as [GardenScene]. Every path closes when time wraps. */
@Composable
fun FriendsLayer(best: Int, visible: () -> Boolean, modifier: Modifier) {
    if (best < Friend.entries.first().days) return
    val time = rememberLoop(24_000, visible)
    Canvas(modifier) {
        if (!visible()) return@Canvas
        val a = time.value * TAU
        val u = min(size.width, size.height * 0.62f)
        val foot = Offset(size.width / 2, size.height * 0.9f)
        fun at(x: Float, y: Float) = foot + Offset(x * u, -y * u)
        Friend.entries.filter { best >= it.days }.forEach { friend ->
            when (friend) {
                // Walks to and fro along the rim of the pot.
                Friend.LADYBIRD -> drawFriend(friend, at(0.13f * sin(a * 2), 0.205f), u * 0.026f, a, cos(a * 2) < 0)
                Friend.BEE -> drawFriend(friend, at(0.3f * sin(a * 2), 0.46f + 0.07f * sin(a * 4)), u * 0.03f, a, cos(a * 2) < 0)
                Friend.BUTTERFLY -> drawFriend(friend, at(-0.26f + 0.12f * sin(a * 3), 0.6f + 0.06f * cos(a * 2)), u * 0.036f, a, false)
                Friend.BLUEBIRD -> drawFriend(friend, at(0.42f * cos(a), 0.8f + 0.04f * sin(a * 3)), u * 0.042f, a, sin(a) > 0)
                Friend.FIREFLIES -> for (i in 0 until 9) drawFirefly(
                    at(0.42f * sin(a * (1 + i % 2) + i * 2.1f), 0.2f + 0.055f * i + 0.03f * cos(a * 2 + i)), u * 0.008f, 0.5f + 0.5f * sin(a * 8 + i),
                )
                Friend.GOLDEN -> drawFriend(friend, at(0.24f * cos(a * 2), 0.68f + 0.08f * sin(a * 3)), u * 0.046f, a, false)
            }
        }
    }
}

private fun DrawScope.drawFirefly(at: Offset, r: Float, glow: Float) {
    drawCircle(Glow, r * 3.2f, at, alpha = 0.28f * glow)
    drawCircle(Glow, r, at, alpha = 0.35f + 0.65f * glow)
}

/** A rounded body lit from the upper left. */
private fun lit(color: Color, center: Offset, r: Float) =
    Brush.radialGradient(0f to lerp(color, Color.White, 0.55f), 0.5f to color, 1f to lerp(color, Ink, 0.4f), center = center - Offset(r * 0.35f, r * 0.45f), radius = r * 1.6f)

/** [r] is about half the creature's width; [flip] makes it face left. */
private fun DrawScope.drawFriend(friend: Friend, at: Offset, r: Float, a: Float, flip: Boolean) = scale(if (flip) -1f else 1f, 1f, at) {
    val flap = 0.35f + 0.65f * abs(sin(a * 60))
    when (friend) {
        Friend.LADYBIRD -> {
            drawCircle(lit(Ink, at + Offset(r * 0.85f, -r * 0.4f), r * 0.45f), r * 0.45f, at + Offset(r * 0.85f, -r * 0.4f))
            drawArc(lit(Red, at - Offset(0f, r * 0.4f), r), 180f, 180f, true, at - Offset(r, r), Size(r * 2, r * 2))
            for ((x, y) in listOf(-0.45f to -0.35f, 0.1f to -0.65f, 0.4f to -0.25f)) drawCircle(Ink, r * 0.15f, at + Offset(r * x, r * y))
        }
        Friend.BEE -> {
            for (x in listOf(-0.35f, 0.15f)) drawOval(Color.White, at + Offset(r * x, -r * (0.4f + 1.1f * flap)), Size(r * 0.55f, r * 1.1f * flap), alpha = 0.85f)
            val body = Path().apply { addOval(Rect(at - Offset(r, r * 0.62f), Size(r * 2, r * 1.24f))) }
            drawPath(body, lit(Marigold, at, r))
            clipPath(body) { for (x in listOf(-0.45f, 0.05f)) drawRect(Ink, at + Offset(r * x, -r * 0.62f), Size(r * 0.24f, r * 1.24f), alpha = 0.85f) }
            drawCircle(Ink, r * 0.12f, at + Offset(r * 0.66f, -r * 0.12f))
        }
        Friend.BUTTERFLY, Friend.GOLDEN -> {
            val wing = if (friend == Friend.GOLDEN) Marigold else Color(0xFFB79CF2)
            val spot = if (friend == Friend.GOLDEN) Color.White else Blossom
            // Bright at the body, deeper towards the wing tips.
            val shade = Brush.radialGradient(listOf(lerp(wing, Color.White, 0.6f), wing, lerp(wing, Ink, 0.25f)), at, r * 1.15f)
            for (side in listOf(-1, 1)) {
                val w = r * flap
                drawOval(shade, Offset(if (side < 0) at.x - w else at.x, at.y - r * 0.85f), Size(w, r))
                drawOval(shade, Offset(if (side < 0) at.x - w * 0.75f else at.x, at.y), Size(w * 0.75f, r * 0.7f))
                drawCircle(spot, w * 0.17f, Offset(at.x + side * w * 0.55f, at.y - r * 0.38f))
            }
            drawLine(Ink, at - Offset(0f, r * 0.55f), at + Offset(0f, r * 0.55f), r * 0.15f)
        }
        Friend.BLUEBIRD -> {
            drawPath(Path().apply {
                moveTo(at.x - r * 0.6f, at.y); lineTo(at.x - r * 1.5f, at.y - r * 0.4f); lineTo(at.x - r * 1.3f, at.y + r * 0.2f); close()
            }, BirdBlue)
            drawOval(lit(BirdBlue, at, r), at - Offset(r, r * 0.55f), Size(r * 1.8f, r * 1.1f))
            drawOval(Color.White, at + Offset(-r * 0.45f, 0f), Size(r * 0.95f, r * 0.48f))
            drawCircle(lit(BirdBlue, at + Offset(r * 0.72f, -r * 0.42f), r * 0.48f), r * 0.48f, at + Offset(r * 0.72f, -r * 0.42f))
            drawPath(Path().apply {
                moveTo(at.x + r * 1.1f, at.y - r * 0.55f); lineTo(at.x + r * 1.55f, at.y - r * 0.38f); lineTo(at.x + r * 1.1f, at.y - r * 0.25f); close()
            }, Marigold)
            drawCircle(Ink, r * 0.09f, at + Offset(r * 0.85f, -r * 0.5f))
            val lift = r * (1.3f * abs(sin(a * 24)) - 0.4f)
            drawPath(Path().apply {
                moveTo(at.x + r * 0.25f, at.y - r * 0.2f); lineTo(at.x - r * 0.55f, at.y - r * 0.15f); lineTo(at.x - r * 0.5f, at.y - r * 0.2f - lift); close()
            }, Cobalt)
        }
        Friend.FIREFLIES -> for (i in 0 until 5) drawFirefly(at + Offset(r * 0.8f * sin(i * 2.4f), r * 0.8f * cos(i * 1.7f)), r * 0.16f, 1f)
    }
}

private fun DrawScope.drawFlame(center: Offset, r: Float, color: Color, core: Color) {
    fun flame(c: Offset, s: Float) = Path().apply {
        moveTo(c.x + s * 0.1f, c.y - s)
        cubicTo(c.x + s * 0.25f, c.y - s * 0.35f, c.x + s * 0.85f, c.y - s * 0.1f, c.x + s * 0.75f, c.y + s * 0.4f)
        cubicTo(c.x + s * 0.65f, c.y + s * 1.1f, c.x - s * 0.65f, c.y + s * 1.1f, c.x - s * 0.75f, c.y + s * 0.4f)
        cubicTo(c.x - s * 0.8f, c.y, c.x - s * 0.5f, c.y - s * 0.2f, c.x - s * 0.42f, c.y - s * 0.45f)
        cubicTo(c.x - s * 0.2f, c.y - s * 0.2f, c.x - s * 0.05f, c.y - s * 0.5f, c.x + s * 0.1f, c.y - s)
    }
    drawPath(flame(center, r), color)
    drawPath(flame(center + Offset(0f, r * 0.38f), r * 0.5f), core)
}

/** The streak in the corner of the garden; opens the details. */
@Composable
fun StreakPill(streak: Int, label: String, crest: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).background(if (crest) Color(0xB80B1238) else Color.White)
        .then(if (crest) Modifier.border(1.5.dp, Gold, CircleShape) else Modifier).clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = label }
        .padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    val lit = streak > 0
    if (crest) Image(painterResource(R.drawable.fb_crest), null, Modifier.size(26.dp))
    else Canvas(Modifier.size(24.dp)) { drawFlame(center, size.width * 0.46f, if (lit) Color(0xFFFF7A3D) else Color(0xFFC5D5DF), if (lit) Marigold else Color.White) }
    Text("$streak", color = if (crest) Color.White else Ink, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun StreakSheet(days: List<CareDay>, today: Long, theme: Theme, onClose: () -> Unit) = Sheet(onClose) {
    val streak = careStreak(days)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val blank = MaterialTheme.colorScheme.surfaceContainerHighest
    val shadow = lerp(blank, quiet, 0.45f)
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().background(Brush.linearGradient(if (theme == Theme.FOOTBALL) listOf(Color(0xFF7D123C), Color(0xFF1B2A6B)) else listOf(Color(0xFF1F4F6B), Color(0xFF17324D))), RoundedCornerShape(24.dp)).padding(18.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(64.dp)) { drawFlame(center, size.width * 0.44f, Color(0xFFFF7A3D), Marigold) }
            Column {
                Text("${streak.current}-day care streak", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text("Best so far: ${streak.best}", color = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (back in 6 downTo 0) {
                val state = days.getOrNull(days.lastIndex - back)
                val date = LocalDate.ofEpochDay(today - back)
                val name = when (state) {
                    CareDay.KEPT -> "done"; CareDay.MISSED -> "missed"; CareDay.OPEN -> "still open"; else -> "nothing due"
                }
                Column(
                    Modifier.semantics(mergeDescendants = true) { stateDescription = name },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.size(34.dp)) {
                        if (state == CareDay.KEPT) drawFlame(center, size.width * 0.44f, Color(0xFFFF7A3D), Marigold)
                        else drawCircle(blank, size.width * if (state == CareDay.MISSED) 0.36f else 0.16f)
                    }
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = quiet, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(
            "A day counts when every task due that day is done. A times-a-week goal is checked on Sunday. One missed day a week is forgiven, and each day locks at ${timeText(LATE_TICKS)} the next morning. " +
                "Never take extra to catch up: it doesn't help the streak, and it may not be safe.",
            color = quiet,
        )
        if (theme == Theme.FOOTBALL) {
            Text("Your squad", style = MaterialTheme.typography.titleLarge)
            Squad(streak.best)
            Text("Players stay for good, even if a streak ends.", color = quiet)
            return@Column
        }
        Text("Garden friends", style = MaterialTheme.typography.titleLarge)
        Friend.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                row.forEach { friend ->
                    val here = streak.best >= friend.days
                    Column(
                        Modifier.weight(1f).semantics(mergeDescendants = true) { stateDescription = if (here) "Lives here" else "Not here yet" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Canvas(Modifier.size(76.dp).background(if (here) Color(0xFF2C5265) else blank, RoundedCornerShape(24.dp))) {
                            if (here) drawFriend(friend, center, size.width * 0.24f, 0.026f, false)
                            else drawIntoCanvas { canvas ->
                                // The whole friend tinted one grey, so its shape hints at who is coming.
                                canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = ColorFilter.tint(shadow) })
                                drawFriend(friend, center, size.width * 0.24f, 0.026f, false)
                                canvas.restore()
                            }
                        }
                        Text(friend.label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        Text(if (here) "Lives here" else "${friend.days} days", color = quiet, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Text("Friends stay for good, even if a streak ends.", color = quiet)
    }
}
