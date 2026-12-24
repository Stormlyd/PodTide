package eu.darken.capod.main.ui.devicesettings.cards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting

/**
 * Keeps the user's unsent EQ draft, last submitted value, and device-reported value strictly
 * separate so local echoes never masquerade as confirmed device writes, and stale session states
 * reset cleanly across reconnects.
 */
internal class CustomEqViewModel(initialReport: AapSetting.CustomEq?) {
    private data class AppliedDraft(
        val value: AapSetting.CustomEq,
        val editRevision: Long,
        val confirmationRevision: Long,
        val sessionId: Long,
    )

    private var editRevision = 0L
    private var lastObservedSessionId = 0L
    private var applying: AppliedDraft? = null

    var draft by mutableStateOf(initialReport ?: AapSetting.CustomEq(1, 50, 50, 50))
        private set

    /** Exact value last sent to the device by the user in the current session, if any. */
    var submittedValue by mutableStateOf<AapSetting.CustomEq?>(null)
        private set

    var edited by mutableStateOf(false)
        private set

    /** True while a request is queued or sent and still waiting for a matching device report. */
    var awaitingReport by mutableStateOf(false)
        private set

    /** A late but matching report arrived after the request had already stopped waiting. */
    var lateReport by mutableStateOf(false)
        private set

    /** True when the device echoed values within ±1 quantization tolerance of the submitted draft. */
    var quantizedMatch by mutableStateOf(false)
        private set

    fun observe(
        report: AapSetting.CustomEq?,
        confirmationRevision: Long = 0,
        pending: Boolean = false,
        unconfirmed: Boolean = false,
        sessionId: Long = 0L,
    ) {
        // Reconnect / new AAP session: never treat a stale in-flight request from an older session
        // as confirmed by a fresh session's initial report.
        if (sessionId > 0L && lastObservedSessionId > 0L && sessionId != lastObservedSessionId) {
            applying = null
            submittedValue = null
            awaitingReport = false
            lateReport = false
            quantizedMatch = false
        }
        if (sessionId > 0L) lastObservedSessionId = sessionId

        val applied = applying
        if (applied != null) {
            val matchesExact = report != null && report.matchesExact(applied.value)
            val matchesQuantized = !matchesExact && report != null && report.matchesWithinTolerance(applied.value)
            val matchesAny = matchesExact || matchesQuantized
            val sameSession = applied.sessionId == 0L || sessionId == 0L || applied.sessionId == sessionId
            val confirmedNow =
                sameSession && confirmationRevision > applied.confirmationRevision && matchesAny
            val lateMatch = sameSession && unconfirmed && matchesAny
            when {
                confirmedNow -> {
                    applying = null
                    awaitingReport = false
                    lateReport = false
                    quantizedMatch = matchesQuantized
                    if (editRevision == applied.editRevision) edited = false
                }

                lateMatch -> {
                    // The request window already timed out; this matching report is still useful
                    // evidence, but it must not be presented as confirmation of a newer write.
                    applying = null
                    awaitingReport = false
                    lateReport = true
                    quantizedMatch = matchesQuantized
                    if (editRevision == applied.editRevision) edited = false
                }

                pending -> {
                    awaitingReport = true
                    lateReport = false
                }

                !unconfirmed -> {
                    // Request settled without matching (e.g. cancelled or session reset).
                    awaitingReport = false
                }
            }
        }
        if (!edited && report != null) draft = report
    }

    /** Captures the exact draft submitted by Apply, before its asynchronous socket write. */
    fun markApplying(confirmationRevision: Long, sessionId: Long = lastObservedSessionId): AapSetting.CustomEq {
        applying = AppliedDraft(draft, editRevision, confirmationRevision, sessionId)
        submittedValue = draft
        awaitingReport = true
        lateReport = false
        quantizedMatch = false
        edited = true
        return draft
    }

    fun selectCustom(custom: Boolean) {
        draft = draft.copy(state = if (custom) 2 else 1)
        edited = true
        editRevision++
    }

    fun setLow(value: Int) = setBand(value) { draft.copy(low = it) }
    fun setMid(value: Int) = setBand(value) { draft.copy(mid = it) }
    fun setHigh(value: Int) = setBand(value) { draft.copy(high = it) }

    private fun setBand(value: Int, update: (Int) -> AapSetting.CustomEq) {
        require(value in 0..100)
        draft = update(value)
        edited = true
        editRevision++
    }

    fun reset() {
        draft = draft.copy(low = 50, mid = 50, high = 50)
        edited = true
        editRevision++
    }
}