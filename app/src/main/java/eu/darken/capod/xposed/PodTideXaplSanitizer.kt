package eu.darken.capod.xposed

/**
 * Pure, JVM-testable helper for sanitizing Android HFP `+XAPL=iPhone,<features>` responses.
 *
 * Newer AirPods `9x` firmware (including AirPods 5) replies to `+XAPL=iPhone,<features>` when
 * `AT+IPHONEACCEV` reporting bits (`0x02` battery reporting / `0x04` dock state) are advertised by
 * sending `AT+IPHONEACCEV=...` without a trailing `\r`, causing AOSP / Qualcomm QTI `bta_ag_at`
 * parser timeouts and ~20-second HFP reconnect loops (LibrePods #782).
 *
 * Clearing bits `0x02 | 0x04` (`0x06`) stops AirPods from transmitting `AT+IPHONEACCEV` over HFP
 * while PodTide continues receiving 1% battery telemetry over AAP L2CAP.
 */
internal object PodTideXaplSanitizer {

    const val REMOTE_PREFS_GROUP = "io.github.podbridge.companion"
    const val PREF_FIX_HFP_XAPL = "xposed_fix_hfp_xapl"

    /** Bit 1 (2): battery reporting; Bit 2 (4): docked/powered state reporting. */
    private const val IPHONEACCEV_FEATURE_BITS = 0x06

    val BLUETOOTH_PACKAGES: Set<String> = setOf(
        "com.android.bluetooth",
        "com.google.android.bluetooth",
    )

    private val XAPL_RESPONSE_REGEX = Regex("""(\+XAPL=iPhone,)(\d+)""", RegexOption.IGNORE_CASE)

    fun sanitizeAtResponse(response: String): String {
        if (!response.contains("+XAPL=", ignoreCase = true)) return response
        return XAPL_RESPONSE_REGEX.replace(response) { match ->
            val prefix = match.groupValues[1]
            val features = match.groupValues[2].toIntOrNull() ?: return@replace match.value
            val sanitizedFeatures = features and IPHONEACCEV_FEATURE_BITS.inv()
            if (sanitizedFeatures == features) {
                match.value
            } else {
                "$prefix$sanitizedFeatures"
            }
        }
    }
}
