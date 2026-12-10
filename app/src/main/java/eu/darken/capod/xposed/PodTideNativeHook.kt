package eu.darken.capod.xposed

/**
 * JNI bridge into `libpodtide_bt_hook.so`.
 *
 * Only invoked inside the hooked system Bluetooth process (`com.android.bluetooth` or
 * `com.google.android.bluetooth`) as an idempotent fallback when [PodTideXposedModule] loads.
 * Never loaded in PodTide's own app process.
 */
internal object PodTideNativeHook {
    @JvmStatic
    external fun ensureHooked(): Boolean
}
