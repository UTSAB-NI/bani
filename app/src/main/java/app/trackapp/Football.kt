package app.trackapp

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val TAU = 2 * PI.toFloat()
val Night = Color(0xFF141C4A)
val Gold = Color(0xFFFFC83D)
private val Claret = Color(0xFFA5173D)
private val Royal = Color(0xFF24408E)
private val Navy = Color(0xFF1B2A6B)

private val stripes = Brush.linearGradient(
    0f to Claret, 0.5f to Claret, 0.5f to Royal, 1f to Royal, start = Offset(4f, 0f), end = Offset(24f, 0f), tileMode = TileMode.Repeated,
)

private enum class Face(val smile: Int, val grin: Int, val blink: Int, val skin: Color, val skinDark: Color, val up: Int = smile) {
    YOUNG(R.drawable.fb_young_smile, R.drawable.fb_young_grin, R.drawable.fb_young_sleepy, Color(0xFFEFBE9B), Color(0xFFD79B78), R.drawable.fb_young_up),
    CLEAN(R.drawable.fb_clean_smile, R.drawable.fb_clean_grin, R.drawable.fb_clean_sleepy, Color(0xFFEDB893), Color(0xFFD39470), R.drawable.fb_clean_up),
    MESSI(R.drawable.fb_messi_smile, R.drawable.fb_messi_grin, R.drawable.fb_messi_sleepy, Color(0xFFEDB893), Color(0xFFD39470), R.drawable.fb_messi_up),
    RAPHINHA(R.drawable.fb_raph_smile, R.drawable.fb_raph_grin, R.drawable.fb_raph_smile, Color(0xFFC48F69), Color(0xFFA06D4A)),
    YAMAL(R.drawable.fb_yamal_smile, R.drawable.fb_yamal_grin, R.drawable.fb_yamal_smile, Color(0xFFB97F56), Color(0xFF966040)),
}

