package eu.darken.capod.common.appleui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import kotlin.math.abs

/**
 * Tactile Apple / O-Haptics-style feedback helper built exclusively on [View.performHapticFeedback].
 * Requires no extra VIBRATE permission and respects the user's system haptics setting.
 */
object PodTideHaptics {

    fun toggle(view: View?, checked: Boolean) {
        if (view == null) return
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(constant)
    }

    fun tap(view: View?) {
        view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm(view: View?) {
        if (view == null) return
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(constant)
    }

    /** Ultra-fine stepless tick emitted periodically as a slider glides continuously. */
    fun sliderTick(view: View?) {
        if (view == null) return
        val constant = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 ->
                HapticFeedbackConstants.TEXT_HANDLE_MOVE
            else -> HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    /** Crisp anchor thump when a slider lands on a key detent (e.g. 0, center 50, or 100). */
    fun sliderDetent(view: View?) {
        if (view == null) return
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(constant)
    }
}

/**
 * Tracks continuous integer slider positions and emits smooth stepless ticks every [tickStep]
 * units plus crisp anchor detents when crossing [anchors].
 */
class SliderHapticTracker(
    initialValue: Int,
    private val tickStep: Int = 2,
    private val anchors: Set<Int> = setOf(0, 50, 100),
) {
    private var lastValue: Int = initialValue
    private var lastTickedValue: Int = initialValue

    fun sync(value: Int) {
        lastValue = value
        lastTickedValue = value
    }

    fun onValueChanged(view: View?, newValue: Int) {
        if (newValue == lastValue) return
        lastValue = newValue
        when {
            newValue in anchors && lastTickedValue != newValue -> {
                PodTideHaptics.sliderDetent(view)
                lastTickedValue = newValue
            }
            abs(newValue - lastTickedValue) >= tickStep -> {
                PodTideHaptics.sliderTick(view)
                lastTickedValue = newValue
            }
        }
    }
}

@Composable
fun rememberSliderHapticTracker(
    initialValue: Int,
    tickStep: Int = 2,
    anchors: Set<Int> = setOf(0, 50, 100),
): SliderHapticTracker = remember(tickStep, anchors) {
    SliderHapticTracker(initialValue = initialValue, tickStep = tickStep, anchors = anchors)
}

@Composable
fun currentHapticView(): View = LocalView.current
