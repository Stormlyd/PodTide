package eu.darken.capod.main.core

import kotlinx.serialization.Serializable

/**
 * Tap behavior for the system Quick Settings tile ([eu.darken.capod.main.ui.tile.AncTileService]).
 *
 * Upgrade migration rule:
 * - Existing users who completed onboarding prior to this setting (`stored == null && isOnboardingDone`)
 *   preserve [CYCLE_MODE] so their muscle memory does not unexpectedly break.
 * - Fresh installs (`stored == null && !isOnboardingDone`) default to [OPEN_PANEL], which is also
 *   persisted when onboarding completes.
 */
@Serializable
enum class AncTileClickAction {
    OPEN_PANEL,
    CYCLE_MODE,
    ;

    companion object {
        fun resolve(stored: AncTileClickAction?, isOnboardingDone: Boolean): AncTileClickAction = when {
            stored != null -> stored
            isOnboardingDone -> CYCLE_MODE
            else -> OPEN_PANEL
        }

        fun parseOrNull(raw: String?): AncTileClickAction? =
            entries.firstOrNull { it.name == raw }
    }
}