/** One player, with images loaded. Without a [Face] the plain cartoon head is used. */
class Player private constructor(
    context: Context, face: Face?, val number: String, val fit: Float, pose: Pose, shoe: Color,
    top: Brush = stripes, shorts: Color = Navy, private val armband: Boolean = false, grin: Boolean = false,
) {
    val look = Look(
        top, shorts, shoe, sole = Color(0xFFFF7F6B), pose, grin = grin, cuff = if (top === stripes) Gold else Color.White,
        skin = face?.skin ?: Color(0xFFF2B78A), skinDark = face?.skinDark ?: Color(0xFFDD9668),
    )
    private val res = context.resources
    private val smile = face?.let { ImageBitmap.imageResource(res, it.smile) }
    private val happy = face?.let { ImageBitmap.imageResource(res, it.grin) }
    private val closed = face?.let { if (it.blink == it.smile) smile else ImageBitmap.imageResource(res, it.blink) }
    private val upward = face?.let { if (it.up == it.smile) smile else ImageBitmap.imageResource(res, it.up) }
    private val crest = if (number.isEmpty()) null else ImageBitmap.imageResource(res, R.drawable.fb_crest)
    private val ink = boldPaint(context, 22f)

    /** Feet stand at y 286 around x 100, like [drawPerson]. */
    fun DrawScope.draw(
        flex: Float = 0f, raise: Pair<Pose, Pose> = Pose.HIPS to Pose.HIPS, breath: Float = 0f,
        grin: Boolean = look.grin, blink: Boolean = false, kneel: Boolean = false, lookUp: Boolean = false,
        shadow: Boolean = true,
    ) {
        val image = if (blink) closed else if (lookUp) upward else if (grin) happy else smile
        drawPerson(
            look, fit, 0f, flex, breath, blink, raise, kneel, shadow,
            onChest = {
                // Closer to the middle when an arm hangs beside it.
                crest?.let { drawImage(it, dstOffset = IntOffset(if (look.pose == Pose.HANG) 100 else 108, 113), dstSize = IntSize(12, 12)) }
                drawContext.canvas.nativeCanvas.drawText(number, 100f, 153f, ink)
            },
            head = image?.let { { drawImage(it, dstOffset = IntOffset(-45, -60), dstSize = IntSize(90, 114)) } },
        )
        if (armband && flex < 0.05f) rotate(16f, Offset(59f, 126f)) { drawRect(Gold, Offset(50f, 121f + breath), Size(18f, 8f)) }
    }

    /** [draw] under the stadium lights: a bright edge from above, soft shading and a shadow from each side. */
    fun DrawScope.drawLit(
        flex: Float = 0f, raise: Pair<Pose, Pose> = Pose.HIPS to Pose.HIPS, breath: Float = 0f,
        grin: Boolean = look.grin, blink: Boolean = false, kneel: Boolean = false, lookUp: Boolean = false,
    ) {
        if (!kneel) for ((x, rx) in listOf(62f to 92f, 138f to 92f, 100f to 56f)) groundShadow(x, 289f, rx)
        lit { draw(flex, raise, breath, grin, blink, kneel, lookUp, shadow = false) }
    }

    companion object {
        /** The career, by stage from [stageIndex], with the numbers Messi wore at Barcelona: 14, 30, 19, 10. */
        fun atStage(context: Context, stage: Int): Player {
            val old = Color(0xFFC9B7A6)
            val white = Color(0xFFF2F6F8)
            return when (stage) {
                0 -> Player(context, Face.YOUNG, "", 0f, Pose.HANG, old, Brush.linearGradient(listOf(Color(0xFFC9D4DE), Color(0xFFC9D4DE))), Color(0xFF7C8FA0))
                1 -> Player(context, Face.YOUNG, "14", 0.1f, Pose.HANG, old)
                2 -> Player(context, Face.YOUNG, "14", 0.25f, Pose.HANG, white)
                3 -> Player(context, Face.YOUNG, "30", 0.42f, Pose.HANG, white)
                4 -> Player(context, Face.CLEAN, "19", 0.58f, Pose.HIPS, Gold)
                5 -> Player(context, Face.MESSI, "10", 0.68f, Pose.HIPS, Gold, armband = true)
                else -> Player(context, Face.MESSI, "10", 0.8f, Pose.HIPS, Gold, armband = true, grin = true)
            }
        }

        fun squad(context: Context, friend: Friend): Player {
            fun plain(color: Color) = Brush.linearGradient(listOf(color, color))
            return when (friend) {
                Friend.LADYBIRD -> Player(context, null, "", 0f, Pose.HANG, Color.White, plain(Color(0xFFFFB938)))
                Friend.BEE -> Player(context, null, "1", 0.5f, Pose.HANG, Color.White, plain(Color(0xFF3FA05A)), Color(0xFF17324D))
                Friend.BUTTERFLY -> Player(context, null, "4", 0.6f, Pose.HIPS, Color.White)
                Friend.BLUEBIRD -> raphinha(context)
                Friend.FIREFLIES -> yamal(context)
                Friend.GOLDEN -> atStage(context, 5)
            }
        }

        fun raphinha(context: Context) = Player(context, Face.RAPHINHA, "11", 0.6f, Pose.HANG, Gold)
        fun yamal(context: Context) = Player(context, Face.YAMAL, "19", 0.4f, Pose.HANG, Gold)
    }
}

/** The football names of the garden friends, for the same streaks. */
val Friend.squadName get() = when (this) {
    Friend.LADYBIRD -> "Ball kid"; Friend.BEE -> "Keeper"; Friend.BUTTERFLY -> "Defender"
    Friend.BLUEBIRD -> "Raphinha"; Friend.FIREFLIES -> "Yamal"; Friend.GOLDEN -> "Messi"
}

val Cup.art get() = when (this) {
    Cup.GAMPER, Cup.COPA -> R.drawable.fb_cup_cup
    Cup.SUPERCOPA, Cup.LIGA -> R.drawable.fb_cup_league
    Cup.CHAMPIONS -> R.drawable.fb_cup_ucl
    Cup.SUPER_CUP, Cup.CLUB_WORLD -> R.drawable.fb_cup_club
    Cup.WORLD -> R.drawable.fb_cup_world
    Cup.BALLON -> R.drawable.fb_cup_ballon
}

