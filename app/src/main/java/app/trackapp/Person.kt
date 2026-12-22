package app.trackapp

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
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
private val Red = Color(0xFFE5533D)
private val Shade = Color(0xFF0B2436)
private val Steel = Color(0xFF8FA3B3)
private val Medal = Color(0xFFFFD66B)

/** The gym art is laid out on a 360 by 500 board; its floor always touches the bottom edge. */
const val GYM_W = 360f
const val GYM_H = 500f

enum class Pose { HANG, HIPS, CURL }

/** What the character wears and does at one level, with [unlocks] on top. */
class Look(level: Level, unlocks: Set<Unlock>) {
    val gold = Unlock.GOLD in unlocks
    val medal = level == Level.LEGEND
    val sleepy = level == Level.STARTER
    val grin = level >= Level.ATHLETE
    val top = when {
        gold -> Marigold
        sleepy -> Color(0xFF9FB4C2)
        level <= Level.STEADY -> Cobalt
        level == Level.STRONG -> Color(0xFF2FA38C)
        level == Level.ATHLETE -> Red
        else -> Color(0xFF7A5CD6)
    }
    val shorts = if (sleepy && !gold) Color(0xFF6C8494) else Ink
    val band = when { level < Level.STEADY -> null; level == Level.ATHLETE && !gold -> Red; else -> Marigold }
    val shoe = if (Unlock.SHOES in unlocks) Color(0xFFF2F6F8) else Color(0xFFC9B7A6)
    val sole = if (gold) Marigold else if (Unlock.SHOES in unlocks) Coral else Color(0xFF9C8878)
    val pose = when (level) { Level.STRONG -> Pose.CURL; Level.ATHLETE, Level.LEGEND -> Pose.HIPS; else -> Pose.HANG }
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

private class Joint(val x: Float, val y: Float, val r: Float)

private fun mix(a: Joint, b: Joint, t: Float) = Joint(mix(a.x, b.x, t), mix(a.y, b.y, t), mix(a.r, b.r, t))

/** A limb that tapers smoothly from joint to joint. */
private fun DrawScope.limb(color: Color, vararg joints: Joint) {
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
        }, color)
    }
    joints.forEach { drawCircle(color, it.r, Offset(it.x, it.y)) }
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
 * [flex] raises both arms from the resting pose, 0 to 1. [breath] is -1 to 1.
 */
