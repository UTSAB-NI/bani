package app.trackapp

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

class Sky(val top: Color, val bottom: Color, val farHill: Color, val nearHill: Color, val text: Color, val night: Boolean)

fun skyAt(hour: Int): Sky = when (hour) {
    in 5..7 -> Sky(Color(0xFF9CCBEA), Color(0xFFFFE0C2), Color(0xFF9CC7B4), Color(0xFF6FB287), Ink, false)
    in 8..16 -> Sky(Color(0xFF86CFEA), Color(0xFFDDF4F2), Color(0xFF9AD6B0), Color(0xFF68BD7C), Ink, false)
    in 17..18 -> Sky(Color(0xFFB9B5EC), Color(0xFFFFCBA8), Color(0xFF8FB0A8), Color(0xFF5E9C80), Ink, false)
    else -> Sky(Color(0xFF14274A), Color(0xFF3C5C8F), Color(0xFF2C5265), Color(0xFF23504F), Color.White, true)
}

/** A branch hangs off [parent] at fraction [at]; [angle] (radians) is relative to the parent. */
private class Branch(val parent: Int, val at: Float, val angle: Float, val length: Float, val birth: Int, val leaves: Int, val depth: Int)

// 10 trunk leaves plus 40 branches of 9: 370 leaves, about one year of logged days.
private val branches: List<Branch> = buildList {
    add(Branch(-1, 0f, 0f, 1f, 0, 10, 0))
    for (k in 1..40) {
        val side = if (k % 2 == 0) 1 else -1
        val spread = (k * 0.618f) % 1f // golden ratio spaces branches evenly without looking regular
        val birth = 10 + (k - 1) * 9
        if (k <= 9) {
            val at = 0.42f + 0.56f * spread
            add(Branch(0, at, side * (1.25f - 0.75f * at + 0.15f * spread), 0.62f - 0.28f * at, birth, 9, 1))
        } else {
            add(Branch(1 + (k - 10) % 9, 0.35f + 0.6f * spread, side * (0.45f + 0.5f * spread), 0.25f, birth, 9, 2))
        }
    }
}

private val leafShape = Path().apply { // unit leaf: stem at the origin, pointing right
    cubicTo(0.2f, -0.45f, 0.7f, -0.45f, 1f, 0f)
    cubicTo(0.7f, 0.45f, 0.2f, 0.45f, 0f, 0f)
}

/**
 * The whole living scene. [growth] is logged days and may be fractional while a new leaf unfolds.
 * [ground] is where the pot stands, as a fraction of the height. Nothing redraws while [visible] is false.
 */
@Composable
fun GardenScene(
    growth: () -> Float, sky: Sky, happy: Boolean, ground: Float, modifier: Modifier = Modifier,
    hop: () -> Float = { 0f }, visible: () -> Boolean = { true },
) {
    val loop = rememberInfiniteTransition(label = "breeze")
    val time = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "time")
    val painter = remember { PlantPainter() }
    Box(modifier) {
        // The backdrop never moves, so it is drawn once into its own texture.
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom), endY = size.height * ground))
            drawSkyLights(sky)
            drawHill(sky.farHill, ground - 0.12f, 0.05f, 0.6f)
            drawHill(sky.nearHill, ground - 0.03f, 0.03f, 2.6f)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val now = if (visible()) time.value else 0f
            val u = min(size.width, size.height * 0.62f)
            val foot = Offset(size.width / 2, size.height * ground - u * hop())
            with(painter) { drawPlant(growth(), foot - Offset(0f, u * 0.235f), u, now) }
            drawPot(foot, u, happy, sky.night, blinking = now % 0.33f > 0.318f)
        }
    }
}

private fun DrawScope.drawSkyLights(sky: Sky) {
    val center = Offset(size.width * 0.82f, size.height * 0.25f)
    val r = size.width * 0.07f
    if (sky.night) {
        for (i in 1..36) {
            val at = Offset(size.width * ((i * 0.618f) % 1f), size.height * 0.55f * ((i * 0.367f) % 1f))
            drawCircle(Color.White.copy(alpha = 0.35f + 0.4f * ((i * 0.27f) % 1f)), 1.5f + i % 3, at)
        }
        drawCircle(Color(0xFFFFF3CF), r, center)
        drawCircle(lerp(sky.top, sky.bottom, 0.3f), r * 0.85f, center + Offset(-r * 0.45f, -r * 0.2f))
    } else {
        drawCircle(Color.White.copy(alpha = 0.25f), r * 1.7f, center)
        drawCircle(Color(0xFFFFE08A), r, center)
    }
}

