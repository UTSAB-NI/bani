package app.trackapp

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val Skin = Color(0xFFF2B78A)
private val SkinDark = Color(0xFFDD9668)
private val Hair = Color(0xFF3A2A3F)
private val Coral = Color(0xFFFF7F6B)
private val Steel = Color(0xFF8FA3B3)
private val Red = Color(0xFFE5533D)
private val Shade = Color(0xFF0B2436)
private val Medal = Color(0xFFFFD66B)

/** The gym art is laid out on a 360 by 500 board; its floor always touches the bottom edge. */
const val GYM_W = 360f
const val GYM_H = 500f

enum class Pose { HANG, HIPS, CURL, FLEX, UP, POINT, EAR, WIDE }

/** What a character looks like at rest. */
class Look(
    val top: Brush, val shorts: Color, val shoe: Color, val sole: Color, val pose: Pose,
    val band: Color? = null, val medal: Boolean = false, val sleepy: Boolean = false, val grin: Boolean = false,
    val skin: Color = Skin, val skinDark: Color = SkinDark,
    /** Colour of the sleeve edge; null means no sleeves. */
    val cuff: Color? = null,
)

/** The gym's outfit at one level, with [unlocks] on top. */
fun gymLook(level: Level, unlocks: Set<Unlock>): Look {
    val gold = Unlock.GOLD in unlocks
    val shoes = Unlock.SHOES in unlocks
    val sleepy = level == Level.STARTER
    return Look(
        top = SolidColor(when {
            gold -> Marigold
            sleepy -> Color(0xFF9FB4C2)
            level <= Level.STEADY -> Cobalt
            level == Level.STRONG -> Color(0xFF2FA38C)
            level == Level.ATHLETE -> Red
            else -> Color(0xFF7A5CD6)
        }),
        shorts = if (sleepy && !gold) Color(0xFF6C8494) else Ink,
        shoe = if (shoes) Color(0xFFF2F6F8) else Color(0xFFC9B7A6),
        sole = if (gold) Marigold else if (shoes) Coral else Color(0xFF9C8878),
        pose = when (level) { Level.STRONG -> Pose.CURL; Level.ATHLETE, Level.LEGEND -> Pose.HIPS; else -> Pose.HANG },
        band = when { level < Level.STEADY -> null; level == Level.ATHLETE && !gold -> Red; else -> Marigold },
        medal = level == Level.LEGEND, sleepy = sleepy, grin = level >= Level.ATHLETE,
    )
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

private class Joint(val x: Float, val y: Float, val r: Float)

private fun mix(a: Joint, b: Joint, t: Float) = Joint(mix(a.x, b.x, t), mix(a.y, b.y, t), mix(a.r, b.r, t))

/** A limb that tapers smoothly from joint to joint. */
private fun DrawScope.limb(color: Color, vararg joints: Joint) = limb(SolidColor(color), *joints)

private fun DrawScope.limb(brush: Brush, vararg joints: Joint) {
    for (i in 0 until joints.size - 1) {
        val a = joints[i]
        val b = joints[i + 1]
        val turn = atan2(b.y - a.y, b.x - a.x)
        val lean = acos(((a.r - b.r) / hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1f)).coerceIn(-1f, 1f))
        drawPath(Path().apply {
            moveTo(a.x + a.r * cos(turn + lean), a.y + a.r * sin(turn + lean))
            lineTo(b.x + b.r * cos(turn + lean), b.y + b.r * sin(turn + lean))
            lineTo(b.x + b.r * cos(turn - lean), b.y + b.r * sin(turn - lean))
            lineTo(a.x + a.r * cos(turn - lean), a.y + a.r * sin(turn - lean))
            close()
        }, brush)
    }
    joints.forEach { drawCircle(brush, it.r, Offset(it.x, it.y)) }
}

