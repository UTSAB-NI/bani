package app.trackapp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

private val Board = Color(0xFF0A1034)

private val previews = listOf(
    R.drawable.fb_next_1, R.drawable.fb_next_2, R.drawable.fb_next_3, R.drawable.fb_next_4, R.drawable.fb_next_5, R.drawable.fb_next_6,
)

/** What each career stage adds to the stadium. */
private val built = listOf(
    "a pitch to start on", "real grass and white lines", "a covered stand and the first fans", "two rings of seats and floodlights",
    "a third ring of seats", "the roof, its light ring and the slogan", "the giant banner and fireworks",
)

/** The LED board under the pitch. [side] gives way to [action] when there is one. */
@Composable
fun Scoreboard(line: String, side: String, sideLabel: String, action: String?, onAction: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(Board).drawBehind {
        val step = 5.dp.toPx()
        var y = step
        while (y < size.height) {
            var x = step / 2
            while (x < size.width) { drawCircle(Color(0xFF1C2A66), 0.7.dp.toPx(), Offset(x, y)); x += step }
            y += step
        }
        drawRect(Gold, size = Size(size.width, 2.dp.toPx()))
    }.heightIn(min = 48.dp).padding(start = 24.dp, end = if (action == null) 24.dp else 12.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    AnimatedContent(
        line, Modifier.weight(1f),
        transitionSpec = { (fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 2 }) togetherWith fadeOut(tween(100)) }, label = "board",
    ) { Text(it, Modifier.padding(vertical = 8.dp), color = Gold, style = MaterialTheme.typography.titleMedium) }
    if (action != null) TextButton(onAction) { Text(action, color = Color.White) }
    else Text(side, Modifier.semantics { contentDescription = sideLabel }, color = Color(0xFFC6D3FF), style = MaterialTheme.typography.titleSmall)
}

/** The next stadium, waiting to be built. At the last stage it is the one you have. */
@Composable
fun NextStadium(stage: Int) {
    val shape = RoundedCornerShape(14.dp)
    Image(painterResource(previews[stage.coerceAtMost(previews.lastIndex)]), null, Modifier.size(64.dp).clip(shape).border(2.dp, Gold, shape))
}

/** How far the logged days are from this stage to the next. */
@Composable
fun StageBar(days: Int) {
    val stage = stageIndex(days)
    val from = stageDays[stage]
    val to = stageDays.getOrNull(stage + 1) ?: return
    val fill by animateFloatAsState((days - from) / (to - from).toFloat(), tween(700), label = "stage")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(9.dp).clip(CircleShape)) {
        drawRect(track)
        drawRoundRect(Gold, size = Size(size.width * fill, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
    }
}

/** Full screen when a career stage is reached: the old ground, a flash of light, then the new one. */
@Composable
fun UpgradeMoment(stage: Int, streak: Int, best: Int, sky: Sky, onClose: () -> Unit) = Dialog(
    onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
) {
    val haptics = LocalHapticFeedback.current
    var shown by remember { mutableIntStateOf((stage - 1).coerceAtLeast(0)) }
    var play by remember { mutableStateOf<Play?>(null) }
    val flash = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        delay(900)
        flash.animateTo(1f, tween(260))
        shown = stage
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        flash.animateTo(0f, tween(700))
        title.animateTo(1f, bouncy())
        play = Play(Act.SKY)
        progress.snapTo(0f)
        progress.animateTo(1f, tween(4200, easing = LinearEasing))
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF070C2C))) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            FootballScene(shown, streak, best, sky, play, { progress.value }, null, { true }, Modifier.fillMaxSize(), titled = false)
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(0.86f to Color.Transparent, 1f to Color(0xFF070C2C)))
                drawRect(Color.White, alpha = flash.value)
            }
        }
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
        ) {
            Column(Modifier.graphicsLayer { alpha = title.value.coerceIn(0f, 1f); scaleX = 0.8f + 0.2f * title.value; scaleY = scaleX }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Stadium upgraded", color = Color(0xFFC6D3FF), style = MaterialTheme.typography.titleMedium)
                Text(stageName(stage, Theme.FOOTBALL), color = Gold, style = MaterialTheme.typography.headlineLarge)
                Text("New: ${built[stage]}", color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
            Row(Modifier.padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = "Stadium ${stage + 1} of ${stageDays.size}" }, Arrangement.spacedBy(6.dp)) {
                for (i in stageDays.indices) Spacer(Modifier.width(28.dp).height(7.dp).background(if (i <= shown) Gold else Color(0xFF33427F), CircleShape))
            }
            GameButton("Step onto the pitch", onClose, Modifier.fillMaxWidth())
        }
    }
}
