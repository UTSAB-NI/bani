package app.trackapp

import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Critically damped, so an interrupted transition carries on smoothly. NavHost seeks these same specs with
// the system back gesture.
private fun <T> calm() = spring<T>(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)

val pageEnter = slideInHorizontally(calm()) { it } + fadeIn(calm())
val pageExit = scaleOut(calm(), 0.92f) + fadeOut(calm())
val pageReturn = scaleIn(calm(), 0.92f) + fadeIn(calm())
val pageLeave = scaleOut(calm(), 0.9f, TransformOrigin.Center) + fadeOut(calm())

fun <T> bouncy() = spring<T>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)

/** A bottom sheet whose own buttons can slide it away; plain removal would make it vanish. */
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onClose, sheetState = state) {
        content { scope.launch { state.hide() }.invokeOnCompletion { onClose() } }
    }
}

/** Keeps showing the last real value while a screen animates away after its data was deleted. */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}

/** Time between two steps of idle motion. */
private const val STEP = 33L

/**
 * Runs from 0 to 1 every [millis], for idle motion such as a breeze. Slow motion looks the same at 30 steps a second, and
 * costs a quarter of the power on a 120 Hz screen. All loops step in the same frame. [fast] uses every frame.
 */
@Composable
fun rememberLoop(millis: Int, visible: () -> Boolean = { true }, fast: () -> Boolean = { false }): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    val shown by rememberUpdatedState(visible)
    val hurry by rememberUpdatedState(fast)
    LaunchedEffect(millis) {
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect // animations are off in the settings
        while (true) {
            if (!shown()) snapshotFlow { shown() }.first { it }
            if (!hurry()) delay(STEP - SystemClock.uptimeMillis() % STEP)
            withFrameMillis { phase.floatValue = (it % millis) / millis.toFloat() }
        }
    }
    return phase
}