fun boldPaint(context: Context, size: Float, color: Color = Gold) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    typeface = context.resources.getFont(R.font.baloo2) ?: Typeface.DEFAULT_BOLD
    fontVariationSettings = "'wght' 800"
    textSize = size
    textAlign = android.graphics.Paint.Align.CENTER
    this.color = color.toArgb()
}

enum class Act { KNEE, EAR, CORNER, SKY, SHIRT, WINGERS, TROPHY }

/** One celebration, with [cup] in the hands. */
class Play(val act: Act, val cup: Cup? = null) {
    val long get() = act.ordinal >= Act.SKY.ordinal
}

private val nights = listOf(
    R.drawable.fb_ground_0, R.drawable.fb_ground_1, R.drawable.fb_ground_2, R.drawable.fb_ground_3,
    R.drawable.fb_ground_4, R.drawable.fb_ground_5, R.drawable.fb_ground_6,
)
private val days = listOf(
    R.drawable.fb_day_0, R.drawable.fb_day_1, R.drawable.fb_day_2, R.drawable.fb_day_3,
    R.drawable.fb_day_4, R.drawable.fb_day_5, R.drawable.fb_day_6,
)

/** A ring of seats in metres: [u] behind the front row, [y] above the grass. The pictures were rendered from these same numbers. */
private class Tier(val u0: Float, val u1: Float, val y0: Float, val y1: Float)

private val tiers = listOf(Tier(0f, 13f, 1.6f, 9.5f), Tier(11f, 25f, 13f, 23.5f), Tier(22f, 40f, 27.5f, 42f))
private const val FRONT = 135f
private const val CURVE = 0.022f
private const val ROW = 1.05f
private const val SEAT = 0.62f

/** Where the render's camera puts a point [x] metres from the middle, [y] up and [z] away, on the 360 by 500 board. */
private fun onScreen(x: Float, y: Float, z: Float) = Offset(180 + 1000 * x / z, 263 - 1000 * (y - 11.8f) / z)

private val shirts = listOf(Color(0xFFA8143F), Color(0xFF2453C4), Color(0xFF7D123C), Color(0xFF1B3F9E), Color(0xFFDDAE33), Color(0xFFCDD4E6))
private val skins = listOf(Color(0xFFF2B78A), Color(0xFFD9966A), Color(0xFF8E5A3C), Color(0xFFF6C9A0))

/** Fans of one colour who jump together. */
private class Fans(val jump: Int, val color: Color, val size: Float) { val at = ArrayList<Offset>() }

/** Fans in the rendered seats. [fill] is how full the stadium is. */
private fun crowd(stage: Int, fill: Float, night: Boolean): List<Fans> {
    if (stage < 3) return emptyList()
    val groups = LinkedHashMap<Triple<Int, Color, Int>, Fans>()
    val random = Random(7) // the same people every day; a longer streak only adds more
    fun add(jump: Int, color: Color, light: Int, size: Float, at: Offset) {
        val k = (if (night) 0.5f else 0.62f) + light * 0.17f
        groups.getOrPut(Triple(jump, color, light)) { Fans(jump, Color(color.red * k, color.green * k, color.blue * k), size) }.at.add(at)
    }
    tiers.take(if (stage == 3) 2 else 3).forEachIndexed { i, tier ->
        if (stage >= 5 && i == 1) return@forEachIndexed // the slogan is laid out in these seats
        val slope = (tier.y1 - tier.y0) / (tier.u1 - tier.u0)
        val covered = tiers.getOrNull(i + 1)?.takeIf { i < (if (stage == 3) 1 else 2) }?.u0 ?: tier.u1 // the next ring hangs over the back rows
        val rows = ((covered - tier.u0) / ROW).toInt()
        for (row in rows - 1 downTo (if (i == 0) 0 else 1)) for (seat in -62..61) {
            val here = random.nextFloat() < fill
            val shirt = shirts[(random.nextFloat().pow(1.7f) * shirts.size).toInt()]
            val skin = skins[random.nextInt(skins.size)]
            val jump = random.nextInt(2)
            val s = (seat + 0.5f - 0.5f * (row % 2)) * SEAT
            val x = sign(s) * (sqrt(1 + 0.0792f * abs(s)) - 1) / 0.0396f
            val aisle = ((s + 363.6f) / 7.2f).let { abs(it - floor(it) - 0.5f) } > 0.44f
            fun point(up: Float): Offset {
                val u = (row + up) * ROW
                return onScreen(x, tier.y0 + slope * u, FRONT + tier.u0 + u - CURVE * x * x)
            }
            val body = point(0.32f)
            val hidden = (stage == 6 && body.x in 130f..230f && body.y < 226) || (stage == 5 && body.x in 144f..216f && body.y > 124 && body.y < 200) ||
                (stage == 3 && i == 1 && abs(abs(body.x - 180) - 142) < 8)
            if (!here || aisle || hidden || body.x !in -4f..364f) continue
            val back = row * ROW / (tier.u1 - tier.u0)
            val light = if (back < 0.12f || (i < 2 && back > 0.72f)) 0 else if (back < 0.3f) 1 else 2
            add(jump, shirt, light, 3.9f, body)
            add(jump, skin, light, 2.5f, point(0.8f))
        }
    }
    return groups.values.sortedByDescending { it.size } // heads over shirts
}

