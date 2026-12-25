package eu.darken.capod.common.bluetooth.l2cap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.os.ParcelUuid
import eu.darken.capod.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import java.io.IOException
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Creates BR/EDR L2CAP sockets for connecting to AirPods AAP (PSM 0x1001).
 *
 * Route priority (secure + Apple AAP SDP UUID first, matching GreenPods / LibrePods / podlink / AirPords):
 * 1. 7-arg hidden BluetoothSocket ctor (Android 16 QPR3 / Android 17):
 *    `(BluetoothAdapter, BluetoothDevice, TYPE_L2CAP, auth=true, encrypt=true, psm, uuid)`
 * 2. 6-arg hidden BluetoothSocket ctor:
 *    `(TYPE_L2CAP, auth=true, encrypt=true, BluetoothDevice, psm, uuid)`
 * 3. 6-arg device-first hidden BluetoothSocket ctor:
 *    `(BluetoothDevice, TYPE_L2CAP, auth=true, encrypt=true, psm, uuid)`
 * 4. 7-arg classic AOSP hidden BluetoothSocket ctor (fd = -1):
 *    `(TYPE_L2CAP, fd=-1, auth=true, encrypt=true, BluetoothDevice, psm, uuid)`
 * 5. 7-arg device-first hidden BluetoothSocket ctor (fd = -1):
 *    `(BluetoothDevice, TYPE_L2CAP, fd=-1, auth=true, encrypt=true, psm, uuid)`
 * 6. Hidden `BluetoothDevice.createL2capSocket(psm)` (secure)
 * 6b. Dynamic hidden BluetoothSocket constructor discovery (for Android 17+ / custom OEM ROMs
 *    that add extra trailing parameters such as dataPath / maxPacketSize / flags)
 * 7. Hidden `BluetoothDevice.createInsecureL2capSocket(psm)` (insecure fallback)
 * 8. Public `BluetoothSocketSettings` API (only when PSM <= 255 or class is available)
 */
