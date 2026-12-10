package eu.darken.capod.xposed

import android.annotation.SuppressLint
import android.os.Build
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Embedded LSPosed module entry point (libxposed API 101).
 *
 * Runs strictly inside `com.android.bluetooth` / `com.google.android.bluetooth` when enabled in
 * LSPosed / Vector. Completely inert on non-rooted or non-LSPosed devices.
 *
 * Responsibilities:
 * 1. Idempotent fallback load of `libpodtide_bt_hook.so` so `l2c_fcr_chk_chan_modes` is hooked in
 *    `libbluetooth_qti.so` / `libbluetooth_jni.so` even if the framework skips `native_init.list`
 *    or packages split APKs. (Does NOT spoof Apple Vendor ID `0x004C`.)
 * 2. Optional HFP `+XAPL=iPhone,<features>` sanitizer on `HeadsetNativeInterface.atResponseString`
 *    to prevent 20-second HFP reconnect loops on AirPods 5 / `9x` firmware.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
class PodTideXposedModule : XposedModule() {

    private val nativeFallbackAttempted = AtomicBoolean(false)
    private val hfpHookInstalled = AtomicBoolean(false)

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        runCatching {
            log(
                Log.INFO,
                TAG,
                "Initialized in process=${param.processName} via $frameworkName ($frameworkVersionCode, API $apiVersion)",
            )
        }
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (param.packageName !in PodTideXaplSanitizer.BLUETOOTH_PACKAGES) return
        runCatching {
            log(Log.INFO, TAG, "onPackageLoaded(${param.packageName}, first=${param.isFirstPackage})")
            ensureNativeHookLoaded()
            installHfpXaplHook(param.defaultClassLoader)
        }.onFailure { e ->
            runCatching { log(Log.WARN, TAG, "onPackageLoaded error in ${param.packageName}: ${e.message}", e) }
        }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName !in PodTideXaplSanitizer.BLUETOOTH_PACKAGES) return
        if (hfpHookInstalled.get()) return
        runCatching {
            installHfpXaplHook(param.classLoader)
        }.onFailure { e ->
            runCatching { log(Log.WARN, TAG, "onPackageReady fallback error: ${e.message}", e) }
        }
    }

    @SuppressLint("UnsafeDynamicallyLoadedCode")
    private fun ensureNativeHookLoaded() {
        if (!nativeFallbackAttempted.compareAndSet(false, true)) return

        val appInfo = runCatching { moduleApplicationInfo }.getOrNull() ?: return
        val abis = Build.SUPPORTED_ABIS.orEmpty().ifEmpty { arrayOf("arm64-v8a") }
        val apkPaths = buildList {
            appInfo.sourceDir?.takeIf { it.isNotBlank() }?.let { add(it) }
            appInfo.splitSourceDirs?.forEach { split ->
                if (split.isNotBlank()) add(split)
            }
        }

        var libraryLoaded = false
        outer@ for (abi in abis) {
            for (apk in apkPaths) {
                val candidate = "$apk!/lib/$abi/$NATIVE_LIB_FILENAME"
                val ok = runCatching {
                    System.load(candidate)
                    true
                }.getOrDefault(false)
                if (ok) {
                    libraryLoaded = true
                    log(Log.INFO, TAG, "Loaded $NATIVE_LIB_FILENAME from $candidate")
                    break@outer
                }
            }
        }

        if (libraryLoaded) {
            val active = runCatching { PodTideNativeHook.ensureHooked() }.getOrDefault(false)
            log(Log.INFO, TAG, "PodTideNativeHook.ensureHooked() -> $active")
        } else {
            log(Log.WARN, TAG, "Could not load $NATIVE_LIB_FILENAME via System.load fallback (relying on native_init)")
        }
    }

    private fun installHfpXaplHook(classLoader: ClassLoader) {
        if (hfpHookInstalled.get()) return

        var hookedMethods = 0
        for (className in HFP_NATIVE_CLASSES) {
            val clazz = runCatching { Class.forName(className, false, classLoader) }.getOrNull() ?: continue
            val methods = clazz.declaredMethods.filter { method ->
                method.name == "atResponseString" &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.parameterTypes.any { it == String::class.java }
            }
            for (method in methods) {
                runCatching {
                    hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val args = chain.args.toTypedArray()
                            var modified = false
                            for (i in args.indices) {
                                val arg = args[i]
                                if (arg is String && arg.contains("+XAPL=", ignoreCase = true)) {
                                    if (isHfpXaplFixEnabled()) {
                                        val sanitized = PodTideXaplSanitizer.sanitizeAtResponse(arg)
                                        if (sanitized != arg) {
                                            args[i] = sanitized
                                            modified = true
                                            log(
                                                Log.INFO,
                                                TAG,
                                                "Sanitized HFP +XAPL response: '$arg' -> '$sanitized'",
                                            )
                                        }
                                    }
                                }
                            }
                            if (modified) chain.proceed(args) else chain.proceed()
                        }
                    hookedMethods++
                    log(Log.INFO, TAG, "Hooked ${clazz.name}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})")
                }.onFailure { e ->
                    log(Log.WARN, TAG, "Failed hooking ${clazz.name}.${method.name}: ${e.message}")
                }
            }
        }

        if (hookedMethods > 0) {
            hfpHookInstalled.set(true)
        }
    }

    private fun isHfpXaplFixEnabled(): Boolean = runCatching {
        getRemotePreferences(PodTideXaplSanitizer.REMOTE_PREFS_GROUP)
            .getBoolean(PodTideXaplSanitizer.PREF_FIX_HFP_XAPL, true)
    }.getOrDefault(true)

    companion object {
        private const val TAG = "PodTideHook"
        private const val NATIVE_LIB_FILENAME = "libpodtide_bt_hook.so"

        private val HFP_NATIVE_CLASSES = listOf(
            "com.android.bluetooth.hfp.HeadsetNativeInterface",
            "com.android.bluetooth.hfp.HeadsetNativeInterfaceImpl",
        )
    }
}