fun stadium(stage: Int, night: Boolean): Int = (if (night) nights else days)[stage]

/** The painted ground covers the whole canvas and stands on its bottom edge. */
private fun DrawScope.onGround(paint: DrawScope.() -> Unit) {
    val scale = max(size.width / GYM_W, size.height / GYM_H)
    withTransform({ translate((size.width - GYM_W * scale) / 2, size.height - GYM_H * scale); scale(scale, scale, Offset.Zero) }, paint)
}

private fun DrawScope.board(image: ImageBitmap) = drawImage(image, dstSize = IntSize(GYM_W.toInt(), GYM_H.toInt()))

/** The player stands a little smaller than the 1:1 figure, on the centre circle. */
private fun DrawScope.onSpot(paint: DrawScope.() -> Unit) = withTransform({ translate(14.4f, 51.3f); scale(0.92f, 0.92f, Offset.Zero) }, paint)

private val beam = Brush.verticalGradient(listOf(Color(0x42DCE8FF), Color.Transparent), 30f, 470f)
private val beams = listOf(18f to 125f, 330f to 235f, 92f to 170f, 256f to 190f)

/**
 * Home of a football journey. [stage] is the career stage, [streak] fills the seats and [best] brings the squad.
 * [play] runs while [progress] is below 1. [asleep] shows the morning after winning that cup.
 * [titled] darkens the top for white text.
 */
