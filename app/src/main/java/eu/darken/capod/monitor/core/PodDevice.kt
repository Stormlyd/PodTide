package eu.darken.capod.monitor.core

import android.content.Context
import androidx.compose.runtime.Stable
import eu.darken.capod.R
import eu.darken.capod.common.SystemTimeSource
import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.monitor.core.cache.CachedDeviceState
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.artwork
import eu.darken.capod.pods.core.apple.aap.AapDiagnosticSnapshot
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.ble.AppleFactory
import eu.darken.capod.pods.core.apple.ble.BATTERY_UNKNOWN
import eu.darken.capod.pods.core.apple.ble.BlePodSnapshot
import eu.darken.capod.pods.core.apple.ble.DualBlePodSnapshot
import eu.darken.capod.pods.core.apple.ble.SingleBlePodSnapshot
import eu.darken.capod.pods.core.apple.ble.devices.ApplePods
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods
import eu.darken.capod.pods.core.apple.ble.devices.HasCase
import eu.darken.capod.pods.core.apple.ble.devices.HasChargeDetection
import eu.darken.capod.pods.core.apple.ble.devices.HasChargeDetectionDual
import eu.darken.capod.pods.core.apple.ble.devices.HasDualMicrophone
import eu.darken.capod.pods.core.apple.ble.devices.HasEarDetection
import eu.darken.capod.pods.core.apple.ble.devices.HasEarDetectionDual
import eu.darken.capod.profiles.core.ReactionConfig
import java.time.Duration
import java.time.Instant

/**
 * Unified device facade combining BLE scan data and AAP connection data.
 * All properties are dynamically resolved from the best available source.
 * Consumers don't need to know whether data came from BLE or AAP.
 */