private fun line(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.oval(color: Color, x: Float, y: Float, rx: Float, ry: Float, alpha: Float = 1f) =
    drawOval(color, Offset(x - rx, y - ry), Size(rx * 2, ry * 2), alpha)

private fun DrawScope.block(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

fun DrawScope.drawBell(at: Offset, size: Float = 1f, turn: Float = 0f, color: Color = Ink, bar: Color = Steel) =
    withTransform({ translate(at.x, at.y); rotate(turn, Offset.Zero); scale(size, size, Offset.Zero) }) {
        block(bar, -16f, -2.5f, 32f, 5f, 2f)
        for (x in listOf(-20f, 12f)) block(color, x, -10f, 8f, 20f, 3f)
        for (x in listOf(-24f, 19f)) block(color, x, -6.5f, 5f, 13f, 2f)
    }

/**
 * The gym's character. Feet stand at y 286 around x 100, on the same units as [GYM_W].
 * [flex] moves both arms from the resting pose to [raise] (left, right), 0 to 1. [breath] is -1 to 1.
 * [onChest] draws on the shirt, moved with the shoulders. [head] replaces the usual one, centred on the origin.
 */
fun DrawScope.drawPerson(
    look: Look, fit: Float, size: Float, flex: Float = 0f, breath: Float = 0f, blink: Boolean = false,
    raise: Pair<Pose, Pose> = Pose.FLEX to Pose.FLEX, kneel: Boolean = false, shadow: Boolean = true,
    onChest: (DrawScope.() -> Unit)? = null, head: (DrawScope.() -> Unit)? = null,
) {
    val x = 100f
    val slouch = (1 - fit) * (1 - fit) * 7
    val chest = mix(27f, 39f, fit) + size * 6
    val waist = mix(23f, 22.5f, fit) + size * 17
    val upper = mix(8f, 13f, fit) + size * 3
    val fore = mix(6.8f, 9.2f, fit) + size * 2
    val thigh = mix(11.5f, 14f, fit) + size * 5
    val calf = mix(8.5f, 11f, fit) + size * 2.5f
    val stance = mix(11f, 14f, fit) + size * 6
    val hip = stance + thigh + 1
    val y = 104f + slouch + breath * 0.9f // shoulder line

    if (kneel) drawKneeling(look, x, thigh)
    else {
        if (shadow) oval(Shade, x, 288f, 46 + size * 12, 6f, 0.18f)
        for (s in listOf(-1f, 1f)) {
            limb(look.skin, Joint(x + s * stance, 186f, thigh), Joint(x + s * (stance + 2), 228f, calf + 1.5f), Joint(x + s * (stance + 3), 270f, calf - 2))
            withTransform({ translate(x + s * (stance + 3), 0f); scale(s, 1f, Offset.Zero) }) {
                drawPath(Path().apply {
                    moveTo(-calf - 1, 286f)
                    relativeLineTo(0f, -7f)
                    relativeQuadraticTo(0f, -9f, 9f, -9f)
                    relativeLineTo(calf * 1.1f, 0f)
                    relativeQuadraticTo(calf, 2f, calf, 12f)
                    relativeLineTo(0f, 4f)
                    close()
                }, look.shoe)
                block(look.sole, -calf - 2, 283f, 2 * calf + 5, 4.5f, 2f)
            }
            limb(look.shorts, Joint(x + s * stance, 182f, thigh + 1), Joint(x + s * (stance + 1.5f), 212f, calf + 5))
        }
        block(look.shorts, x - hip, 164f, 2 * hip, 22f, 9f)
    }

    fun arm(s: Float) {
        val pose = if (look.pose == Pose.CURL && s < 0) Pose.HANG else look.pose
        val shoulder = Joint(x + s * (chest - upper * 0.55f), y + 8, upper + 1)
        fun reach(to: Pose) = when (to) {
            Pose.HANG -> Joint(x + s * (chest + 4 + size * 10), y + 38, upper * 0.82f) to Joint(x + s * (chest + 4 + size * 13), y + 68, fore * 0.78f)
            Pose.HIPS -> Joint(x + s * (max(chest, hip) + 23), y + 34, upper * 0.85f) to Joint(x + s * (hip + 4), y + 58, fore * 0.8f)
            Pose.CURL -> Joint(x + s * (chest + 6), y + 38, upper * 0.85f) to Joint(x + s * (chest + 22), y + 12 - breath * 3, fore * 0.82f)
            Pose.FLEX -> Joint(x + s * (chest + 27), y + 3, upper * 0.95f) to Joint(x + s * (chest + 20), y - 31, fore * 0.85f)
            Pose.UP -> Joint(x + s * (chest + 13), y - 24, upper * 0.9f) to Joint(x + s * (chest + 3), y - 66, fore * 0.8f)
            Pose.POINT -> Joint(x + s * (chest + 25), y - 10, upper * 0.9f) to Joint(x + s * (chest + 31), y - 52, fore * 0.8f)
            Pose.EAR -> Joint(x + s * (chest + 24), y - 2, upper * 0.9f) to Joint(x + s * 36, y - 42, fore * 0.82f)
            Pose.WIDE -> Joint(x + s * (chest + 26), y + 6, upper * 0.9f) to Joint(x + s * (chest + 56), y - 8, fore * 0.8f)
        }
        val (elbow, hand) = reach(pose)
        val target = if (s < 0) raise.first else raise.second
        val (elbowUp, handUp) = reach(target)
        val e = mix(elbow, elbowUp, flex)
        val h = mix(hand, handUp, flex)
        limb(look.skin, shoulder, e, h)
        look.cuff?.let { drawSleeve(look.top, it, shoulder, e) }
        if (flex > 0.6f && target == Pose.FLEX && look.cuff == null) {
            val mx = (shoulder.x + e.x) / 2 + s * 3
            val my = (shoulder.y + e.y) / 2 - 4
            oval(look.skin, mx, my, upper * 1.15f, upper * 0.95f)
            drawPath(Path().apply {
                moveTo(mx - upper * 0.7f * s, my + upper * 0.65f)
                relativeQuadraticTo(upper * 0.7f * s, upper * 0.5f, upper * 1.4f * s, 0f)
            }, look.skinDark, style = line(2f))
        }
        drawCircle(look.skin, fore * 1.02f, Offset(h.x, h.y))
        if (target == Pose.POINT && flex > 0.5f) { // the index finger, up
            val tip = Offset(h.x + s, h.y - 6 - 40 * (flex - 0.5f))
            drawLine(look.skinDark, Offset(h.x, h.y - 3), tip, 9f, StrokeCap.Round) // an edge, so it stands out from the crowd
            drawLine(look.skin, Offset(h.x, h.y - 3), tip, 6.4f, StrokeCap.Round)
            for (k in 0..1) drawLine(look.skinDark, Offset(h.x - 3 + k * 4, h.y + 1), Offset(h.x - 3 + k * 4, h.y + 5), 1.2f, StrokeCap.Round)
        }
        if (pose == Pose.CURL && flex < 0.3f) {
            drawBell(Offset(h.x + s, h.y - 2), 0.95f)
            block(look.skin, h.x - 6, h.y - 7, 12f, 10f, 5f)
        }
    }
    val behind = flex > 0.3f || look.pose == Pose.HIPS
    for (s in listOf(-1f, 1f)) if (behind) arm(s)

    val neck = mix(8.5f, 12f, fit) + size * 2.5f
    block(look.skinDark, x - neck, y - 24, 2 * neck, 26f, 6f)
    drawPath(Path().apply {
        moveTo(x - neck - 1, y - 5)
        cubicTo(x - chest * 0.7f, y - 3, x - chest, y - 3, x - chest, y + 12)
        cubicTo(x - chest + 1, y + 30, x - waist, y + 34, x - waist, y + 48)
        cubicTo(x - waist, y + 58, x - hip, y + 60, x - hip - 0.5f, 173f)
        lineTo(x + hip + 0.5f, 173f)
        cubicTo(x + hip, y + 60, x + waist, y + 58, x + waist, y + 48)
        cubicTo(x + waist, y + 34, x + chest - 1, y + 30, x + chest, y + 12)
        cubicTo(x + chest, y - 3, x + chest * 0.7f, y - 3, x + neck + 1, y - 5)
        quadraticTo(x, y + 9, x - neck - 1, y - 5)
        close()
    }, look.top)
    if (size > 0.25f) {
        val by = y + 49
        val fade = ((size - 0.25f) * 5).coerceAtMost(1f)
        drawOval(look.top, Offset(x - waist - 1, by - 17 - size * 13), Size(2 * waist + 2, 34 + size * 26))
        drawPath(Path().apply {
            moveTo(x - waist * 0.62f, by + 11 + size * 9)
            quadraticTo(x, by + 17 + size * 15, x + waist * 0.62f, by + 11 + size * 9)
        }, Shade, 0.16f * fade, line(2.6f))
    }
    if (fit > 0.35f) {
        val k = (fit - 0.35f) / 0.65f
        drawPath(Path().apply {
            for (s in listOf(-1f, 1f)) { moveTo(x + s * chest * 0.62f, y + 20); quadraticTo(x + s * chest * 0.3f, y + 20 + 9 * k, x + s * 2, y + 22) }
        }, Shade, 0.12f + 0.14f * k, line(2.6f))
    }
    if (look.medal) {
        drawPath(Path().apply { moveTo(x - 13, y - 3); lineTo(x, y + 22); lineTo(x + 13, y - 3) }, Red, style = Stroke(4f))
        drawCircle(Medal, 8.5f, Offset(x, y + 27))
        drawCircle(Color(0xFFC98A12), 8.5f, Offset(x, y + 27), style = Stroke(2f))
    }
    onChest?.let { translate(0f, y - 104f, it) }
    for (s in listOf(-1f, 1f)) if (!behind) arm(s)

    val hx = x + slouch * 0.5f
    val hy = y - 46 + slouch * 0.7f
    if (head != null) withTransform({ translate(hx, hy + 2); rotate(slouch * 0.9f, Offset.Zero) }, head)
    else rotate(slouch * 0.9f, Offset(hx, hy + 20)) { drawHead(look, hx, hy, max(size, 0f), happy = flex > 0.3f, blink) }
}

private fun DrawScope.drawSleeve(top: Brush, cuff: Color, shoulder: Joint, elbow: Joint) {
    val end = mix(shoulder, elbow, 0.62f)
    limb(top, Joint(shoulder.x, shoulder.y, shoulder.r + 1.2f), Joint(end.x, end.y, elbow.r + 2.6f))
    val length = hypot(elbow.x - shoulder.x, elbow.y - shoulder.y).coerceAtLeast(1f)
    val ux = (elbow.x - shoulder.x) / length
    val uy = (elbow.y - shoulder.y) / length
    val r = elbow.r + 3
    val cx = end.x + ux * r * 0.45f
    val cy = end.y + uy * r * 0.45f
    drawPath(Path().apply {
        moveTo(cx - uy * r, cy + ux * r); quadraticTo(cx + ux * r * 0.7f, cy + uy * r * 0.7f, cx + uy * r, cy - ux * r)
    }, cuff, style = line(3.6f))
}

/** Legs folded under the body, for a knee slide. The knees touch the ground at y 238. */
private fun DrawScope.drawKneeling(look: Look, x: Float, thigh: Float) {
    oval(Shade, x - 14, 240f, 62f, 6f, 0.18f)
    for ((s, back) in listOf(-1f to -46f, 1f to -30f)) {
        drawPath(Path().apply { moveTo(x + s * 15, 200f); quadraticTo(x + s * 24, 230f, x + s * 15 + back, 228f) }, look.skin, style = line(thigh * 1.7f))
        oval(look.shoe, x + s * 15 + back - 8, 230f, 14f, 9f)
        limb(look.shorts, Joint(x + s * 14, 182f, thigh + 1), Joint(x + s * 17, 206f, thigh + 1))
    }
    block(look.shorts, x - 28, 164f, 56f, 24f, 9f)
}

private fun DrawScope.drawHead(look: Look, x: Float, y: Float, size: Float, happy: Boolean, blink: Boolean) {
    for (s in listOf(-1, 1)) drawCircle(SkinDark, 5.5f, Offset(x + s * 27, y + 4))
    block(Skin, x - 27, y - 27, 54f, 56f, 26f)
    oval(Skin, x, y + 12, 25 + size * 6.5f, 17 + size * 4)
    drawPath(Path().apply {
        moveTo(x - 28, y - 2)
        cubicTo(x - 31, y - 34, x - 10, y - 39, x + 4, y - 36)
        cubicTo(x + 24, y - 35, x + 31, y - 18, x + 28, y - 2)
        cubicTo(x + 24, y - 8, x + 23, y - 13, x + 20, y - 16)
        cubicTo(x + 8, y - 10, x - 12, y - 11, x - 20, y - 17)
        cubicTo(x - 23, y - 13, x - 25, y - 8, x - 28, y - 2)
        close()
    }, Hair)
    look.band?.let { band ->
        drawPath(Path().apply {
            moveTo(x - 28.5f, y - 7); quadraticTo(x, y - 17, x + 28.5f, y - 7)
            lineTo(x + 28.5f, y - 15); quadraticTo(x, y - 25, x - 28.5f, y - 15); close()
        }, band)
    }
    val pen = line(2.6f)
    if ((look.sleepy && !happy) || blink) {
        for (left in listOf(-15f, 5f)) drawPath(Path().apply { moveTo(x + left, y + 6); relativeQuadraticTo(5f, 3f, 10f, 0f) }, Ink, style = pen)
    } else for (s in listOf(-1, 1)) oval(Ink, x + s * 10, y + 5, 3f, 4f)
    when {
        happy || look.grin -> {
            val mouth = Path().apply {
                moveTo(x - 8, y + 13); lineTo(x + 8, y + 13)
                relativeQuadraticTo(-1f, 10f, -8f, 10f); relativeQuadraticTo(-7f, 0f, -8f, -10f); close()
            }
            drawPath(mouth, Color.White)
            drawPath(mouth, Ink, style = line(2f))
        }
        look.sleepy -> drawLine(Ink, Offset(x - 4, y + 17), Offset(x + 4, y + 17), 2.6f, StrokeCap.Round)
        else -> drawPath(Path().apply { moveTo(x - 6, y + 14); relativeQuadraticTo(6f, 6f, 12f, 0f) }, Ink, style = pen)
    }
    for (s in listOf(-1, 1)) oval(Coral, x + s * 18, y + 13, 4f, 2.6f, 0.5f)
}

/** Scales the 360 by 500 board to fit and stands it on the bottom edge. */
fun DrawScope.onGymBoard(paint: DrawScope.() -> Unit) {
    val scale = min(size.width / GYM_W, size.height / GYM_H)
    withTransform({
        translate((size.width - GYM_W * scale) / 2, size.height - GYM_H * scale)
        scale(scale, scale, Offset.Zero)
    }, paint)
}

/** The rendered room for these unlocks. Later ones include the earlier things. */
fun gymRoom(unlocks: Set<Unlock>): Int = when {
    Unlock.TRACK in unlocks -> R.drawable.gym_track
    Unlock.GYM in unlocks -> R.drawable.gym_big
    Unlock.RACK in unlocks -> R.drawable.gym_rack
    else -> R.drawable.gym_home
}

/** The room behind the character. It fills the whole canvas, whatever its shape. */
fun DrawScope.drawGymRoom(room: ImageBitmap) {
    val scale = max(size.width / GYM_W, size.height / GYM_H)
    withTransform({ translate((size.width - GYM_W * scale) / 2, size.height - GYM_H * scale); scale(scale, scale, Offset.Zero) }) {
        drawImage(room, dstSize = IntSize(GYM_W.toInt(), GYM_H.toInt()), filterQuality = FilterQuality.Medium)
    }
}

private val litBox = Rect(-30f, -40f, 230f, 300f)
private val litPaint = Paint()
private val litEdges = listOf(Color(0xFFEAF2FF) to -1f, Color(0xFFFFDB94) to 1f).map { (color, side) -> Paint().apply { colorFilter = ColorFilter.tint(color) } to side }
private val sideShade = Brush.horizontalGradient(0.2f to Color.Transparent, 0.5f to Color(0x14FFFFFF), 0.8f to Color(0x3D1A1030), startX = 20f, endX = 180f)
private val footShade = Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0x331A1030), startY = 0f, endY = 290f)
private val softShadow = Brush.radialGradient(0f to Color(0x8004120A), 0.55f to Color(0x3804120A), 1f to Color.Transparent, center = Offset.Zero, radius = 1f)