@Composable
fun FootballScene(
    stage: Int, streak: Int, best: Int, sky: Sky, play: Play?, progress: () -> Float, asleep: Cup?,
    visible: () -> Boolean, modifier: Modifier, titled: Boolean = true,
) {
    val time = rememberLoop(12_000, visible, fast = { progress() < 1f })
    if (asleep != null) return Bedroom(asleep, { if (visible()) time.value else 0f }, titled, modifier)

    val context = LocalContext.current
    val ground = ImageBitmap.imageResource(stadium(stage, sky.night))
    val player = remember(stage) { Player.atStage(context, stage) }
    val squad = remember(best) { Friend.entries.filter { best >= it.days && it != Friend.GOLDEN }.map { Player.squad(context, it) } }
    val wingers = remember(play) { if (play?.act == Act.WINGERS) Player.raphinha(context) to Player.yamal(context) else null }
    val crowd = remember(stage, streak, sky.night) { crowd(stage, min(1f, 0.35f + streak / 45f), sky.night) }
    val cameras = remember(crowd) { crowd.flatMap { it.at }.filterIndexed { i, _ -> i % 23 == 0 } }
    val crest = ImageBitmap.imageResource(R.drawable.fb_crest)
    val shirt = ImageBitmap.imageResource(R.drawable.fb_shirt)
    val ball = ImageBitmap.imageResource(R.drawable.ball)
    val cup = play?.cup?.let { ImageBitmap.imageResource(it.art) }
    val shirtInk = remember { boldPaint(context, 40f) }

    Box(modifier.clipToBounds()) {
        // The stadium and its crowd are drawn once into textures; only their layers move.
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom), endY = size.height * 0.7f))
            if (stage < 3) drawSkyLights(sky) // the stands would cut the moon in half
            onGround { board(ground) }
            // The low sun at dawn and sunset warms everything.
            if (sky.lowSun) drawRect(Color(0xFFFFB98A), blendMode = BlendMode.Multiply, alpha = 0.45f)
        }
        for (jump in 0..1) Canvas(Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            val p = progress()
            if (p < 1f && play != null) translationY = -size.height * 0.007f * abs(sin(p * TAU * (if (play.long) 5 else 3) + jump * 1.6f)) * edge(p)
        }) {
            onGround { for (fans in crowd) if (fans.jump == jump) drawPoints(fans.at, PointMode.Points, fans.color, fans.size, StrokeCap.Round) }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val now = if (visible()) time.value else 0f
            val p = progress()
            val act = play?.takeIf { p < 1f }
            onGround {
                if (sky.night && stage >= 3) beams.forEachIndexed { i, (from, to) ->
                    if (stage == 3 && i > 1) return@forEachIndexed // only two towers so far
                    val aim = to + 26 * wave(now, 12f / (1 + i % 2)) * (if (i % 2 == 0) 1 else -1)
                    drawPath(Path().apply { moveTo(from - 5, 30f); lineTo(from + 5, 30f); lineTo(aim + 62, 470f); lineTo(aim - 62, 470f); close() }, beam)
                }
                if (cameras.isNotEmpty()) for (k in 0..(if (act != null) 5 else 1)) {
                    val tick = now * 30 + k * 0.37f
                    val glow = sin((tick - floor(tick)) * PI.toFloat()).pow(6)
                    val at = cameras[(floor(tick).toInt() * 31 + k * 17) % cameras.size]
                    drawCircle(Color.White, 5.5f, at, alpha = 0.25f * glow)
                    drawCircle(Color.White, 1.8f, at, alpha = glow)
                }
                if (stage == 6) fireworks(now)
                squad.forEachIndexed { i, mate ->
                    if (act?.act == Act.WINGERS && i >= 3) return@forEachIndexed // those two are dancing in front
                    // The squad watches from the far touchline, beside the goal.
                    val x = listOf(112f, 248f, 84f, 276f, 56f)[i]
                    withTransform({ translate(x - 26, 308f - if (act != null) 5 * abs(sin(p * TAU * 4 + i)) else 0f); scale(0.26f, 0.26f, Offset.Zero) }) {
                        with(mate) { draw(if (act != null) edge(p) else 0f, Pose.UP to Pose.UP, grin = act != null) }
                    }
                }
            }
            onGymBoard {
                onSpot {
                    if (act == null) {
                        drawBall(ball, Offset(256f, 468f), 15f)
                        translate(80f, 180f) { with(player) { drawLit(breath = wave(now, 4f), blink = now % 0.33f > 0.318f) } }
                    } else celebrate(act, p, player, wingers, ball, crest, shirt, cup, shirtInk)
                }
            }
        }
        if (titled) Canvas(Modifier.fillMaxSize()) { drawTitleShade(sky.night) }
    }
}

/** Keeps the white title readable over a bright roof or sky. */
fun DrawScope.drawTitleShade(night: Boolean) {
    val dark = if (night) Color(0xE0070C2C) else Color(0xB80E3A6B)
    drawRect(Brush.verticalGradient(0f to dark, 0.12f to dark.copy(alpha = dark.alpha * 0.55f), 0.24f to Color.Transparent))
}

/** 0 at both ends of a celebration, 1 in between. */
private fun edge(p: Float) = (min(p, 1 - p) * 7).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