@Stable
data class PodDevice(
    val profileId: String?,
    val label: String? = null,
    internal val ble: BlePodSnapshot?,
    internal val aap: AapPodState?,
    internal val cached: CachedDeviceState? = null,
    /** Bonded BR/EDR address from the profile — current source of truth, preferred over cache snapshot. */
    internal val profileAddress: BluetoothAddress? = null,
    /** Pod model from the profile — current source of truth, preferred over cache snapshot. */
    internal val profileModel: PodModel? = null,
    /**
     * Key state derived from the profile's stored IRK/ENC. Used as the source of truth for the
     * badge icons when the device is live — per-scan IRK matching would otherwise evaporate
     * every time the BLE scanner misses the next advertisement batch.
     */
    internal val profileKeyState: BleKeyState = BleKeyState.NONE,
    /**
     * Last-known AllowOffOption value persisted on the profile. Used as a fallback when the
     * live AAP state has no AllowOffOption setting (fresh session, device not pushing 0x34).
     */
    internal val profileLearnedAllowOffEnabled: Boolean? = null,
    /**
     * Last-known ListeningModeCycle mask persisted on the profile. Used as a fallback when
     * the live AAP state has no ListeningModeCycle setting (device never echoes 0x1A back).
     */
    internal val profileLastRequestedListeningModeCycleMask: Int? = null,
    /** Last requested Adaptive Audio strength persisted on the profile (device may not echo it). */
    internal val profileAdaptiveNoiseLevel: Int? = null,
    /** Reaction toggle snapshot from the profile. Defaults to all-off when no profile is matched. */
    val reactions: ReactionConfig = ReactionConfig(),
    /** Whether the dashboard battery time-remaining estimate is enabled for this device (per-profile). */
    val batteryEstimateEnabled: Boolean = true,
    /** True when the profile's BR/EDR address is in the system's connected Bluetooth devices. */
    val isSystemConnected: Boolean = false,
    /** Latest AAP L2CAP transport diagnostic snapshot for this device's BR/EDR address, if any. */
    internal val aapDiagnostic: AapDiagnosticSnapshot? = null,
) {
    /**
     * A profile's model is never null — it defaults to [PodModel.UNKNOWN] — so a profile that never
     * learned a model would otherwise mask a perfectly good model sitting in the cache, and
     * everything downstream ([hasCase], [hasDualPods], [hasEarDetection], the notification layout,
     * the widget) would degrade to the unknown-device shape for the device's whole lifetime.
     *
     * Only the profile step skips UNKNOWN. A live snapshot reporting UNKNOWN is a real decoder
     * result for an unrecognised model, not a missing answer, and must stay authoritative — its
     * label says "Unknown device", so overriding it with a stale profile/cache model would pair a
     * known-model layout with an unknown-model label.
     */
    val model: PodModel
        get() = ble?.model
            ?: profileModel?.takeUnless { it == PodModel.UNKNOWN }
            ?: cached?.model
            ?: PodModel.UNKNOWN
    /** Bonded BR/EDR address (from profile). Used for AAP commands. */
    val address: BluetoothAddress? get() = ble?.meta?.profile?.address ?: profileAddress ?: cached?.address
    /**
     * True when the matched profile has a selected paired Bluetooth device. Unlike [address],
     * this never falls back to the cache, so a profile whose paired device was removed still
     * reports `false` even while a stale cached address lingers.
     */
    val hasSelectedPairedDevice: Boolean
        get() = (ble?.meta?.profile?.address ?: profileAddress) != null
    /** BLE scan address (RPA, rotates). */
    val bleAddress: BluetoothAddress? get() = ble?.address
    val identifier: BlePodSnapshot.Id? get() = ble?.identifier

    /** True when at least one live data source (BLE or AAP) is present. */
    val isLive: Boolean get() = ble != null || aap != null

    /** Explicit channel separation helpers (audio vs BLE vs AAP control vs freshness). */
    val isAudioConnected: Boolean get() = isSystemConnected
    val hasLiveBle: Boolean get() = ble != null
    val hasFreshEarbudBattery: Boolean
        get() = listOfNotNull(batteryLeftReading, batteryRightReading, batteryHeadsetReading)
            .any { !it.isHistorical }
    val aapSessionId: Long get() = aap?.telemetry?.sessionId ?: 0L
    val isModeChaseExhausted: Boolean get() = aap?.telemetry?.modeChaseExhausted == true
    val lastAncOutcome: AapPodState.ControlOutcome? get() = aap?.lastAncOutcome
    val latestFieldUpdatedAt: Instant?
        get() = (allBatteryReadings.mapNotNull { it.sampledAt } + listOfNotNull(ble?.seenLastAt, aap?.lastMessageAt)).maxOrNull()

    // Capabilities from Model.Features
    val hasCase: Boolean get() = model.features.hasCase
    val hasDualPods: Boolean get() = model.features.hasDualPods
    val hasEarDetection: Boolean get() = model.features.hasEarDetection
    val hasAncControl: Boolean get() = model.features.hasAncControl
    val hasAdaptiveAudioNoise: Boolean get() = model.features.hasAdaptiveAudioNoise
    val hasDualMicrophone: Boolean get() = ble is HasDualMicrophone
    val hasDynamicEndOfCharge: Boolean get() = model.features.hasDynamicEndOfCharge
    val hasHeadTracking: Boolean get() = model.features.hasHeadTracking

    // Signal / timing
    val seenLastAt: Instant?
        get() = listOfNotNull(ble?.seenLastAt, aap?.lastMessageAt, cached?.lastSeenAt).maxOrNull()
    val seenFirstAt: Instant? get() = ble?.seenFirstAt
    val signalQuality: Float
        get() {
            val bleQuality = ble?.signalQuality ?: 0f
            return (bleQuality + computeAapBoost(SystemTimeSource.now())).coerceAtMost(1f)
        }

    /**
     * Quality value for the signal bar display. Prefers live BLE RSSI; when BLE is absent
     * (common for a device that's actively connected to us via classic BT — we stop receiving
     * its BLE advertisements), falls back to a full-bars constant as long as AAP is READY.
     *
     * Note: we don't try to graduate this off AAP message age. The AirPods only push messages
     * on state changes (battery %, ear detection, setting toggles, user taps). A user quietly
     * listening to music can go minutes without any AAP traffic, which is still a perfectly
     * healthy connection. A quiet channel is not a weak channel.
     */
    val rssiQuality: Float
        get() {
            ble?.rssiQuality?.let { return it }
            val state = aap ?: return 0f
            return if (state.connectionState == AapPodState.ConnectionState.READY) 1.0f else 0f
        }

    val rssi: Int get() = ble?.rssi ?: 0

    /** Snapshot of connection-related state for badges and bars. */
    val connectionState: ConnectionState
        get() = ConnectionState(
            hasBleData = ble != null,
            bleKeyState = bleKeyState,
            isAapConnected = isAapConnected,
            rssiQuality = rssiQuality,
        )

    internal fun computeAapBoost(now: Instant): Float {
        val state = aap ?: return 0f
        if (state.connectionState != AapPodState.ConnectionState.READY) return 0.05f
        val lastMessage = state.lastMessageAt ?: return 0.05f
        val ageSeconds = Duration.between(lastMessage, now).seconds
        return when {
            ageSeconds < 0 -> 0.05f   // future timestamp (defensive)
            ageSeconds < 10 -> 0.15f  // fresh
            ageSeconds < 30 -> 0.10f  // warm
            else -> 0.05f             // stale
        }
    }

    // Battery — AAP preferred, BLE fallback, then cached. Returns BATTERY_UNKNOWN (-1f)
    // for unknown to keep the type primitive; this is the boundary that previously emitted
    // Float? and triggered Android 10 ART JIT crashes via R8-merged unbox call sites.
    val batteryLeft: Float
        get() = batteryLeftReading?.percent ?: BATTERY_UNKNOWN

    val batteryRight: Float
        get() = batteryRightReading?.percent ?: BATTERY_UNKNOWN

    val batteryCase: Float
        get() = batteryCaseReading?.percent ?: BATTERY_UNKNOWN

    val batteryHeadset: Float
        get() = batteryHeadsetReading?.percent ?: BATTERY_UNKNOWN

    /** True when at least one displayed battery value was filled from cache (not live). */
    val isBatteryCached: Boolean
        get() = allBatteryReadings.any { it.isHistorical }

    /** Oldest per-slot timestamp among battery values that fell through to cache. Null if all live. */
    val cachedBatteryAt: Instant?
        get() = allBatteryReadings
            .filter { it.isHistorical }
            .mapNotNull { it.sampledAt }
            .minOrNull()

    // Charging — AAP preferred, BLE fallback, then cached. The cached fallback only applies while
    // the device is live (connected): charging is a real-time claim ("power is flowing now") that
    // we can't stand behind once the device is out of range, so we suppress it after full
    // disconnect rather than showing a frozen charging state on the dimmed "cached N ago" card.
    // The raw charging bits are still persisted in `cached` for callers that want the last-known
    // value directly (device.cached?.is…Charging).
    val isLeftPodCharging: Boolean?
        get() = aap?.isLeftCharging ?: (ble as? HasChargeDetectionDual)?.isLeftPodCharging ?: cached?.isLeftCharging?.takeIf { isLive }

    val isRightPodCharging: Boolean?
        get() = aap?.isRightCharging ?: (ble as? HasChargeDetectionDual)?.isRightPodCharging ?: cached?.isRightCharging?.takeIf { isLive }

    val isCaseCharging: Boolean?
        get() = aap?.isCaseCharging ?: (ble as? HasCase)?.isCaseCharging ?: cached?.isCaseCharging?.takeIf { isLive }

    val isHeadsetBeingCharged: Boolean?
        get() = aap?.isHeadsetCharging ?: (ble as? HasChargeDetection)?.isHeadsetBeingCharged ?: cached?.isHeadsetCharging?.takeIf { isLive }

    // Full per-slot charging state — AAP only (BLE + cache don't carry CHARGING_OPTIMIZED).
    // Null means "no live AAP reading", which lets callers avoid showing a stale Optimized chip
    // after the device went out of range. Existing isLeftCharging/etc. remain the Boolean
    // collapse of CHARGING + CHARGING_OPTIMIZED for everyone who just cares "is it charging".
    val leftPodChargingState: AapPodState.ChargingState? get() = aap?.leftChargingState
    val rightPodChargingState: AapPodState.ChargingState? get() = aap?.rightChargingState
    val caseChargingState: AapPodState.ChargingState? get() = aap?.caseChargingState
    val headsetChargingState: AapPodState.ChargingState? get() = aap?.headsetChargingState

    // Resolved primary pod: AAP cmd 0x08 preferred, BLE bit 5 fallback.
    private val resolvedPrimaryPod: DualBlePodSnapshot.Pod?
        get() = aap?.aapPrimaryPod?.pod?.let { aapPod ->
            when (aapPod) {
                AapSetting.PrimaryPod.Pod.LEFT -> DualBlePodSnapshot.Pod.LEFT
                AapSetting.PrimaryPod.Pod.RIGHT -> DualBlePodSnapshot.Pod.RIGHT
            }
        } ?: (ble as? DualApplePods)?.primaryPod

    private fun AapSetting.EarDetection.PodPlacement.isInEar(): Boolean =
        this == AapSetting.EarDetection.PodPlacement.IN_EAR

    private fun AapSetting.EarDetection.samePlacementInEarOrNull(): Boolean? =
        if (primaryPod == secondaryPod) primaryPod.isInEar() else null

    // Ear detection — AAP preferred (lower latency), BLE fallback.
    // AAP reports primary/secondary; resolvedPrimaryPod tells us which physical pod is primary.
    val isLeftInEar: Boolean?
        get() {
            val earDetection = aap?.aapEarDetection
            val primary = resolvedPrimaryPod
            if (earDetection != null) {
                if (primary != null) {
                    return if (primary == DualBlePodSnapshot.Pod.LEFT) {
                        earDetection.primaryPod.isInEar()
                    } else {
                        earDetection.secondaryPod.isInEar()
                    }
                }
                earDetection.samePlacementInEarOrNull()?.let { return it }
            }
            return (ble as? HasEarDetectionDual)?.isLeftPodInEar
        }

    val isRightInEar: Boolean?
        get() {
            val earDetection = aap?.aapEarDetection
            val primary = resolvedPrimaryPod
            if (earDetection != null) {
                if (primary != null) {
                    return if (primary == DualBlePodSnapshot.Pod.RIGHT) {
                        earDetection.primaryPod.isInEar()
                    } else {
                        earDetection.secondaryPod.isInEar()
                    }
                }
                earDetection.samePlacementInEarOrNull()?.let { return it }
            }
            return (ble as? HasEarDetectionDual)?.isRightPodInEar
        }

    val isBeingWorn: Boolean?
        get() {
            val earDetection = aap?.aapEarDetection
            if (earDetection != null) {
                return earDetection.primaryPod == AapSetting.EarDetection.PodPlacement.IN_EAR
                    && earDetection.secondaryPod == AapSetting.EarDetection.PodPlacement.IN_EAR
            }
            return (ble as? HasEarDetection)?.isBeingWorn
        }

    val isEitherPodInEar: Boolean?
        get() = aap?.isEitherPodInEar ?: (ble as? HasEarDetectionDual)?.isEitherPodInEar

    /**
     * True when ear detection comes from a live AAP reading. The BLE ear-detection bits are
     * unreliable for pods resting in the case (they report phantom "in ear" and disagree
     * between the two pods' advertisements), so consumers that must not act on a false "worn"
     * gate on this.
     */
    val hasAapEarDetection: Boolean get() = aap?.aapEarDetection != null

    val caseLidState: DualApplePods.LidState?
        get() = (ble as? DualApplePods)?.caseLidState

    /**
     * True when the last BLE frame says the lid is shut *and* both pods are still inside: a sealed
     * case. Nothing the user is wearing can be in there, so a system audio connection in this state
     * is a phantom (auto-connect attempt, stack reconnect, half-open link) — not something to
     * pop up battery for, and not something worth requesting a connection for either.
     *
     * BLE-only knowledge: a cache-only or AAP-only device cannot be classified, so it reports false
     * and never suppresses anything on its own.
     */
    val isCaseSealed: Boolean
        get() {
            val dual = ble as? DualApplePods ?: return false
            return dual.caseLidState == DualApplePods.LidState.CLOSED && dual.areBothPodsInCase
        }

    // Microphone — AAP preferred (from primary pod identity), BLE fallback
    val isLeftPodMicrophone: Boolean?
        get() {
            aap?.aapPrimaryPod?.let { return it.pod == AapSetting.PrimaryPod.Pod.LEFT }
            return (ble as? HasDualMicrophone)?.isLeftPodMicrophone
        }

    val isRightPodMicrophone: Boolean?
        get() {
            aap?.aapPrimaryPod?.let { return it.pod == AapSetting.PrimaryPod.Pod.RIGHT }
            return (ble as? HasDualMicrophone)?.isRightPodMicrophone
        }

    // Icons / labels. Unified Pro 3 artwork is a display choice; model identity is unchanged.
    val iconRes: Int get() = model.artwork.popupLeft

    val leftPodIcon: Int get() = model.artwork.left

    val rightPodIcon: Int get() = model.artwork.right

    val caseIcon: Int get() = model.artwork.case

    val matchReason: AppleFactory.MatchReason?
        get() = (ble?.meta as? ApplePods.AppleMeta)?.matchReason

    fun getLabel(context: Context): String = ble?.getLabel(context) ?: model.label

    // Debug
    val rawDataHex: List<String> get() = ble?.rawDataHex ?: emptyList()

    // AAP controls
    val ancMode: AapSetting.AncMode?
        get() = aap?.setting()

    val pendingAncMode: AapSetting.AncMode.Value?
        get() = aap?.pendingAncMode

    val customEq: AapSetting.CustomEq?
        get() = aap?.setting()

    val pendingCustomEq: AapSetting.CustomEq?
        get() = aap?.pendingCustomEq

    val customEqUnconfirmed: AapSetting.CustomEq?
        get() = aap?.customEqUnconfirmed

    val hasPendingSettings: Boolean?
        get() = aap?.hasPendingSettings

    val conversationalAwareness: AapSetting.ConversationalAwareness?
        get() = aap?.setting()

    val toneVolume: AapSetting.ToneVolume?
        get() = aap?.setting()

    val personalizedVolume: AapSetting.PersonalizedVolume?
        get() = aap?.setting()

    val volumeSwipe: AapSetting.VolumeSwipe?
        get() = aap?.setting()

    val ncWithOneAirPod: AapSetting.NcWithOneAirPod?
        get() = aap?.setting()

    val adaptiveAudioNoise: AapSetting.AdaptiveAudioNoise?
        get() = aap?.setting()
            ?: profileAdaptiveNoiseLevel?.let { AapSetting.AdaptiveAudioNoise(level = it) }

    val pressSpeed: AapSetting.PressSpeed?
        get() = aap?.setting()

    val pressHoldDuration: AapSetting.PressHoldDuration?
        get() = aap?.setting()

    val volumeSwipeLength: AapSetting.VolumeSwipeLength?
        get() = aap?.setting()

    val endCallMuteMic: AapSetting.EndCallMuteMic?
        get() = aap?.setting()

    val microphoneMode: AapSetting.MicrophoneMode?
        get() = aap?.setting()

    val earDetectionEnabled: AapSetting.EarDetectionEnabled?
        get() = aap?.setting()

    val listeningModeCycle: AapSetting.ListeningModeCycle?
        get() = aap?.setting()
            ?: profileLastRequestedListeningModeCycleMask?.let { AapSetting.ListeningModeCycle(modeMask = it) }

    val allowOffOption: AapSetting.AllowOffOption?
        get() = aap?.setting()
            ?: profileLearnedAllowOffEnabled?.let { AapSetting.AllowOffOption(enabled = it) }

    val stemConfig: AapSetting.StemConfig?
        get() = aap?.setting()

    val sleepDetection: AapSetting.SleepDetection?
        get() = aap?.setting()

    val dynamicEndOfCharge: AapSetting.DynamicEndOfCharge?
        get() = aap?.setting()

    val connectedDevices: AapSetting.ConnectedDevices?
        get() = aap?.setting()

    val audioSource: AapSetting.AudioSource?
        get() = aap?.setting()

    val pmeConfig: AapSetting.PmeConfig?
        get() = aap?.setting()

    val deviceInfo: AapDeviceInfo?
        get() = aap?.deviceInfo ?: cached?.deviceInfo

    val isAapConnected: Boolean get() = aap != null

    val isAapReady: Boolean get() = aap?.connectionState == AapPodState.ConnectionState.READY

    /** Latest transport failure reason while AAP is not READY; [AapFailureReason.NONE] once READY. */
    val aapFailureReason: AapFailureReason
        get() = if (isAapReady) AapFailureReason.NONE else (aapDiagnostic?.failureReason ?: AapFailureReason.NONE)

    /** True when background AAP auto-reconnect has tripped its circuit breaker for this session. */
    val isAapCircuitBroken: Boolean
        get() = !isAapReady && (aapDiagnostic?.circuitBroken == true)

    /** Firmware-level determination for Custom EQ (`0x63`). */
    val customEqFirmwareSupport: AapDeviceInfo.CustomEqFirmwareSupport
        get() = when {
            customEq != null -> AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
            deviceInfo != null -> deviceInfo!!.evaluateCustomEqFirmwareSupport(hasReceivedCustomEqReport = false)
            else -> AapDeviceInfo.CustomEqFirmwareSupport.UNKNOWN
        }

    /** Layered Custom EQ availability combining model, phone transport, and earbud firmware. */
    val customEqSupport: CustomEqSupport
        get() = when {
            !model.features.hasCustomEq -> CustomEqSupport.MODEL_UNSUPPORTED
            isAapReady -> when {
                customEq != null -> CustomEqSupport.SUPPORTED
                customEqFirmwareSupport == AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE ->
                    CustomEqSupport.OLD_FIRMWARE
                else -> CustomEqSupport.SUPPORTED
            }
            aapFailureReason.isPhoneStackUnsupported -> CustomEqSupport.PHONE_STACK_UNSUPPORTED
            aapFailureReason.isChannelContention -> CustomEqSupport.CHANNEL_OCCUPIED
            customEqFirmwareSupport == AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE ->
                CustomEqSupport.OLD_FIRMWARE
            else -> CustomEqSupport.AWAITING_AAP
        }

    /**
     * Where the advanced-control (AAP) channel currently stands. Kept separate from [isLive] so the
     * UI can say "connected, channel not ready yet" instead of claiming the pods are offline — or
     * blaming the phone's hardware for a channel that is still being recovered.
     */
    val aapStage: AapStage
        get() {
            val state = aap
            return when {
                state == null -> if (isSystemConnected) AapStage.NO_SESSION else AapStage.NOT_CONNECTED
                state.connectionState == AapPodState.ConnectionState.READY -> AapStage.READY
                state.connectionState == AapPodState.ConnectionState.HANDSHAKING -> AapStage.HANDSHAKING
                state.connectionState == AapPodState.ConnectionState.CONNECTING -> AapStage.OPENING
                else -> if (isSystemConnected) AapStage.NO_SESSION else AapStage.NOT_CONNECTED
            }
        }

    /**
     * Badge key state for the overview card. Profile-stored keys are the source of truth while
     * the device is live: a profile that has an IRK (and optionally ENC) keeps showing those
     * icons whether the current scan happens to include a fresh BLE advertisement or not. For
     * anonymous BLE pods (no profile), we still derive the state from the live scan result.
     */
    val bleKeyState: BleKeyState
        get() {
            if (!isLive) return BleKeyState.NONE
            if (profileKeyState != BleKeyState.NONE) return profileKeyState
            val applePod = ble as? ApplePods ?: return BleKeyState.NONE
            if (!applePod.meta.isIRKMatch) return BleKeyState.NONE
            return if (applePod.payload.private != null) BleKeyState.IRK_AND_ENCRYPTED else BleKeyState.IRK_ONLY
        }
}

