package app.trackapp

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF17324D)
val Cobalt = Color(0xFF3557C9)
val Marigold = Color(0xFFFFB938)
private val MarigoldEdge = Color(0xFFD18A0C)
val Leaf = Color(0xFF3FA05A)
val LeafLight = Color(0xFF86C955)
val Blossom = Color(0xFFFF9E7A)

private val light = lightColorScheme(
    primary = Cobalt, onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4FF), onPrimaryContainer = Ink,
    secondaryContainer = Color(0xFFCDEBD0), onSecondaryContainer = Ink,
    background = Color(0xFFEEF6F9), onBackground = Ink,
    surface = Color(0xFFEEF6F9), onSurface = Ink, onSurfaceVariant = Color(0xFF4A637B),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFDDE9EF),
    outline = Color(0xFF7890A5), outlineVariant = Color(0xFFC5D5DF),
)

val darkColors = darkColorScheme(
    primary = Color(0xFFB3C3FF), onPrimary = Ink,
    primaryContainer = Color(0xFF2B4192), onPrimaryContainer = Color(0xFFE3E9FF),
    secondaryContainer = Color(0xFF235440), onSecondaryContainer = Color(0xFFDDF3DD),
    background = Color(0xFF142740), onBackground = Color(0xFFE8F0F7),
    surface = Color(0xFF142740), onSurface = Color(0xFFE8F0F7), onSurfaceVariant = Color(0xFFB0C3D4),
    surfaceContainer = Color(0xFF1D3553), surfaceContainerLow = Color(0xFF1D3553),
    surfaceContainerHigh = Color(0xFF1D3553), surfaceContainerHighest = Color(0xFF2B4767),
    outline = Color(0xFF8299AE), outlineVariant = Color(0xFF3A5674),
)

@OptIn(ExperimentalTextApi::class)
private val baloo = FontFamily(listOf(500, 600, 700, 800).map {
    Font(R.font.baloo2, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private fun style(size: Int, line: Int, weight: Int) =
    TextStyle(fontFamily = baloo, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))

private val type = Typography(
    displayLarge = style(57, 64, 700), // the time picker sizes its digit boxes for exactly this
    headlineLarge = style(36, 40, 800),
    headlineSmall = style(26, 32, 700),
    titleLarge = style(22, 28, 700),
    titleMedium = style(18, 24, 700),
    titleSmall = style(15, 20, 600),
    bodyLarge = style(17, 24, 500),
    bodyMedium = style(15, 21, 500),
    bodySmall = style(14, 19, 500),
    labelLarge = style(16, 20, 600),
    labelMedium = style(14, 18, 600),
    labelSmall = style(13, 16, 600),
)

@Composable
fun TrackTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) darkColors else light,
    typography = type,
    shapes = Shapes(small = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(32.dp)),
    content = content,
)

/** The one main action on a screen: a chunky key that sinks when pressed. */
@Composable
fun GameButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, done: Boolean = false) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    // Down at once, back up with a little bounce.
    val sink = animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(40) else bouncy(), label = "press")
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.alpha(if (enabled) 1f else 0.45f)
            .clickable(touches, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .background(if (done) Color(0xFF2E7D4A) else MarigoldEdge, shape).padding(bottom = 6.dp),
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier.graphicsLayer { translationY = 5.dp.toPx() * sink.value }.clip(shape).background(if (done) LeafLight else Marigold)
                .defaultMinSize(minHeight = 56.dp).padding(horizontal = 28.dp, vertical = 12.dp),
            Alignment.Center,
        ) { Text(text, color = Ink, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
    }
}

private val panelShape = RoundedCornerShape(24.dp)

/** The app's one card: a raised white tile that groups what belongs together. */
@Composable
fun Panel(modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().shadow(8.dp, panelShape, ambientColor = Color(0x5517324D), spotColor = Color(0x5517324D))
        .background(MaterialTheme.colorScheme.surfaceContainer, panelShape).padding(16.dp),
    Arrangement.spacedBy(gap), content = content,
)

/** A round tick that fills and draws itself. Only a picture: the row around it takes the tap. */
@Composable
fun Tick(done: Boolean, modifier: Modifier = Modifier) {
    val fill by animateFloatAsState(if (done) 1f else 0f, tween(320), label = "tick")
    val outline = MaterialTheme.colorScheme.outline
    Canvas(modifier.size(32.dp)) {
        val r = size.minDimension / 2
        drawCircle(outline, r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        if (fill > 0f) {
            drawCircle(Color(0xFF2E8B4C), r * (0.4f + 0.6f * fill), alpha = fill)
            val a = Offset(r * 0.56f, r * 1.04f)
            val b = Offset(r * 0.88f, r * 1.36f)
            val c = Offset(r * 1.46f, r * 0.70f)
            val pen = 3.dp.toPx()
            drawLine(Color.White, a, lerp(a, b, (fill * 2.5f).coerceAtMost(1f)), pen, StrokeCap.Round)
            if (fill > 0.4f) drawLine(Color.White, b, lerp(b, c, (fill - 0.4f) / 0.6f), pen, StrokeCap.Round)
        }
    }
}