private fun DrawScope.celebrate(
    play: Play, p: Float, player: Player, wingers: Pair<Player, Player>?,
    ball: ImageBitmap, crest: ImageBitmap, shirt: ImageBitmap, cup: ImageBitmap?, shirtInk: android.graphics.Paint,
) {
    val e = edge(p)
    val beat = p * TAU
    // The ball flies into the net first.
    val shot = (p * (if (play.long) 9 else 6)).coerceAtMost(1f)
    drawBall(ball, Offset(256f - 46f * shot, 468f - 138f * shot - 60f * sin(shot * PI.toFloat())), 15f - 6 * shot, turn = shot * 500)
    when (play.act) {
        Act.KNEE -> {
            val slide = 1 - (1 - (p * 2.2f).coerceAtMost(1f)).let { it * it * it }
            val x = 80 - 230f * (1 - slide)
            val up = ((p - 0.86f) / 0.14f).coerceIn(0f, 1f)
            for (i in 0..1) drawLine(Color.White, Offset(x - 40 - i * 14, 462f + i * 12), Offset(x + 40, 462f + i * 12), 4f, StrokeCap.Round, alpha = 0.6f * (1 - up) * (1 - slide * 0.6f))
            withTransform({ translate(x, 180f + 46 * (1 - up)); rotate(-8f * (1 - up), Offset(100f, 240f)) }) {
                with(player) { drawLit((p * 8).coerceAtMost(1f) * (1 - up), Pose.WIDE to Pose.WIDE, grin = true, kneel = up == 0f) }
            }
        }
        Act.EAR -> {
            for (i in 0..2) {
                val ring = (p * 4 + i / 3f) % 1f
                drawArc(Gold, 130f, 100f, false, Offset(118f - 34 * (1 - ring), 214f), Size(26f, 52f), e * ring, Stroke(4f, cap = StrokeCap.Round))
            }
            withTransform({ translate(80f, 180f); rotate(-5 * e * sin(beat * 2), Offset(100f, 286f)) }) { with(player) { drawLit(e, Pose.EAR to Pose.HIPS, grin = p > 0.5f) } }
        }
        Act.CORNER -> {
            drawFlag(Offset(278f, 470f), sin(beat * 4), e, crest)
            withTransform({ translate(66f + 14 * (1 - e), 186f - 8 * abs(sin(beat * 3)) * e); rotate(9 * e * sin(beat * 3), Offset(100f, 286f)) }) {
                with(player) { drawLit(e, Pose.WIDE to Pose.WIDE, grin = true) }
            }
        }
        Act.SKY -> {
            val size = 1 - 0.14f * e // room for the hand below the speech bubble
            withTransform({ scale(size, size, Offset(180f, 466f)); translate(80f, 180f) }) { with(player) { drawLit(e, Pose.POINT to Pose.POINT, breath = sin(beat * 2), lookUp = p in 0.1f..0.85f) } }
            for (i in 0 until 16) {
                val rise = (p * 1.7f - i * 0.045f).coerceIn(0f, 1f)
                drawStar(Offset((if (i % 2 == 0) 262f else 98f) + 26 * sin(rise * 5 + i * 2.1f), 250f - 130 * rise), 13f * sin(rise * PI.toFloat()))
            }
            confetti(p, 18)
        }
        Act.SHIRT, Act.TROPHY -> {
            confetti(p, 46)
            val size = 1 - 0.2f * e
            withTransform({ scale(size, size, Offset(180f, 466f)); translate(80f, 180f - 6 * abs(sin(beat * 4)) * e) }) { with(player) { drawLit(e, Pose.UP to Pose.UP, grin = true) } }
            withTransform({ translate(180f, 226f - 6 * abs(sin(beat * 4)) + 60 * (1 - e)); rotate(3 * sin(beat * 3), Offset.Zero); scale(e, e, Offset.Zero) }) {
                if (play.act == Act.SHIRT) {
                    drawImage(shirt, dstOffset = IntOffset(-60, -55), dstSize = IntSize(120, 110))
                    drawContext.canvas.nativeCanvas.drawText("10", 0f, 32f, shirtInk)
                } else cup?.let {
                    for (i in 0 until 12) rotate(i * 30f + p * 90, Offset.Zero) { drawLine(Gold, Offset(0f, -50f), Offset(0f, -64f), 4f, StrokeCap.Round, alpha = 0.7f) }
                    drawImage(it, dstOffset = IntOffset(-42, -46), dstSize = IntSize(84, 92))
                }
            }
        }
        Act.WINGERS -> {
            // Our player steps back and cheers while the two dance: mirrored steps, a bump, then a point at each other.
            val back = 1 - 0.55f * e
            withTransform({ translate(0f, -84 * e); scale(back, back, Offset(180f, 466f)); translate(80f, 180f) }) { with(player) { drawLit(e, Pose.UP to Pose.UP, grin = true) } }
            confetti(p, 34)
            val (left, right) = wingers ?: return
            val bump = p in 0.42f..0.62f
            val step = if (bump) 0f else sin(beat * 6)
            val near = if (bump) 16 * abs(sin((p - 0.42f) / 0.2f * TAU)) else 0f
            val hop = 9 * abs(sin(beat * 6))
            // Arms rest at zero each time the move changes, so nothing jumps.
            val arms = e * abs(sin(p * PI.toFloat() * 6)).let { min(1f, it * 1.6f) }
            val outer = if ((p * 6).toInt() % 2 == 0) Pose.WIDE else Pose.UP
            val inner = if (p > 0.62f) Pose.WIDE else Pose.FLEX
            for ((mate, side) in listOf(left to -1f, right to 1f)) {
                val x = 80 + side * (76 - near + 220 * (1 - e))
                withTransform({ translate(x, 178f - hop * e); rotate(side * 8 * step, Offset(100f, 286f)) }) {
                    with(mate) { drawLit(arms, if (side < 0) outer to inner else inner to outer, grin = true) }
                }
            }
            if (bump) for (i in 0..4) drawStar(Offset(180f + 26 * cos(i * 1.26f), 300f + 26 * sin(i * 1.26f)), 9f * near / 16)
        }
    }
}