/** Draws a figure on its 200 x 300 board with a bright edge from above and soft shading. */
fun DrawScope.lit(figure: DrawScope.() -> Unit) {
    val canvas = drawContext.canvas
    for ((paint, side) in litEdges) {
        canvas.saveLayer(litBox, paint)
        translate(side * 1.1f, -1.4f, figure)
        canvas.restore()
    }
    canvas.saveLayer(litBox, litPaint)
    figure()
    drawRect(sideShade, litBox.topLeft, litBox.size, blendMode = BlendMode.SrcAtop)
    drawRect(footShade, litBox.topLeft, litBox.size, blendMode = BlendMode.SrcAtop)
    canvas.restore()
}

/** A soft shadow on the floor. */
fun DrawScope.groundShadow(x: Float, y: Float, r: Float, flat: Float = 0.11f) =
    withTransform({ translate(x, y); scale(r, r * flat, Offset.Zero) }) { drawCircle(softShadow, 1f, Offset.Zero) }

/** Everything that moves. [wag] is -1 to 1. */
fun DrawScope.drawGymCast(
    look: Look, unlocks: Set<Unlock>, fit: Float, size: Float,
    flex: Float = 0f, breath: Float = 0f, wag: Float = 0f, blink: Boolean = false,
) = onGymBoard {
    translate(80f, 180f) {
        for (x in listOf(74f, 126f)) groundShadow(x, 288f, 74f + size * 12)
        if (Unlock.DOG in unlocks) groundShadow(36f, 299f, 44f)
        lit {
            if (Unlock.DOG in unlocks) translate(36f, 298f) { drawDog(wag, blink) }
            drawPerson(look, fit, size, flex, breath, blink, shadow = false)
        }
    }
}

