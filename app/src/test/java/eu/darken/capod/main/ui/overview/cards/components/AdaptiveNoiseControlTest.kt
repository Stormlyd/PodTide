package eu.darken.capod.main.ui.overview.cards.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class AdaptiveNoiseControlTest : BaseTest() {

    @Test
    fun `iOS 18 layout maps Left 0f to Less Noise 100 and Right 1f to More Noise 0`() {
        adaptiveLevelToSliderFraction(100) shouldBe 0f
        adaptiveLevelToSliderFraction(50) shouldBe 0.5f
        adaptiveLevelToSliderFraction(0) shouldBe 1f

        sliderFractionToAdaptiveLevel(0f) shouldBe 100
        sliderFractionToAdaptiveLevel(0.5f) shouldBe 50
        sliderFractionToAdaptiveLevel(1f) shouldBe 0
    }

    @Test
    fun `magnetic center detent snaps values within 47 to 53 to default 50`() {
        snapAdaptiveLevel(46) shouldBe 46
        for (v in 47..53) {
            snapAdaptiveLevel(v) shouldBe 50
        }
        snapAdaptiveLevel(54) shouldBe 54
    }

    @Test
    fun `out-of-range inputs clamp cleanly`() {
        adaptiveLevelToSliderFraction(-20) shouldBe 1f
        adaptiveLevelToSliderFraction(140) shouldBe 0f
        sliderFractionToAdaptiveLevel(-0.5f) shouldBe 100
        sliderFractionToAdaptiveLevel(1.5f) shouldBe 0
    }
}
