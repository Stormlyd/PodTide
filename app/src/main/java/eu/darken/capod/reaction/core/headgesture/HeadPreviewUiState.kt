package eu.darken.capod.reaction.core.headgesture

import androidx.annotation.StringRes

data class HeadSensorDiagnosticsUi(
    val activeServiceId: Int? = null,
    val discoveredMotionServiceId: Int? = null,
    val advertisedServices: List<Int> = emptyList(),
    val lastAckServiceId: Int? = null,
    val remoteHidActive: Boolean = false,
    val raw0x17Packets: Long = 0,
    val decodedMotionPackets: Long = 0,
) {
    fun formatSummary(): String {
        val serviceSummary = when {
            remoteHidActive -> "RemoteHID"
            discoveredMotionServiceId != null -> "devmotion6=#$discoveredMotionServiceId"
            activeServiceId != null -> "fallback=#$activeServiceId"
            else -> "-"
        }
        val advertisedSummary = if (advertisedServices.isEmpty()) "-" else advertisedServices.joinToString(",")
        val ackSummary = lastAckServiceId?.toString() ?: "-"
        return "service: $serviceSummary | advertised: [$advertisedSummary] | ack: $ackSummary\n" +
            "0x17 rx: $raw0x17Packets | decoded: $decodedMotionPackets"
    }
}

data class HeadPreviewUiState(
    val token: Long? = null,
    val requested: Boolean = false,
    val state: HeadPreviewState = HeadPreviewState(),
    val lastSampleAgeMs: Long? = null,
    val nods: Int = 0,
    val shakes: Int = 0,
    val doubleNods: Int = 0,
    val doubleShakes: Int = 0,
    val comboProgress: String? = null,
    val soundEnabled: Boolean = false,
    @StringRes val messageRes: Int? = null,
    val diagnostics: HeadSensorDiagnosticsUi? = null,
)