private val sunbeam = Path().apply { moveTo(238f, 160f); lineTo(330f, 160f); lineTo(212f, 500f); lineTo(20f, 500f); close() }
private val sunlight = Brush.linearGradient(listOf(Color(0x33FFE9B0), Color.Transparent), Offset(290f, 160f), Offset(150f, 470f))

/** The morning after a cup: still in bed, holding it. */
@Composable
private fun Bedroom(cup: Cup, time: () -> Float, titled: Boolean, modifier: Modifier) {
    val bed = ImageBitmap.imageResource(R.drawable.fb_bed)
    val trophy = ImageBitmap.imageResource(cup.art)
    val context = LocalContext.current
    val ink = remember { boldPaint(context, 26f, Color.White) }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            onGround { board(bed) }
            if (titled) drawTitleShade(night = false)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            val now = time()
            onGround {
                // Morning light through the window, slowly breathing.
                drawPath(sunbeam, sunlight, alpha = 0.75f + 0.25f * wave(now, 6f))
                groundShadow(196f, 388f, 46f)
                rotate(2f * wave(now, 4f), Offset(190f, 390f)) {
                    withTransform({ translate(192f, 338f); rotate(12f, Offset.Zero) }) { drawImage(trophy, dstOffset = IntOffset(-50, -55), dstSize = IntSize(100, 110)) }
                }
                drawLine(Color(0xFF8E5B40), Offset(131f, 392f), Offset(191f, 375f), 20f, StrokeCap.Round, alpha = 0.45f)
                drawLine(Color(0xFFEDB893), Offset(131f, 389f), Offset(191f, 372f), 19f, StrokeCap.Round)
                drawLine(Color(0xFFFFDDBE), Offset(134f, 384f), Offset(190f, 368f), 5f, StrokeCap.Round, alpha = 0.7f)
                for (i in 0..2) {
                    val rise = (now * 4 + i / 3f) % 1f
                    ink.alpha = (255 * sin(rise * PI.toFloat())).toInt()
                    ink.textSize = 16 + 14 * rise
                    drawContext.canvas.nativeCanvas.drawText("z", 112f + 40 * rise, 318f - 70 * rise, ink)
                }
            }
        }
    }
}

