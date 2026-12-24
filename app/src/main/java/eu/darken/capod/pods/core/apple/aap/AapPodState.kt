package eu.darken.capod.pods.core.apple.aap

import eu.darken.capod.pods.core.apple.aap.protocol.AapCaseInfo
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import java.time.Instant
import kotlin.reflect.KClass

/**
 * Pure data representing the current state of an AAP connection. No connection handle.
 */
data class AapPodState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val deviceInfo: AapDeviceInfo? = null,
    val settings: Map<KClass<out AapSetting>, AapSetting> = emptyMap(),
    val batteries: Map<BatteryType, Battery> = emptyMap(),
    val lastMessageAt: Instant? = null,
    val pendingAncMode: AapSetting.AncMode.Value? = null,
    /** Monotonic revision of user-initiated ANC requests within this AAP session. */
    val ancRequestRevision: Long = 0,
    /** Outcome of the latest completed/expired ANC control request in this session. */
    val lastAncOutcome: ControlOutcome? = null,
    val lastAncOutcomeAt: Instant? = null,
    val pendingCustomEq: AapSetting.CustomEq? = null,
    /** Advances only when a fresh matching 0x63 report confirms a pending custom EQ write. */
    val customEqConfirmationRevision: Long = 0,
    /** Target of a custom EQ write that timed out without a matching report; clears on a late match. */
    val customEqUnconfirmed: AapSetting.CustomEq? = null,
    val pendingSettingsCount: Int = 0,
    /**
     * 64-bit features bitmask from the Connect Response (packet type 0x0001).
     * Opaque — we don't yet know the bit-to-feature mapping. Logged for future
     * correlation work. Null until a Connect Response is seen.
     */
    val negotiatedFeatures: ULong? = null,
    /** Status field from the Connect Response. 0 = success. Null before Connect Response. */
    val connectResponseStatus: Int? = null,
    /** Parsed Case Info (message type 0x23), if the device responded to a 0x22 probe. */
    val caseInfo: AapCaseInfo? = null,
    /** Dynamic RTBuddy / RemoteHID 0x17 sensor discovery & packet telemetry for this session. */
    val sensorDiscovery: SensorDiscoveryState = SensorDiscoveryState(),
    /** Per-session lifecycle milestones, resubscribe counts, and inbound packet counters. */
    val telemetry: SessionTelemetry = SessionTelemetry(),
) {
    enum class ControlOutcome {
        CONFIRMED,
        UNCONFIRMED,
        REJECTED,
        CHANNEL_UNRESPONSIVE,
    }

    data class SessionTelemetry(
        val sessionId: Long = 0L,
        val connectedAt: Instant? = null,
        val handshakeResponseAt: Instant? = null,
        val readyAt: Instant? = null,
        val firstEarbudBatteryAt: Instant? = null,
        val firstAncModeAt: Instant? = null,
        val lastInboundPacketAt: Instant? = null,
        val inboundPacketCount: Long = 0L,
        val batteryResubscribeCount: Int = 0,
        val modeResubscribeCount: Int = 0,
        val probeCount: Int = 0,
        val sessionTaken: Boolean = false,
        val modeChaseExhausted: Boolean = false,
    )

    val hasAnyEarbudBattery: Boolean
        get() = batteries[BatteryType.LEFT] != null ||
            batteries[BatteryType.RIGHT] != null ||
            batteries[BatteryType.SINGLE] != null

    val hasCaseBattery: Boolean
        get() = batteries[BatteryType.CASE] != null
    data class SensorDiscoveryState(
        val motionServiceId: Int? = null,
        val advertisedServices: Set<Int> = emptySet(),
        val remoteHidMotionDeviceId: Int = 7,
        val hasRemoteHidAnnouncement: Boolean = false,
        val raw0x17Packets: Long = 0,
        val decodedMotionPackets: Long = 0,
        val lastAckService: Int? = null,
    )
    inline fun <reified T : AapSetting> setting(): T? = settings[T::class] as? T

    fun withSetting(key: KClass<out AapSetting>, value: AapSetting): AapPodState =
        copy(settings = settings + (key to value))

    // Ear detection — from AAP command 0x06
    val aapEarDetection: AapSetting.EarDetection?
        get() = setting<AapSetting.EarDetection>()

    // Primary pod identity — from AAP command 0x08
    val aapPrimaryPod: AapSetting.PrimaryPod?
        get() = setting<AapSetting.PrimaryPod>()

    val isEitherPodInEar: Boolean?
        get() = aapEarDetection?.isEitherPodInEar

    val hasPendingSettings: Boolean
        get() = pendingSettingsCount > 0

    // Battery — from AAP command 0x04, 1% granularity
    val batteryLeft: Float? get() = batteries[BatteryType.LEFT]?.percent
    val batteryRight: Float? get() = batteries[BatteryType.RIGHT]?.percent
    val batteryCase: Float? get() = batteries[BatteryType.CASE]?.percent
    val batteryHeadset: Float? get() = batteries[BatteryType.SINGLE]?.percent

    // Raw charging state per slot — the full enum, not collapsed to a Boolean. Lets the UI
    // distinguish CHARGING_OPTIMIZED ("Optimized Charge Limit in effect") from plain CHARGING.
    val leftChargingState: ChargingState? get() = batteries[BatteryType.LEFT]?.charging
    val rightChargingState: ChargingState? get() = batteries[BatteryType.RIGHT]?.charging
    val caseChargingState: ChargingState? get() = batteries[BatteryType.CASE]?.charging
    val headsetChargingState: ChargingState? get() = batteries[BatteryType.SINGLE]?.charging

    // Charging state from AAP battery
    val isLeftCharging: Boolean?
        get() = batteries[BatteryType.LEFT]?.let { it.charging == ChargingState.CHARGING || it.charging == ChargingState.CHARGING_OPTIMIZED }
    val isRightCharging: Boolean?
        get() = batteries[BatteryType.RIGHT]?.let { it.charging == ChargingState.CHARGING || it.charging == ChargingState.CHARGING_OPTIMIZED }
    val isCaseCharging: Boolean?
        get() = batteries[BatteryType.CASE]?.let { it.charging == ChargingState.CHARGING || it.charging == ChargingState.CHARGING_OPTIMIZED }
    val isHeadsetCharging: Boolean?
        get() = batteries[BatteryType.SINGLE]?.let { it.charging == ChargingState.CHARGING || it.charging == ChargingState.CHARGING_OPTIMIZED }

    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        HANDSHAKING,
        READY,
    }

    /** Battery entry from an AAP battery notification (command 0x04). */
    data class Battery(
        val type: BatteryType,
        val percent: Float,
        val charging: ChargingState,
        /** Wall-clock time this slot was actually present in a battery report; null for old data. */
        val reportedAt: Instant? = null,
    )

    enum class BatteryType(val wireValue: Int) {
        SINGLE(0x01),
        RIGHT(0x02),
        LEFT(0x04),
        CASE(0x08),
        ;

        companion object {
            fun fromWire(value: Int): BatteryType? = entries.firstOrNull { it.wireValue == value }
        }
    }

    enum class ChargingState(val wireValue: Int) {
        // Pro 1 sends 0x00 transiently when a pod is first removed from the case (reverts to NOT_CHARGING within seconds).
        // Pro 2 USB-C skips this and reports NOT_CHARGING immediately. Likely a firmware timing difference.
        UNDEFINED(0x00),
        CHARGING(0x01),
        NOT_CHARGING(0x02),
        DISCONNECTED(0x04),
        // Observed on Pro 3 and Pro 2 USB-C in charging case. Apple's "Optimized Battery Charging" feature.
        // Not observed on Pro 1 (firmware 51.9.6) — may require newer firmware or hardware.
        CHARGING_OPTIMIZED(0x05),
        ;

        companion object {
            fun fromWire(value: Int): ChargingState = entries.firstOrNull { it.wireValue == value } ?: UNDEFINED
        }
    }
}