private fun DrawScope.drawHill(color: Color, top: Float, wave: Float, phase: Float) {
    val hill = Path().apply {
        moveTo(0f, size.height)
        for (i in 0..24) {
            val x = i / 24f
            lineTo(x * size.width, size.height * (top + wave * sin(x * 2 * PI.toFloat() + phase)))
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(hill, color)
}

private const val LEAF_PX = 128
private const val SHADES = 6

private fun sprite(paint: DrawScope.() -> Unit): ImageBitmap = ImageBitmap(LEAF_PX, LEAF_PX).also { image ->
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(LEAF_PX.toFloat(), LEAF_PX.toFloat()), paint)
    image.asAndroidBitmap().setHasMipMap(true) // keeps edges clean when leaves are drawn small
}

// A full tree has 370 leaves. Drawing them as small images lets the GPU batch them; paths were rebuilt every frame.
private val leafSprites by lazy {
    List(SHADES) { shade ->
        sprite {
            translate(0f, LEAF_PX / 2f) {
                scale(LEAF_PX.toFloat(), LEAF_PX.toFloat(), Offset.Zero) { drawPath(leafShape, lerp(Leaf, LeafLight, shade / (SHADES - 1f))) }
            }
        }
    }
}
private val flowerSprite by lazy { sprite { drawFlower(center, LEAF_PX * 0.47f) } }

/** Draws the tree. Working arrays are kept between frames so animation creates no garbage. */
private class PlantPainter {
    private val n = branches.size
    private val baseX = FloatArray(n); private val baseY = FloatArray(n)
    private val bendX = FloatArray(n); private val bendY = FloatArray(n)
    private val tipX = FloatArray(n); private val tipY = FloatArray(n)
    private val heading = FloatArray(n)
    private val path = Path()

    private fun along(a: Float, b: Float, c: Float, t: Float) = a * (1 - t) * (1 - t) + b * 2 * (1 - t) * t + c * t * t
    private fun x(i: Int, t: Float) = along(baseX[i], bendX[i], tipX[i], t)
    private fun y(i: Int, t: Float) = along(baseY[i], bendY[i], tipY[i], t)

    fun DrawScope.drawPlant(growth: Float, soil: Offset, u: Float, time: Float) {
        if (growth <= 0f) return
        val age = min(growth / 200f, 1f)
        val height = u * (0.13f + 0.35f * age.pow(0.55f)) * min(growth, 1f)
        val leafSize = u * (0.115f - 0.067f * age.pow(0.4f))
        val bark = lerp(Color(0xFF5DAE57), Color(0xFF80604A), min(growth / 50f, 1f))

        for (i in 0 until n) {
            val b = branches[i]
            if (growth <= b.birth && i > 0) continue
            // whole multiples of the loop keep the sway seamless when time wraps
            val sway = 0.022f * (b.depth + 1) * sin(2 * PI.toFloat() * (time * (2 + i % 2)) + i)
            val length = height * b.length * if (i == 0) 1f else 0.2f + 0.8f * min((growth - b.birth) / 30f, 1f)
            heading[i] = (if (i == 0) 0f else heading[b.parent]) + b.angle + sway
            baseX[i] = if (i == 0) soil.x else x(b.parent, b.at)
            baseY[i] = if (i == 0) soil.y else y(b.parent, b.at)
            val dx = sin(heading[i]); val dy = -cos(heading[i])
            val curve = length * if (i % 2 == 0) 0.1f else -0.1f
            tipX[i] = baseX[i] + dx * length; tipY[i] = baseY[i] + dy * length
            bendX[i] = baseX[i] + dx * length * 0.5f - dy * curve; bendY[i] = baseY[i] + dy * length * 0.5f + dx * curve
            path.rewind()
            path.moveTo(baseX[i], baseY[i])
            path.quadraticTo(bendX[i], bendY[i], tipX[i], tipY[i])
            val thin = when (b.depth) { 0 -> 1f; 1 -> 0.5f; else -> 0.28f }
            drawPath(path, bark, style = Stroke(u * (0.012f + 0.03f * age) * thin, cap = StrokeCap.Round))
        }

        for (i in 0 until n) {
            val b = branches[i]
            for (j in 0 until b.leaves) {
                val number = b.birth + j + 1 // this leaf arrived on the number-th logged day
                val open = (growth - (number - 1)).coerceIn(0f, 1f)
                if (open == 0f) break
                // The newest leaf sits at the tip; older ones settle back along the branch.
                val shown = min(b.leaves.toFloat(), growth - b.birth)
                val t = (0.25f + 0.75f * (j + 1) / shown.coerceAtLeast(j + 1f)).coerceAtMost(1f)
                val flower = number % 30 == 0
                val scale = leafSize * open * (if (flower) 1.32f else 1f) / LEAF_PX
                val turn = heading[i] * 180f / PI.toFloat() - 90f + (if (j % 2 == 0) 1 else -1) * (43f + 14.3f * (j % 3))
                withTransform({
                    translate(x(i, t), y(i, t))
                    rotate(turn, Offset.Zero)
                    scale(scale, scale, Offset.Zero)
                }) {
                    if (flower) drawImage(flowerSprite, Offset(-LEAF_PX / 2f, -LEAF_PX / 2f))
                    else drawImage(leafSprites[(number * 0.382f % 1f * SHADES).toInt()], Offset(0f, -LEAF_PX / 2f))
                }
            }
        }
    }
}

fun DrawScope.drawFlower(center: Offset, r: Float, petals: Int = 5, color: Color = Blossom, heart: Color = Marigold) {
    for (p in 0 until petals) {
        val a = 2 * PI.toFloat() * p / petals
        drawCircle(color, r * if (petals > 7) 0.36f else 0.46f, center + Offset(sin(a), -cos(a)) * (r * 0.58f))
    }
    drawCircle(heart, r * 0.36f, center)
}

private fun DrawScope.drawPot(foot: Offset, u: Float, happy: Boolean, night: Boolean, blinking: Boolean) {
    val w = u * 0.34f
    val h = u * 0.24f
    val top = foot.y - h
    drawOval(Color.Black.copy(alpha = 0.14f), Offset(foot.x - w * 0.52f, foot.y - h * 0.07f), Size(w * 1.04f, h * 0.17f))
    val body = Path().apply {
        moveTo(foot.x - w * 0.45f, top + h * 0.12f)
        cubicTo(foot.x - w * 0.47f, top + h * 0.75f, foot.x - w * 0.36f, foot.y, foot.x - w * 0.24f, foot.y)
        lineTo(foot.x + w * 0.24f, foot.y)
        cubicTo(foot.x + w * 0.36f, foot.y, foot.x + w * 0.47f, top + h * 0.75f, foot.x + w * 0.45f, top + h * 0.12f)
        close()
    }
    drawPath(body, Cobalt)
    drawRoundRect(
        Color(0xFF5B7BE6), Offset(foot.x - w * 0.52f, top), Size(w * 1.04f, h * 0.2f), CornerRadius(h * 0.1f),
    )
    drawOval(Color(0xFF4B3A35), Offset(foot.x - w * 0.42f, top + h * 0.02f), Size(w * 0.84f, h * 0.1f))

    val face = Color.White
    val line = Stroke(u * 0.009f, cap = StrokeCap.Round)
    val eyeY = top + h * 0.48f
    for (side in listOf(-1, 1)) {
        val x = foot.x + side * w * 0.17f
        val r = u * 0.017f
        val box = Offset(x - r, eyeY - r)
        when {
            happy -> drawArc(face, 180f, 180f, false, box, Size(r * 2, r * 2), style = line)
            night || blinking -> drawArc(face, 0f, 180f, false, box, Size(r * 2, r * 2), style = line)
            else -> drawCircle(face, r * 0.85f, Offset(x, eyeY))
        }
        drawCircle(Blossom.copy(alpha = 0.75f), u * 0.015f, Offset(foot.x + side * w * 0.28f, eyeY + h * 0.16f))
    }
    val smile = u * if (happy) 0.026f else 0.018f
    drawArc(face, 15f, 150f, false, Offset(foot.x - smile, eyeY + h * 0.03f), Size(smile * 2, smile * 1.5f), style = line)
}