fun DrawScope.drawPerson(look: Look, fit: Float, size: Float, flex: Float = 0f, breath: Float = 0f, blink: Boolean = false) {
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

    oval(Shade, x, 288f, 46 + size * 12, 6f, 0.18f)
    for (s in listOf(-1f, 1f)) {
        limb(Skin, Joint(x + s * stance, 186f, thigh), Joint(x + s * (stance + 2), 228f, calf + 1.5f), Joint(x + s * (stance + 3), 270f, calf - 2))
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

    fun arm(s: Float) {
        val pose = if (look.pose == Pose.CURL && s < 0) Pose.HANG else look.pose
        val shoulder = Joint(x + s * (chest - upper * 0.55f), y + 8, upper + 1)
        val (elbow, hand) = when (pose) {
            Pose.HANG -> Joint(x + s * (chest + 4 + size * 10), y + 38, upper * 0.82f) to Joint(x + s * (chest + 4 + size * 13), y + 68, fore * 0.78f)
            Pose.HIPS -> Joint(x + s * (max(chest, hip) + 23), y + 34, upper * 0.85f) to Joint(x + s * (hip + 4), y + 58, fore * 0.8f)
            Pose.CURL -> Joint(x + s * (chest + 6), y + 38, upper * 0.85f) to Joint(x + s * (chest + 22), y + 12 - breath * 3, fore * 0.82f)
        }
        val e = mix(elbow, Joint(x + s * (chest + 27), y + 3, upper * 0.95f), flex)
        val h = mix(hand, Joint(x + s * (chest + 20), y - 31, fore * 0.85f), flex)
        limb(Skin, shoulder, e, h)
        if (flex > 0.6f) {
            val mx = (shoulder.x + e.x) / 2 + s * 3
            val my = (shoulder.y + e.y) / 2 - 4
            oval(Skin, mx, my, upper * 1.15f, upper * 0.95f)
            drawPath(Path().apply {
                moveTo(mx - upper * 0.7f * s, my + upper * 0.65f)
                relativeQuadraticTo(upper * 0.7f * s, upper * 0.5f, upper * 1.4f * s, 0f)
            }, SkinDark, style = line(2f))
        }
        drawCircle(Skin, fore * 1.02f, Offset(h.x, h.y))
        if (pose == Pose.CURL && flex < 0.3f) {
            drawBell(Offset(h.x + s, h.y - 2), 0.95f)
            block(Skin, h.x - 6, h.y - 7, 12f, 10f, 5f)
        }
    }
    val behind = look.pose == Pose.HIPS || flex > 0.3f
    if (behind) { arm(-1f); arm(1f) }

    val neck = mix(8.5f, 12f, fit) + size * 2.5f
    block(SkinDark, x - neck, y - 24, 2 * neck, 26f, 6f)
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
        oval(look.top, x, by, waist + 1, 17 + size * 13)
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
    if (!behind) { arm(-1f); arm(1f) }

    val hx = x + slouch * 0.5f
    val hy = y - 46 + slouch * 0.7f
    rotate(slouch * 0.9f, Offset(hx, hy + 20)) { drawHead(look, hx, hy, max(size, 0f), happy = flex > 0.3f, blink) }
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

/** The room behind the character. It fills the whole canvas, whatever its shape. */
fun DrawScope.drawGymRoom(unlocks: Set<Unlock>) {
    val scale = min(size.width / GYM_W, size.height / GYM_H)
    val floor = size.height - 100 * scale
    val outside = Unlock.TRACK in unlocks
    val big = Unlock.GYM in unlocks
    val wall = when {
        outside -> listOf(Color(0xFF274B86), Color(0xFF5F86C4), Color(0xFFFFC79A))
        big -> listOf(Color(0xFF3B2F63), Color(0xFF6C5AA0))
        else -> listOf(Color(0xFF223A5E), Color(0xFF3E6A8F))
    }
    drawRect(Brush.verticalGradient(wall, endY = floor))
    val left = -(size.width / scale - GYM_W) / 2 - 1 // the board's own x of the screen edge
    val wide = GYM_W - 2 * left
    onGymBoard {
        if (outside) {
            drawCircle(Color(0xFFFFF3C9), 24f, Offset(292f, 318f))
            drawPath(Path().apply {
                moveTo(left, 400f); lineTo(left, 352f)
                cubicTo(60f, 300f, 110f, 372f, 180f, 344f)
                cubicTo(250f, 316f, 290f, 372f, left + wide, 338f)
                lineTo(left + wide, 400f); close()
            }, Color(0xFF4F8F78))
            drawRect(Color(0xFFC9583F), Offset(left, 400f), Size(wide, 101f))
            drawRect(Color(0xFF3F7A58), Offset(left, 394f), Size(wide, 8f))
            for (lane in listOf(418f, 442f, 474f)) drawRect(Color.White, Offset(left, lane), Size(wide, 2.5f), 0.7f)
        } else {
            val pane = if (big) Rect(20f, 190f, 200f, 322f) else Rect(24f, 196f, 142f, 316f)
            val frame = if (big) Color(0xFF2A2148) else Color(0xFF2A4668)
            val hole = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(pane, CornerRadius(12f))) }
            clipPath(hole) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFFFFB27A), Color(0xFFFFE0A3)), pane.top, pane.bottom), pane.topLeft, pane.size)
                drawCircle(Color(0xFFFFF3C9), 17f, Offset(pane.right - 38, 270f))
                drawPath(Path().apply {
                    moveTo(pane.left, 300f); lineTo(pane.left + 26, 274f); lineTo(pane.left + 48, 292f); lineTo(pane.left + 74, 262f)
                    lineTo(pane.left + 118, 306f); lineTo(pane.left + 146, 280f); lineTo(pane.right + 30, 330f); lineTo(pane.left, 330f); close()
                }, Color(0xFF5E8C8A))
            }
            for (part in 1..if (big) 2 else 1) {
                val px = pane.left + pane.width * part / if (big) 3 else 2
                drawLine(frame, Offset(px, pane.top), Offset(px, pane.bottom), 5f)
            }
            drawLine(frame, Offset(pane.left, 252f), Offset(pane.right, 252f), 5f)
            drawPath(hole, frame, style = Stroke(6f))
            if (big) { // a punching bag on its chain
                drawLine(Steel, Offset(304f, 176f), Offset(304f, 214f), 3f)
                block(Steel, 280f, 172f, 48f, 6f, 3f)
                block(Red, 286f, 212f, 36f, 92f, 14f)
                block(Color(0xFFB93E2C), 286f, 240f, 36f, 7f, 0f)
            }
            drawRect(if (big) Color(0xFF4A3D74) else Color(0xFF2B4A66), Offset(left, 400f), Size(wide, 101f))
            drawRect(if (big) Color(0xFF2A2148) else Color(0xFF1D3650), Offset(left, 400f), Size(wide, 5f))
        }
        if (!outside) {
            oval(Cobalt, 180f, 462f, 118f, 19f)
            oval(Color(0xFF5478EA), 180f, 460f, 104f, 14f)
        }
        if (Unlock.RACK in unlocks) {
            for (y in listOf(330f, 364f)) block(Steel, 236f, y, 104f, 6f, 3f)
            for (x in listOf(244f, 332f)) drawLine(Color(0xFF6C8494), Offset(x, 326f), Offset(x, 406f), 6f, StrokeCap.Round)
            for (x in listOf(264f, 306f)) { drawBell(Offset(x, 323f), 0.62f, color = Red); drawBell(Offset(x, 357f), 0.62f, color = Marigold) }
        }
    }
}

/** Everything that moves. [wag] is -1 to 1. */
fun DrawScope.drawGymCast(
    look: Look, unlocks: Set<Unlock>, fit: Float, size: Float,
    flex: Float = 0f, breath: Float = 0f, wag: Float = 0f, blink: Boolean = false,
) = onGymBoard {
    if (Unlock.DOG in unlocks) translate(116f, 478f) { drawDog(wag, blink) }
    translate(80f, 180f) { drawPerson(look, fit, size, flex, breath, blink) }
}

/** A small dog sitting on the floor, feet at the origin. */
private fun DrawScope.drawDog(wag: Float, blink: Boolean) {
    val coat = Color(0xFFD99A5B)
    val dark = Color(0xFF8A5A34)
    oval(Shade, 0f, 1f, 27f, 4.5f, 0.2f)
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
