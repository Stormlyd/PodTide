package eu.darken.capod.xposed

import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-side observer for the embedded LSPosed / libxposed service binder.
 *
 * On unrooted or non-LSPosed phones, [XposedServiceHelper.registerListener] never fires and
 * [state] permanently remains [Snapshot] (`isModuleActive = false`) with zero overhead, zero root
 * checks, and zero UI clutter.
 */
@Singleton
class XposedBridgeState internal constructor(
    registerOnStartup: Boolean,
    initialSnapshot: Snapshot = Snapshot(),
) {

    @Inject
    constructor() : this(registerOnStartup = true)

    data class Snapshot(
        val isModuleActive: Boolean = false,
        val frameworkName: String? = null,
        val frameworkVersion: String? = null,
        val apiVersion: Int? = null,
        val scopePackages: Set<String> = emptySet(),
        val hfpXaplFixEnabled: Boolean = true,
    ) {
        val isBluetoothInScope: Boolean
            get() = scopePackages.any { it in PodTideXaplSanitizer.BLUETOOTH_PACKAGES }

        val isBluetoothHookReady: Boolean
            get() = isModuleActive && isBluetoothInScope
    }

    private val _state = MutableStateFlow(initialSnapshot)
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    @Volatile
    private var boundService: XposedService? = null

    init {
        if (registerOnStartup) {
            runCatching {
                XposedServiceHelper.registerListener(
                    object : XposedServiceHelper.OnServiceListener {
                        override fun onServiceBind(service: XposedService) {
                            boundService = service
                            val snap = readSnapshotFromService(service)
                            _state.value = snap
                            log(TAG, INFO) {
                                "LSPosed service bound: framework=${snap.frameworkName} " +
                                    "api=${snap.apiVersion} btInScope=${snap.isBluetoothInScope} " +
                                    "hfpXaplFix=${snap.hfpXaplFixEnabled}"
                            }
                        }

                        override fun onServiceDied(service: XposedService) {
                            if (boundService === service) {
                                boundService = null
                            }
                            _state.update { it.copy(isModuleActive = false) }
                            log(TAG, WARN) { "LSPosed service binder died" }
                        }
                    }
                )
            }.onFailure { e ->
                log(TAG, WARN) { "XposedServiceHelper unavailable on this device: ${e.message}" }
            }
        }
    }

    fun refreshScope() {
        val service = boundService ?: return
        runCatching {
            _state.value = readSnapshotFromService(service)
        }.onFailure { e ->
            log(TAG, WARN) { "refreshScope() failed: ${e.message}" }
        }
    }

    fun setHfpXaplFixEnabled(enabled: Boolean) {
        val service = boundService
        if (service != null) {
            runCatching {
                service.getRemotePreferences(PodTideXaplSanitizer.REMOTE_PREFS_GROUP)
                    .edit()
                    .putBoolean(PodTideXaplSanitizer.PREF_FIX_HFP_XAPL, enabled)
                    .apply()
            }.onFailure { e ->
                log(TAG, WARN) { "Failed persisting $enabled to Xposed remote preferences: ${e.message}" }
            }
        }
        _state.update { it.copy(hfpXaplFixEnabled = enabled) }
    }

    fun requestBluetoothScope() {
        val service = boundService ?: return
        runCatching {
            service.requestScope(
                PodTideXaplSanitizer.BLUETOOTH_PACKAGES.toList(),
                object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(approved: List<String>) {
                        log(TAG, INFO) { "Bluetooth scope approved: $approved" }
                        refreshScope()
                    }

                    override fun onScopeRequestFailed(message: String) {
                        log(TAG, WARN) { "Bluetooth scope request failed: $message" }
                        refreshScope()
                    }
                },
            )
        }.onFailure { e ->
            log(TAG, WARN) { "requestBluetoothScope() failed: ${e.message}" }
        }
    }

    private fun readSnapshotFromService(service: XposedService): Snapshot {
        val scope = runCatching { service.scope.toSet() }.getOrDefault(emptySet())
        val hfpGuard = runCatching {
            service.getRemotePreferences(PodTideXaplSanitizer.REMOTE_PREFS_GROUP)
                .getBoolean(PodTideXaplSanitizer.PREF_FIX_HFP_XAPL, true)
        }.getOrDefault(true)
        return Snapshot(
            isModuleActive = true,
            frameworkName = runCatching { service.frameworkName }.getOrNull(),
            frameworkVersion = runCatching { service.frameworkVersion }.getOrNull(),
            apiVersion = runCatching { service.apiVersion }.getOrNull(),
            scopePackages = scope,
            hfpXaplFixEnabled = hfpGuard,
        )
    }

    companion object {
        private val TAG = logTag("Xposed", "BridgeState")
    }
}
