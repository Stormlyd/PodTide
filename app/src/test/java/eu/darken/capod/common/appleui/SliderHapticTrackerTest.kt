package eu.darken.capod.common.appleui

import android.view.View
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class SliderHapticTrackerTest : BaseTest() {

    @Test
    fun `emits periodic ticks for stepless sliding and distinct anchor feedback at detents`() {
        val view = mockk<View>(relaxed = true)
        every { view.performHapticFeedback(any()) } returns true

        val tracker = SliderHapticTracker(initialValue = 50, tickStep = 2, anchors = setOf(0, 50, 100))

        // 1-step jitter does not buzz
        tracker.onValueChanged(view, 51)
        verify(exactly = 0) { view.performHapticFeedback(any()) }

        // 2-step slide triggers a fine tick
        tracker.onValueChanged(view, 52)
        verify(exactly = 1) { view.performHapticFeedback(any()) }

        // Repeating same value does not re-trigger
        tracker.onValueChanged(view, 52)
        verify(exactly = 1) { view.performHapticFeedback(any()) }

        // Landing back on center anchor (50) triggers detent
        tracker.onValueChanged(view, 50)
        verify(exactly = 2) { view.performHapticFeedback(any()) }

        // Sliding to endpoint anchor (100) triggers detent
        tracker.onValueChanged(view, 100)
        verify(exactly = 3) { view.performHapticFeedback(any()) }
    }
}