private val ballShade = Brush.radialGradient(0.3f to Color.Transparent, 0.72f to Color(0x59101A44), 1f to Color(0xB30A1236), center = Offset(-0.35f, -0.45f), radius = 1.55f)
private val ballShine = Brush.radialGradient(0f to Color.White, 0.4f to Color(0x66FFFFFF), 1f to Color.Transparent, center = Offset(-0.4f, -0.5f), radius = 0.42f)

private fun DrawScope.drawBall(image: ImageBitmap, at: Offset, r: Float, turn: Float = 0f) {
    groundShadow(at.x, at.y + r * 0.92f, r * 1.5f, 0.2f)
    withTransform({ translate(at.x, at.y); scale(r, r, Offset.Zero) }) {
        withTransform({ rotate(turn, Offset.Zero); scale(1f / 80, 1f / 80, Offset.Zero) }) { drawImage(image, dstOffset = IntOffset(-80, -80), dstSize = IntSize(160, 160), filterQuality = FilterQuality.Medium) }
        // The skin turns; the light stays above.
        drawCircle(ballShade, 1f, Offset.Zero)
        drawCircle(ballShine, 1f, Offset.Zero)
    }
}

private fun DrawScope.drawStar(at: Offset, r: Float) {
    if (r <= 0f) return
    drawPath(Path().apply {
        moveTo(at.x, at.y - r)
        quadraticTo(at.x, at.y, at.x + r, at.y); quadraticTo(at.x, at.y, at.x, at.y + r)
        quadraticTo(at.x, at.y, at.x - r, at.y); quadraticTo(at.x, at.y, at.x, at.y - r)
    }, Gold)
}

private fun DrawScope.drawFlag(foot: Offset, wind: Float, show: Float, crest: ImageBitmap) = translate(0f, 200 * (1 - show)) {
    val top = foot - Offset(0f, 178f)
    drawLine(Color.White, foot, top, 6f, StrokeCap.Round)
    drawPath(Path().apply {
        moveTo(top.x, top.y)
        relativeCubicTo(16f, -9f + 5 * wind, 30f, 9f + 5 * wind, 46f, 4 * wind)
        relativeLineTo(0f, 32f)
        relativeCubicTo(-16f, 9f - 5 * wind, -30f, -9f - 5 * wind, -46f, -4 * wind)
        close()
    }, Gold)
    drawImage(crest, dstOffset = IntOffset((top.x + 13).toInt(), (top.y + 6 + 2 * wind).toInt()), dstSize = IntSize(20, 20))
}

private val paper = listOf(Gold, Claret, Color(0xFF5478EA), Color.White)

private fun DrawScope.confetti(p: Float, count: Int) {
    for (i in 0 until count) {
        val fall = p * 1.5f - (i * 0.618f) % 1f * 0.5f
        if (fall !in 0f..1f) continue
        val at = Offset(392 * ((i * 0.367f) % 1f) - 16 + 12 * sin(fall * 9 + i), 120 + 370 * fall)
        rotate(fall * 700 + i * 40, at) { drawRoundRect(paper[i % 4], at - Offset(3.5f, 5.5f), Size(7f, 11f), androidx.compose.ui.geometry.CornerRadius(2f), alpha = ((1 - fall) * 5).coerceAtMost(1f)) }
    }
}

private fun DrawScope.fireworks(time: Float) {
    for (i in 0..2) {
        val t = (time * 4 + i / 3f) % 1f
        val at = Offset(listOf(52f, 180f, 312f)[i], listOf(122f, 78f, 112f)[i])
        for (k in 0 until 12) {
            val way = Offset(cos(k * TAU / 12), sin(k * TAU / 12))
            drawLine(listOf(Gold, Color(0xFFFF7F9B), Color(0xFF7FA2FF))[i], at + way * (8 + 20 * t), at + way * (12 + 30 * t), 3f, StrokeCap.Round, alpha = 1 - t)
        }
    }
}

/** Head and shoulders, for a round or square tile. */
fun DrawScope.drawBust(player: Player, lit: Boolean = false) {
    val s = size.width / 104
    withTransform({ translate(size.width / 2 - 100 * s, size.height / 2 - 66 * s); scale(s, s, Offset.Zero) }) { with(player) { if (lit) drawLit() else draw() } }
}