@Singleton
@SuppressLint("MissingPermission")
open class L2capSocketFactory private constructor(
    private val bluetoothManager: BluetoothManager?,
    @Suppress("UNUSED_PARAMETER") marker: Unit,
) {

    @Inject
    constructor(bluetoothManager: BluetoothManager) : this(bluetoothManager, Unit)

    /** Fallback constructor for standalone debug PoC activities and unit tests. */
    constructor() : this(null, Unit)

    data class SocketRoute(
        val name: String,
        val secure: Boolean,
        val create: () -> BluetoothSocket,
    )

    /** Per-address memory of the last route that reached AAP READY, promoted to first priority. */
    private val preferredRoutesByAddress = ConcurrentHashMap<String, String>()

    open fun rememberSuccessfulRoute(address: String?, routeName: String) {
        val key = address?.takeIf { it.isNotBlank() }?.uppercase() ?: return
        preferredRoutesByAddress[key] = routeName
        log(TAG, VERBOSE) { "Remembered successful L2CAP route '$routeName' for $key" }
    }

    internal fun clearRememberedRoutes() {
        preferredRoutesByAddress.clear()
    }

    open fun candidateRoutes(device: BluetoothDevice, psm: Int): List<SocketRoute> {
        require(psm > 0) { "Invalid PSM: $psm" }
        val adapter = bluetoothManager?.adapter
        val parcelUuid = runCatching { ParcelUuid(APPLE_AAP_UUID) }.getOrNull()

        val knownSignatures = mutableSetOf<List<Class<*>>>()
        val ordered = buildList {
            // 1-5. Known secure BluetoothSocket hidden constructors carrying Apple's AAP SDP UUID.
            if (adapter != null) {
                val sig1 = listOf(
                    BluetoothAdapter::class.java,
                    BluetoothDevice::class.java,
                    Int::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                    ParcelUuid::class.java,
                )
                knownSignatures += sig1
                add(
                    SocketRoute(ROUTE_CTOR7_ADAPTER_DEVICE, secure = true) {
                        invokeHiddenConstructor(
                            paramTypes = sig1.toTypedArray(),
                            args = arrayOf(adapter, device, TYPE_L2CAP, true, true, psm, parcelUuid),
                            routeName = ROUTE_CTOR7_ADAPTER_DEVICE,
                        )
                    }
                )
            }
            val sig2 = listOf(
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType!!,
                ParcelUuid::class.java,
            )
            knownSignatures += sig2
            add(
                SocketRoute(ROUTE_CTOR6_TYPE_FIRST, secure = true) {
                    invokeHiddenConstructor(
                        paramTypes = sig2.toTypedArray(),
                        args = arrayOf(TYPE_L2CAP, true, true, device, psm, parcelUuid),
                        routeName = ROUTE_CTOR6_TYPE_FIRST,
                    )
                }
            )
            val sig3 = listOf(
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                ParcelUuid::class.java,
            )
            knownSignatures += sig3
            add(
                SocketRoute(ROUTE_CTOR6_DEVICE_FIRST, secure = true) {
                    invokeHiddenConstructor(
                        paramTypes = sig3.toTypedArray(),
                        args = arrayOf(device, TYPE_L2CAP, true, true, psm, parcelUuid),
                        routeName = ROUTE_CTOR6_DEVICE_FIRST,
                    )
                }
            )
            val sig4 = listOf(
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType!!,
                ParcelUuid::class.java,
            )
            knownSignatures += sig4
            add(
                SocketRoute(ROUTE_CTOR7_AOSP_FD, secure = true) {
                    invokeHiddenConstructor(
                        paramTypes = sig4.toTypedArray(),
                        args = arrayOf(TYPE_L2CAP, UNBOUND_FD, true, true, device, psm, parcelUuid),
                        routeName = ROUTE_CTOR7_AOSP_FD,
                    )
                }
            )
            val sig5 = listOf(
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                ParcelUuid::class.java,
            )
            knownSignatures += sig5
            add(
                SocketRoute(ROUTE_CTOR7_DEVICE_FD, secure = true) {
                    invokeHiddenConstructor(
                        paramTypes = sig5.toTypedArray(),
                        args = arrayOf(device, TYPE_L2CAP, UNBOUND_FD, true, true, psm, parcelUuid),
                        routeName = ROUTE_CTOR7_DEVICE_FD,
                    )
                }
            )

            // 6. Hidden BluetoothDevice.createL2capSocket(psm) — secure BR/EDR L2CAP
            add(
                SocketRoute(ROUTE_CREATE_L2CAP_SECURE, secure = true) {
                    createViaHiddenMethod(device, psm, secure = true)
                }
            )

            // 6b. Dynamic hidden BluetoothSocket constructor fallback for new Android 17+ / OEM signatures.
            // Placed after createL2capSocket (matching AirPords) so unknown ROM constructors never stall
            // known-good devices, while still preceding insecure fallback and memorizing winning routes.
            addAll(
                discoverDynamicBluetoothSocketRoutes(
                    adapter = adapter,
                    device = device,
                    psm = psm,
                    parcelUuid = parcelUuid,
                    skipSignatures = knownSignatures,
                )
            )

            // 7. Hidden BluetoothDevice.createInsecureL2capSocket(psm) — insecure fallback
            add(
                SocketRoute(ROUTE_CREATE_L2CAP_INSECURE, secure = false) {
                    createViaHiddenMethod(device, psm, secure = false)
                }
            )

            // 8. Public BluetoothSocketSettings API (only attempt when PSM <= 255 or supported by ROM)
            if (psm <= 255 || hasPublicSocketSettingsApi()) {
                add(
                    SocketRoute(ROUTE_PUBLIC_SOCKET_SETTINGS, secure = true) {
                        tryPublicApi(device, psm, secure = true)
                            ?: throw NoSuchMethodException("BluetoothSocketSettings unavailable for psm=$psm")
                    }
                )
            }
        }

        val preferred = runCatching { device.address }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.uppercase()
            ?.let { preferredRoutesByAddress[it] }
            ?: return ordered

        val preferredIndex = ordered.indexOfFirst { it.name == preferred }
        if (preferredIndex <= 0) return ordered
        return buildList(ordered.size) {
            add(ordered[preferredIndex])
            ordered.forEachIndexed { idx, route ->
                if (idx != preferredIndex) add(route)
            }
        }
    }

    private fun discoverDynamicBluetoothSocketRoutes(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        psm: Int,
        parcelUuid: ParcelUuid?,
        skipSignatures: Set<List<Class<*>>>,
    ): List<SocketRoute> {
        HiddenApiBypass.ensureBluetoothExempted()
        val constructors = runCatching {
            BluetoothSocket::class.java.declaredConstructors.toList()
        }.onFailure { e ->
            log(TAG, VERBOSE) { "Dynamic BluetoothSocket constructor scan skipped: ${e::class.simpleName}: ${e.message}" }
        }.getOrDefault(emptyList())

        return buildDynamicConstructorRoutes(
            constructors = constructors,
            adapter = adapter,
            device = device,
            psm = psm,
            parcelUuid = parcelUuid,
            skipSignatures = skipSignatures,
        ).map { spec ->
            SocketRoute(name = spec.routeName, secure = true) {
                invokeDynamicConstructor(spec) as BluetoothSocket
            }
        }
    }

    internal data class DynamicConstructorSpec(
        val routeName: String,
        val constructor: Constructor<*>,
        val args: Array<Any?>,
    )

    internal fun buildDynamicConstructorRoutes(
        constructors: List<Constructor<*>>,
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        psm: Int,
        parcelUuid: ParcelUuid?,
        skipSignatures: Set<List<Class<*>>> = emptySet(),
    ): List<DynamicConstructorSpec> {
        val sorted = constructors
            .filter { ctor ->
                val types = ctor.parameterTypes.toList()
                BluetoothDevice::class.java in types && types !in skipSignatures
            }
            .sortedWith(
                compareBy<Constructor<*>>(
                    { ctor -> if (ParcelUuid::class.java in ctor.parameterTypes) 0 else 1 },
                    { ctor -> ctor.parameterCount },
                    { ctor -> formatConstructorSignature(ctor) },
                )
            )

        val result = mutableListOf<DynamicConstructorSpec>()
        for (ctor in sorted) {
            val fillings = intFillingsFor(ctor, psm)
            for (ints in fillings) {
                val args = buildDynamicArgs(
                    ctor = ctor,
                    adapter = adapter,
                    device = device,
                    parcelUuid = parcelUuid,
                    ints = ints,
                ) ?: continue
                val routeName = formatDynamicRouteName(ctor, ints)
                result += DynamicConstructorSpec(
                    routeName = routeName,
                    constructor = ctor,
                    args = args,
                )
            }
        }
        return result
    }

    internal fun invokeDynamicConstructor(spec: DynamicConstructorSpec): Any {
        HiddenApiBypass.ensureBluetoothExempted()
        return try {
            spec.constructor.isAccessible = true
            spec.constructor.newInstance(*spec.args)
        } catch (e: InvocationTargetException) {
            throw e.cause ?: IOException("${spec.routeName} failed", e)
        } catch (e: SecurityException) {
            throw e
        } catch (e: ReflectiveOperationException) {
            throw e
        }
    }

    /**
     * Collects all declared [BluetoothSocket] constructor parameter signatures on this ROM
     * for diagnostic reporting when L2CAP socket creation fails.
     */
    open fun describeSocketConstructors(): List<String> {
        HiddenApiBypass.ensureBluetoothExempted()
        return runCatching {
            BluetoothSocket::class.java.declaredConstructors.map { ctor ->
                formatConstructorSignature(ctor)
            }
        }.onFailure { e ->
            log(TAG, WARN) { "Failed to inspect BluetoothSocket constructors: ${e.message}" }
        }.getOrDefault(emptyList())
    }

    /**
     * Legacy single-socket convenience entry point. Tries [candidateRoutes] in priority order
     * and returns the first successfully constructed [BluetoothSocket].
     */
    open fun createSocket(device: BluetoothDevice, psm: Int): BluetoothSocket {
        require(psm > 0) { "Invalid PSM: $psm" }
        var lastError: Throwable? = null
        for (route in candidateRoutes(device, psm)) {
            try {
                val sock = route.create()
                log(TAG, VERBOSE) { "Socket created via route=${route.name}" }
                return sock
            } catch (e: SecurityException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                log(TAG, VERBOSE) { "Route ${route.name} failed during create: ${e::class.simpleName}: ${e.message}" }
            }
        }
        val ctors = describeSocketConstructors()
        log(TAG, WARN) { "All L2CAP socket creation routes failed for psm=$psm; declaredCtors=$ctors" }
        when (lastError) {
            is IOException -> throw lastError
            is NoSuchMethodException -> throw lastError
            else -> throw IOException("Failed to create L2CAP socket for psm=$psm", lastError)
        }
    }

    /**
     * Legacy helper returning the first secure socket route if available.
     */
    open fun createSecureSocket(device: BluetoothDevice, psm: Int): BluetoothSocket? {
        require(psm > 0) { "Invalid PSM: $psm" }
        for (route in candidateRoutes(device, psm).filter { it.secure }) {
            try {
                return route.create()
            } catch (e: SecurityException) {
                throw e
            } catch (e: Throwable) {
                log(TAG, VERBOSE) { "Secure route ${route.name} unavailable: ${e.message}" }
            }
        }
        return null
    }

    private fun invokeHiddenConstructor(
        paramTypes: Array<Class<*>>,
        args: Array<Any?>,
        routeName: String,
    ): BluetoothSocket {
        HiddenApiBypass.ensureBluetoothExempted()
        return try {
            val ctor = BluetoothSocket::class.java.getDeclaredConstructor(*paramTypes)
            ctor.isAccessible = true
            ctor.newInstance(*args) as BluetoothSocket
        } catch (e: InvocationTargetException) {
            throw e.cause ?: IOException("$routeName failed", e)
        } catch (e: SecurityException) {
            throw e
        } catch (e: NoSuchMethodException) {
            throw e
        } catch (e: ReflectiveOperationException) {
            throw e
        }
    }

    @SuppressLint("SoonBlockedPrivateApi")
    private fun createViaHiddenMethod(device: BluetoothDevice, psm: Int, secure: Boolean): BluetoothSocket {
        HiddenApiBypass.ensureBluetoothExempted()
        val methodName = if (secure) "createL2capSocket" else "createInsecureL2capSocket"
        return try {
            val method = BluetoothDevice::class.java.getDeclaredMethod(
                methodName,
                Int::class.javaPrimitiveType,
            )
            method.isAccessible = true
            method.invoke(device, psm) as BluetoothSocket
        } catch (e: InvocationTargetException) {
            throw e.cause ?: IOException("$methodName failed", e)
        } catch (e: NoSuchMethodException) {
            throw e
        } catch (e: SecurityException) {
            throw e
        } catch (e: ReflectiveOperationException) {
            throw e
        }
    }

    private fun hasPublicSocketSettingsApi(): Boolean = runCatching {
        Class.forName("android.bluetooth.BluetoothSocketSettings")
        true
    }.getOrDefault(false)

    private fun tryPublicApi(device: BluetoothDevice, psm: Int, secure: Boolean = true): BluetoothSocket? {
        return try {
            val settingsClass = Class.forName("android.bluetooth.BluetoothSocketSettings")
            val builderClass = Class.forName("android.bluetooth.BluetoothSocketSettings\$Builder")

            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.getMethod("setSocketType", Int::class.javaPrimitiveType).invoke(builder, TYPE_L2CAP)
            builderClass.getMethod("setL2capPsm", Int::class.javaPrimitiveType).invoke(builder, psm)
            builderClass.getMethod("setAuthenticationRequired", Boolean::class.javaPrimitiveType).invoke(builder, secure)
            builderClass.getMethod("setEncryptionRequired", Boolean::class.javaPrimitiveType).invoke(builder, secure)
            val settings = builderClass.getMethod("build").invoke(builder)

            val createMethod = BluetoothDevice::class.java.getMethod("createUsingSocketSettings", settingsClass)
            createMethod.invoke(device, settings) as BluetoothSocket
        } catch (_: ClassNotFoundException) {
            null
        } catch (e: Exception) {
            val cause = if (e is InvocationTargetException) e.cause ?: e else e
            when (cause) {
                is IllegalArgumentException -> throw cause
                is SecurityException -> throw cause
                else -> {
                    log(TAG, VERBOSE) { "BluetoothSocketSettings failed: ${cause::class.simpleName}: ${cause.message}" }
                    null
                }
            }
        }
    }

    companion object {
        private val TAG = logTag("L2capSocketFactory")
        const val TYPE_L2CAP = 3
        private const val UNBOUND_FD = -1
        const val APPLE_AAP_UUID_STRING = "74ec2172-0bad-4d01-8f77-997b2be0722a"
        val APPLE_AAP_UUID: UUID = UUID.fromString(APPLE_AAP_UUID_STRING)

        const val ROUTE_CTOR7_ADAPTER_DEVICE = "ctor7_adapter_device_l2cap_uuid"
        const val ROUTE_CTOR6_TYPE_FIRST = "ctor6_type_first_l2cap_uuid"
        const val ROUTE_CTOR6_DEVICE_FIRST = "ctor6_device_first_l2cap_uuid"
        const val ROUTE_CTOR7_AOSP_FD = "ctor7_aosp_fd_l2cap_uuid"
        const val ROUTE_CTOR7_DEVICE_FD = "ctor7_device_fd_l2cap_uuid"
        const val ROUTE_DYNAMIC_PREFIX = "dynamic_ctor_"
        const val ROUTE_CREATE_L2CAP_SECURE = "createL2capSocket"
        const val ROUTE_CREATE_L2CAP_INSECURE = "createInsecureL2capSocket"
        const val ROUTE_PUBLIC_SOCKET_SETTINGS = "BluetoothSocketSettings"

        internal fun formatConstructorSignature(ctor: Constructor<*>): String =
            ctor.parameterTypes.joinToString(prefix = "(", postfix = ")") { it.simpleName }

        internal fun formatDynamicRouteName(ctor: Constructor<*>, ints: List<Int>): String =
            "${ROUTE_DYNAMIC_PREFIX}${formatConstructorSignature(ctor)}_ints_${ints.joinToString("_")}"

        /**
         * Generates ordered candidate `int` fillings for unknown/future `BluetoothSocket` constructors:
         * - 2 ints: `[TYPE_L2CAP, psm]`
         * - >=3 ints: tries both classic `(type, fd=-1, ..., port, ...)` and modern
         *   `(..., type, ..., port, ..., dataPath=0, maxPacketSize=0, ...)` layouts, prioritizing
         *   the fd=-1 variant when the first two `int` parameters are adjacent.
         */
        internal fun intFillingsFor(ctor: Constructor<*>, psm: Int): List<List<Int>> {
            val intIndices = ctor.parameterTypes.mapIndexedNotNull { index, type ->
                index.takeIf { type == Int::class.javaPrimitiveType }
            }
            val n = intIndices.size
            if (n < 2) return emptyList()
            if (n == 2) return listOf(listOf(TYPE_L2CAP, psm))

            val withFd = listOf(TYPE_L2CAP, UNBOUND_FD, psm) + List(n - 3) { 0 }
            val trailingExtras = listOf(TYPE_L2CAP, psm) + List(n - 2) { 0 }
            val hasAdjacentFirstTwoInts = intIndices[1] == intIndices[0] + 1
            return if (hasAdjacentFirstTwoInts) {
                listOf(withFd, trailingExtras)
            } else {
                listOf(trailingExtras, withFd)
            }
        }

        internal fun buildDynamicArgs(
            ctor: Constructor<*>,
            adapter: BluetoothAdapter?,
            device: BluetoothDevice,
            parcelUuid: ParcelUuid?,
            ints: List<Int>,
        ): Array<Any?>? {
            var intIdx = 0
            var boolIdx = 0
            val bools = listOf(true, true, false, false) // auth, encrypt, mitm, min16DigitPin
            return Array(ctor.parameterCount) { i ->
                when (ctor.parameterTypes[i]) {
                    BluetoothAdapter::class.java -> adapter ?: return null
                    BluetoothDevice::class.java -> device
                    ParcelUuid::class.java -> parcelUuid
                    Int::class.javaPrimitiveType -> ints.getOrElse(intIdx++) { 0 }
                    Boolean::class.javaPrimitiveType -> bools.getOrElse(boolIdx++) { false }
                    Long::class.javaPrimitiveType -> 0L
                    String::class.java -> null
                    else -> return null
                }
            }
        }
    }
}