enum class BleKeyState { NONE, IRK_ONLY, IRK_AND_ENCRYPTED }

/** Recovery stage of the advanced-control channel; see [PodDevice.aapStage]. */
enum class AapStage {
    /** Channel is usable. */
    READY,

    /** Socket is being opened. */
    OPENING,

    /** Socket is open, handshake not finished. */
    HANDSHAKING,

    /** The system reports the pods connected, but no AAP session exists (recovering or failed). */
    NO_SESSION,

    /** No system connection at all. */
    NOT_CONNECTED,
}

data class ConnectionState(
    val hasBleData: Boolean,
    val bleKeyState: BleKeyState,
    val isAapConnected: Boolean,
    val rssiQuality: Float,
)

/** High-level availability classification for the 3-band Custom EQ feature. */
enum class CustomEqSupport {
    /** Ready for user edits and apply attempts. */
    SUPPORTED,

    /** Hardware model does not support Custom EQ. */
    MODEL_UNSUPPORTED,

    /** Phone Bluetooth stack cannot establish the AAP control channel. */
    PHONE_STACK_UNSUPPORTED,

    /** Phone system earbud manager is occupying the AAP control channel. */
    CHANNEL_OCCUPIED,

    /** Earbud firmware is an older build that ignores Custom EQ writes. */
    OLD_FIRMWARE,

    /** Capable model, waiting for the AAP control channel to connect. */
    AWAITING_AAP,
}
