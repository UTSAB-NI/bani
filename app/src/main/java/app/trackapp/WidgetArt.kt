package app.trackapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import java.time.LocalTime
import kotlin.math.max

/** Still pictures of a journey's own scene, for the home screen widget. */
class WidgetArt(private val context: Context, private val journey: Journey, private val today: Long) {
    private val sky = skyAt(LocalTime.now().hour)
    private val gym = journey.tracker.kind == Kind.EXERCISE && journey.workout != null
    val football = !gym && journey.tracker.theme == Theme.FOOTBALL
    private val growth = growth(journey.leafDays, journey.tracker.startDay, today)
    private val unlocks by lazy { gymWeeks(journey.workouts, today).unlocks }

    /** The scene behind the text, darkened so white text is readable at any hour. */
    fun backdrop(width: Int, height: Int): Bitmap = paint(width, height) {
        when {
            gym -> photo(gymRoom(unlocks), Size(GYM_W, GYM_H), 210f)
            football -> {
                drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom)))
                photo(stadium(stageIndex(growth), sky.night), Size(GYM_W, GYM_H), if (stageIndex(growth) < 3) 285f else 215f) // small grounds have no stands to show
            }
            else -> {
                drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom)))
                drawSkyLights(sky)
                photo(if (sky.night) R.drawable.garden_night else R.drawable.garden_day, Size(360f, 640f), 340f)
            }
        }
        val shade = if (football) Color(0xFF0A0F33) else if (gym) Color(0xFF14172B) else Color(0xFF0A2338)
        drawRect(Brush.verticalGradient(if (gym || sky.night) listOf(shade.copy(alpha = 0.3f), shade.copy(alpha = 0.6f)) else listOf(shade.copy(alpha = 0.55f), shade.copy(alpha = 0.7f))))
    }

    /** The plant, player or character in a ring that fills up with the day's tasks. */
    fun portrait(progress: Float): Bitmap = paint(PORTRAIT, PORTRAIT) {
        val line = size.width * 0.07f
        inset(line * 1.5f) {
            clipPath(Path().apply { addOval(Rect(Offset.Zero, size)) }) {
                when {
                    gym -> {
                        photo(gymRoom(unlocks), Size(GYM_W, GYM_H), 200f)
                        val t = journey.tracker
                        val weights = journey.weight?.let { w -> journey.entries.filter { it.itemId == w.id } }.orEmpty()
                        val level = level(journey.workouts.size)
                        val body = body(t.goal, journey.workouts.size, weights, t.target, today)
                        val s = size.width / 130
                        withTransform({ translate(size.width / 2 - 100 * s, size.height / 2 - 76 * s); scale(s, s, Offset.Zero) }) {
                            lit { drawPerson(gymLook(level, unlocks), body.fit, body.size, shadow = false) }
                        }
                    }
                    football -> {
                        photo(stadium(stageIndex(growth), sky.night), Size(GYM_W, GYM_H), 215f)
                        drawBust(Player.atStage(context, stageIndex(growth)), lit = true)
                    }
                    else -> {
                        drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom)))
                        photo(if (sky.night) R.drawable.garden_night else R.drawable.garden_day, Size(360f, 640f), 400f)
                        drawPotPlant(image(R.drawable.pot), growth.toFloat(), sky, happy = progress >= 1f)
                    }
                }
            }
        }
        inset(line / 2) {
            drawArc(Color(0x59FFFFFF), 0f, 360f, false, style = Stroke(line))
            if (progress > 0f) drawArc(
                Brush.linearGradient(listOf(Color(0xFFFFE28A), Marigold)), -90f, 360f * progress, false, style = Stroke(line, cap = StrokeCap.Round),
            )
        }
    }

    private fun image(id: Int): ImageBitmap =
        BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inSampleSize = 2; inScaled = false }).asImageBitmap()

    /** Fills the canvas with a scene of [full] size, keeping its height [focus] in the middle where possible. */
    private fun DrawScope.photo(id: Int, full: Size, focus: Float) {
        val scale = max(size.width / full.width, size.height / full.height)
        val top = (size.height / 2 - focus * scale).coerceIn(size.height - full.height * scale, 0f)
        withTransform({ translate((size.width - full.width * scale) / 2, top); scale(scale, scale, Offset.Zero) }) {
            drawImage(image(id), dstSize = IntSize(full.width.toInt(), full.height.toInt()))
        }
    }

    companion object {
        private const val PORTRAIT = 210

        fun coin(care: Care): Bitmap = paint(138, 138) { careIcon(care) }

        private fun paint(width: Int, height: Int, draw: DrawScope.() -> Unit): Bitmap {
            val image = ImageBitmap(width, height)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat()), draw)
            return image.asAndroidBitmap()
        }
    }
}
