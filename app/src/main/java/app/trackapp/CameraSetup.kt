package app.trackapp

import android.content.Context
import androidx.core.content.edit

enum class Flash(val label: String) { OFF("Off"), ON("On"), LIGHT("Light") }
enum class Ghost(val label: String) { FIRST("First"), LAST("Last"), OFF("Off") }

/** Everything that changes how a photo looks, remembered per angle so later photos match earlier ones. */
data class CameraSetup(
    val front: Boolean = false,
    val flash: Flash = Flash.OFF,
    val zoom: Int = 1,
    val timer: Int = 3,
    val ghost: Ghost = Ghost.FIRST,
) {
    /** The front camera flashes by lighting the screen, so it has no steady light. */
    fun flipped() = copy(front = !front, flash = if (flash == Flash.LIGHT) Flash.ON else flash)

    fun nextFlash() = copy(
        flash = when (flash) {
            Flash.OFF -> Flash.ON
            Flash.ON -> if (front) Flash.OFF else Flash.LIGHT
            Flash.LIGHT -> Flash.OFF
        }
    )

    fun encode() = "$front,$flash,$zoom,$timer,$ghost"

    companion object {
        fun decode(text: String?): CameraSetup = runCatching {
            val (front, flash, zoom, timer, ghost) = text!!.split(',')
            CameraSetup(front.toBooleanStrict(), Flash.valueOf(flash), zoom.toInt(), timer.toInt(), Ghost.valueOf(ghost))
        }.getOrDefault(CameraSetup())
    }
}

private const val LAST = "last"
private fun prefs(context: Context) = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

/** A new angle starts from the setup used most recently. */
fun loadSetup(context: Context, angleId: Long): String? =
    prefs(context).run { getString("$angleId", null) ?: getString(LAST, null) }

fun saveSetup(context: Context, angleId: Long, setup: CameraSetup) =
    prefs(context).edit { putString("$angleId", setup.encode()); putString(LAST, setup.encode()) }
