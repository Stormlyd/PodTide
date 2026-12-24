package eu.darken.capod.pods.core.apple

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

/**
 * Bluetooth reports the same physical earbuds as different [PodModel] entries depending on the
 * charging case revision. Identity matching must treat those entries as one product, otherwise one
 * pair shows up as "configured but offline" plus a stranger in the unmatched section.
 */
class PodModelInterchangeTest : BaseTest() {

    @Test
    fun `gen5 and pro2 case revisions are interchangeable`() {
        PodModel.AIRPODS_GEN5.isInterchangeableWith(PodModel.AIRPODS_GEN5_WIRELESS) shouldBe true
        PodModel.AIRPODS_GEN5_WIRELESS.isInterchangeableWith(PodModel.AIRPODS_GEN5) shouldBe true
        PodModel.AIRPODS_GEN5.interchangeableModels shouldBe
                setOf(PodModel.AIRPODS_GEN5, PodModel.AIRPODS_GEN5_WIRELESS)

        PodModel.AIRPODS_PRO2.isInterchangeableWith(PodModel.AIRPODS_PRO2_USBC) shouldBe true
        PodModel.AIRPODS_PRO2_USBC.isInterchangeableWith(PodModel.AIRPODS_PRO2) shouldBe true
        PodModel.AIRPODS_PRO2.interchangeableModels shouldBe
                setOf(PodModel.AIRPODS_PRO2, PodModel.AIRPODS_PRO2_USBC)
    }

    @Test
    fun `every model is interchangeable with itself`() {
        PodModel.entries.forEach { model ->
            model.isInterchangeableWith(model) shouldBe true
        }
    }

    @Test
    fun `distinct product lines stay separate`() {
        // Same-shape or same-family-looking products must not silently share an identity: a profile
        // configured for one must never absorb the other's broadcasts.
        PodModel.AIRPODS_GEN4.isInterchangeableWith(PodModel.AIRPODS_GEN4_ANC) shouldBe false
        PodModel.AIRPODS_PRO.isInterchangeableWith(PodModel.AIRPODS_PRO2) shouldBe false
        PodModel.AIRPODS_GEN1.isInterchangeableWith(PodModel.AIRPODS_GEN2) shouldBe false
        PodModel.AIRPODS_MAX.isInterchangeableWith(PodModel.AIRPODS_MAX2) shouldBe false
        PodModel.AIRPODS_GEN5.isInterchangeableWith(PodModel.AIRPODS_GEN4) shouldBe false
        PodModel.AIRPODS_GEN5.isInterchangeableWith(PodModel.UNKNOWN) shouldBe false
    }

    @Test
    fun `singleton models declare no family`() {
        PodModel.AIRPODS_PRO3.interchangeableModels.shouldBeEmpty()
        PodModel.UNKNOWN.interchangeableModels.shouldBeEmpty()
    }

    @Test
    fun `capabilities distinguish Gen4 standard vs ANC and all AirPods use unified white Pro 3 artwork`() {
        PodModel.AIRPODS_GEN4.features.hasAncControl shouldBe false
        PodModel.AIRPODS_GEN4_ANC.features.hasAncControl shouldBe true
        PodModel.AIRPODS_GEN4_ANC.features.hasAdaptiveAudioNoise shouldBe true
        PodModel.AIRPODS_GEN5.features.hasAncControl shouldBe true
        PodModel.AIRPODS_GEN5_WIRELESS.features.hasAncControl shouldBe true
        PodModel.AIRPODS_PRO2.features.hasAncControl shouldBe true
        PodModel.AIRPODS_PRO2_USBC.features.hasAncControl shouldBe true
        PodModel.AIRPODS_PRO3.features.hasAncControl shouldBe true
        PodModel.AIRPODS_PRO3.features.hasCustomEq shouldBe true
        PodModel.AIRPODS_PRO3.features.hasHeadTracking shouldBe true

        listOf(
            PodModel.AIRPODS_GEN4,
            PodModel.AIRPODS_GEN4_ANC,
            PodModel.AIRPODS_GEN5,
            PodModel.AIRPODS_GEN5_WIRELESS,
            PodModel.AIRPODS_PRO2,
            PodModel.AIRPODS_PRO2_USBC,
            PodModel.AIRPODS_PRO3,
        ).forEach { model ->
            model.artwork.hero shouldBe eu.darken.capod.R.drawable.popup_pro_hero
            model.artwork.left shouldBe eu.darken.capod.R.drawable.popup_pro_earbud
            model.artwork.right shouldBe eu.darken.capod.R.drawable.popup_pro_earbud
            model.artwork.case shouldBe eu.darken.capod.R.drawable.popup_pro_case
        }
    }
}