/** A small dog sitting on the floor, feet at the origin. */
private fun DrawScope.drawDog(wag: Float, blink: Boolean) {
    val coat = Color(0xFFD99A5B)
    val dark = Color(0xFF8A5A34)
    rotate(wag * 16, Offset(-17f, -8f)) {
        drawPath(Path().apply { moveTo(-15f, -7f); quadraticTo(-31f, -9f, -31f, -25f) }, coat, style = line(6f))
    }
    oval(coat, -3f, -17f, 18f, 18f)
    oval(Color(0xFFFFE9CF), 5f, -17f, 8f, 13f)
    for (x in listOf(-2f, 9f)) block(coat, x, -16f, 7f, 17f, 3.5f)
    drawCircle(coat, 15.5f, Offset(4f, -43f))
    oval(Color(0xFFFFE9CF), 8f, -37f, 9f, 7f)
    for ((x, tilt) in listOf(-9f to 14f, 17f to -14f)) rotate(tilt, Offset(x, -52f)) { oval(dark, x, -45f, 5f, 10f) }
    oval(Ink, 9f, -40f, 3f, 2.3f)
    for (x in listOf(-1f, 10f)) if (blink) drawLine(Ink, Offset(x - 2, -47f), Offset(x + 2, -47f), 1.8f, StrokeCap.Round) else drawCircle(Ink, 1.9f, Offset(x, -47f))
    drawPath(Path().apply { moveTo(5f, -35f); quadraticTo(9f, -31f, 13f, -35f) }, Ink, style = line(1.8f))
    block(Red, -6f, -31f, 20f, 5f, 2.5f)
}

/** Slow in, slow out, once per [seconds] of a 12 second loop. */
fun wave(time: Float, seconds: Float) = sin(2 * PI.toFloat() * time * 12 / seconds)
