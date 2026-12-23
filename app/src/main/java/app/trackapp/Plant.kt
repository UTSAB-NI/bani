package app.trackapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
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
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

class Sky(val top: Color, val bottom: Color, val text: Color, val night: Boolean) {
    /** Dawn and sunset, when the sun warms everything it touches. */
    val lowSun get() = !night && bottom.red > bottom.blue + 0.08f
}

fun skyAt(hour: Int): Sky = when (hour) {
    in 5..7 -> Sky(Color(0xFF9CCBEA), Color(0xFFFFE0C2), Ink, false)
    in 8..16 -> Sky(Color(0xFF86CFEA), Color(0xFFDDF4F2), Ink, false)
    in 17..18 -> Sky(Color(0xFFB9B5EC), Color(0xFFFFCBA8), Ink, false)
    else -> Sky(Color(0xFF14274A), Color(0xFF3C5C8F), Color.White, true)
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
    val time = rememberLoop(12_000, visible)
    val painter = remember { PlantPainter() }
    val land = ImageBitmap.imageResource(if (sky.night) R.drawable.garden_night else R.drawable.garden_day)
    val pot = ImageBitmap.imageResource(R.drawable.pot)
    val cloud = ImageBitmap.imageResource(R.drawable.cloud)
    // The rendered garden is 360 x 640, and its stone stands at y 450.
    fun DrawScope.onLand(paint: DrawScope.() -> Unit) {
        val scale = maxOf(size.width / 360f, size.height * ground / 450f, size.height * (1 - ground) / 190f)
        withTransform({ translate((size.width - 360 * scale) / 2, size.height * ground - 450 * scale); scale(scale, scale, Offset.Zero) }, paint)
    }
    Box(modifier.clipToBounds()) {
        // Sky, clouds and land never change, so each is drawn once into its own texture.
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom), endY = size.height * ground))
            drawSkyLights(sky)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            translationX = size.width * 0.03f * wave(if (visible()) time.value else 0f, 12f)
        }) {
            for ((x, y, w) in clouds) drawImage(
                cloud, dstOffset = IntOffset((size.width * (x - w / 2)).toInt(), (size.height * ground * y).toInt()),
                dstSize = IntSize((size.width * w).toInt(), (size.width * w * 350 / 720).toInt()),
                alpha = if (sky.night) 0.16f else 0.92f, filterQuality = FilterQuality.Medium,
            )
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            onLand { drawImage(land, dstSize = IntSize(360, 640), colorFilter = if (sky.lowSun) dusk else null, filterQuality = FilterQuality.Medium) }
            val u = min(size.width, size.height * 0.62f)
            groundShadow(size.width / 2, size.height * ground, u * 0.3f, 0.16f)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val now = if (visible()) time.value else 0f
            val u = min(size.width, size.height * 0.62f)
            val foot = Offset(size.width / 2, size.height * ground - u * hop())
            drawPot(pot, foot, u, happy, sky.night, blinking = now % 0.33f > 0.318f)
            with(painter) { drawPlant(growth(), foot - Offset(0f, u * 0.235f), u, now) }
        }
    }
}

/** Middle, top (both as parts of the sky) and width. */
private val clouds = listOf(Triple(0.19f, 0.24f, 0.3f), Triple(0.6f, 0.08f, 0.26f), Triple(0.85f, 0.31f, 0.24f))
private val dusk = ColorFilter.tint(Color(0xFFFFD3B0), BlendMode.Modulate)

/** The plant alone, large enough for a small round picture. */
fun DrawScope.drawPotPlant(pot: ImageBitmap, growth: Float, sky: Sky, happy: Boolean) {
    val u = size.width * 1.1f
    val foot = Offset(size.width / 2, size.height * 0.94f)
    groundShadow(foot.x, foot.y, u * 0.3f, 0.16f)
    drawPot(pot, foot, u, happy, sky.night, blinking = false)
    with(PlantPainter()) { drawPlant(growth, foot - Offset(0f, u * 0.235f), u, 0f) }
}

fun DrawScope.drawSkyLights(sky: Sky) {
    val center = Offset(size.width * 0.82f, size.height * 0.25f)
    val r = size.width * 0.07f
    fun glow(color: Color, reach: Float) = drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, r * reach), r * reach, center)
    if (sky.night) {
        for (i in 1..36) {
            val at = Offset(size.width * ((i * 0.618f) % 1f), size.height * 0.55f * ((i * 0.367f) % 1f))
            drawCircle(Color.White.copy(alpha = 0.35f + 0.4f * ((i * 0.27f) % 1f)), 1.5f + i % 3, at)
        }
        glow(Color(0x73BFD4FF), 4f)
        drawCircle(Brush.linearGradient(listOf(Color(0xFFFFFBEA), Color(0xFFE3D9B4)), center - Offset(r, r), center + Offset(r, r)), r, center)
        for ((x, y, k) in listOf(Triple(-0.3f, -0.2f, 0.22f), Triple(0.25f, 0.3f, 0.28f), Triple(0.35f, -0.35f, 0.14f)))
            drawCircle(Color(0x33806F4A), r * k, center + Offset(x * r, y * r))
    } else {
        glow(Color(0xB3FFF1BF), 4.5f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFBE3), Color(0xFFFFD766)), center - Offset(r * 0.3f, r * 0.3f), r * 1.5f), r, center)
    }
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
                scale(LEAF_PX.toFloat(), LEAF_PX.toFloat(), Offset.Zero) { 
                    val color = lerp(Leaf, LeafLight, shade / (SHADES - 1f))
                    // Light on the upper half, a crease along the middle.
                    drawPath(leafShape, Brush.verticalGradient(listOf(lerp(color, Color.White, 0.28f), color, lerp(color, Color(0xFF0E3B2C), 0.42f)), -0.36f, 0.36f))
                    drawLine(lerp(color, Color(0xFF0E3B2C), 0.35f), Offset(0.06f, 0f), Offset(0.9f, 0f), 0.028f, StrokeCap.Round)
                }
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
        val dark = lerp(bark, Color(0xFF20140F), 0.32f)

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
            val width = u * (0.012f + 0.03f * age) * thin
            drawPath(path, dark, style = Stroke(width, cap = StrokeCap.Round))
            // A narrower, lighter stroke towards the sun makes the wood round.
            if (b.depth < 2) translate(width * 0.14f, 0f) { drawPath(path, bark, style = Stroke(width * 0.58f, cap = StrokeCap.Round)) }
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

private val moonlit = ColorFilter.tint(Color(0xFFA9B8E0), BlendMode.Modulate)

private fun DrawScope.drawPot(image: ImageBitmap, foot: Offset, u: Float, happy: Boolean, night: Boolean, blinking: Boolean) {
    val w = u * 0.34f
    val h = u * 0.24f
    val top = foot.y - h
    drawImage(
        image, dstOffset = IntOffset((foot.x - u * 0.275f).toInt(), (foot.y - u * 0.33f).toInt()), dstSize = IntSize((u * 0.55f).toInt(), (u * 0.374f).toInt()),
        colorFilter = if (night) moonlit else null, filterQuality = FilterQuality.Medium,
    )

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
