package eu.darken.capod.common.bluetooth.l2cap

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.os.Build
import android.os.ParcelUuid
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import java.io.File

class L2capSocketFactoryTest : BaseTest() {

    private val device: BluetoothDevice = mockk(relaxed = true)

    @AfterEach
    fun tearDown() {
        HiddenApiBypass.resetForTesting()
    }

    @Test
    fun `candidateRoutes prioritizes 5 secure hidden constructors with Apple UUID before device methods`() {
        val adapter: BluetoothAdapter = mockk(relaxed = true)
        val manager: BluetoothManager = mockk {
            every { this@mockk.adapter } returns adapter
        }
        val factory = L2capSocketFactory(manager)

        val routes = factory.candidateRoutes(device, psm = 0x1001)
        val names = routes.map { it.name }.filterNot { it == L2capSocketFactory.ROUTE_PUBLIC_SOCKET_SETTINGS }

        names shouldContainExactly listOf(
            L2capSocketFactory.ROUTE_CTOR7_ADAPTER_DEVICE,
            L2capSocketFactory.ROUTE_CTOR6_TYPE_FIRST,
            L2capSocketFactory.ROUTE_CTOR6_DEVICE_FIRST,
            L2capSocketFactory.ROUTE_CTOR7_AOSP_FD,
            L2capSocketFactory.ROUTE_CTOR7_DEVICE_FD,
            L2capSocketFactory.ROUTE_CREATE_L2CAP_SECURE,
            L2capSocketFactory.ROUTE_CREATE_L2CAP_INSECURE,
        )
        routes.take(6).all { it.secure } shouldBe true
        routes.first { it.name == L2capSocketFactory.ROUTE_CREATE_L2CAP_INSECURE }.secure shouldBe false
        L2capSocketFactory.APPLE_AAP_UUID_STRING shouldBe "74ec2172-0bad-4d01-8f77-997b2be0722a"
    }

    @Test
    fun `dynamic constructor routes if present sit after createL2capSocket and before createInsecureL2capSocket`() {
        val adapter: BluetoothAdapter = mockk(relaxed = true)
        val manager: BluetoothManager = mockk {
            every { this@mockk.adapter } returns adapter
        }
        val factory = L2capSocketFactory(manager)
        val names = factory.candidateRoutes(device, psm = 0x1001).map { it.name }
        val secureIdx = names.indexOf(L2capSocketFactory.ROUTE_CREATE_L2CAP_SECURE)
        val insecureIdx = names.indexOf(L2capSocketFactory.ROUTE_CREATE_L2CAP_INSECURE)
        (secureIdx in 0 until insecureIdx) shouldBe true
        names.withIndex()
            .filter { it.value.startsWith(L2capSocketFactory.ROUTE_DYNAMIC_PREFIX) }
            .all { it.index in (secureIdx + 1) until insecureIdx } shouldBe true
    }

    @Test
    fun `candidateRoutes skips adapter-first 7-arg constructor when adapter is unavailable`() {
        val factory = L2capSocketFactory()
        val names = factory.candidateRoutes(device, psm = 0x1001)
            .map { it.name }
            .filterNot { it == L2capSocketFactory.ROUTE_PUBLIC_SOCKET_SETTINGS }

        names shouldContainExactly listOf(
            L2capSocketFactory.ROUTE_CTOR6_TYPE_FIRST,
            L2capSocketFactory.ROUTE_CTOR6_DEVICE_FIRST,
            L2capSocketFactory.ROUTE_CTOR7_AOSP_FD,
            L2capSocketFactory.ROUTE_CTOR7_DEVICE_FD,
            L2capSocketFactory.ROUTE_CREATE_L2CAP_SECURE,
            L2capSocketFactory.ROUTE_CREATE_L2CAP_INSECURE,
        )
    }

    @Test
    fun `invalid PSM is rejected`() {
        val factory = L2capSocketFactory()
        shouldThrow<IllegalArgumentException> { factory.candidateRoutes(device, psm = 0) }
        shouldThrow<IllegalArgumentException> { factory.candidateRoutes(device, psm = -1) }
    }

    @Test
    fun `describeSocketConstructors formats declared constructor parameter lists`() {
        val ctor = String::class.java.getDeclaredConstructor(ByteArray::class.java)
        L2capSocketFactory.formatConstructorSignature(ctor) shouldBe "(byte[])"
        val factory = L2capSocketFactory()
        // On JVM android.jar stub, BluetoothSocket may have constructors or return empty without throwing.
        factory.describeSocketConstructors().let { list ->
            (list.isEmpty() || list.all { it.startsWith("(") && it.endsWith(")") }) shouldBe true
        }
    }

    @Test
    fun `dynamic constructor discovery fills Android 17 trailing-int constructor with trailing extras first`() {
        val adapter: BluetoothAdapter = mockk(relaxed = true)
        val uuid: ParcelUuid = mockk(relaxed = true)
        val factory = L2capSocketFactory()

        val specs = factory.buildDynamicConstructorRoutes(
            constructors = FakeAndroid17Socket::class.java.declaredConstructors.toList(),
            adapter = adapter,
            device = device,
            psm = 0x1001,
            parcelUuid = uuid,
        )

        specs shouldHaveSize 2
        specs[0].routeName shouldStartWith L2capSocketFactory.ROUTE_DYNAMIC_PREFIX
        val instance = factory.invokeDynamicConstructor(specs[0]) as FakeAndroid17Socket
        instance.adapter shouldBe adapter
        instance.device shouldBe device
        instance.type shouldBe L2capSocketFactory.TYPE_L2CAP
        instance.auth shouldBe true
        instance.encrypt shouldBe true
        instance.port shouldBe 0x1001
        instance.uuid shouldBe uuid
        instance.dataPath shouldBe 0
        instance.maxPacketSize shouldBe 0
        instance.tag shouldBe null
    }

    @Test
    fun `dynamic constructor discovery prioritizes adjacent fd layout when first two ints are adjacent`() {
        val uuid: ParcelUuid = mockk(relaxed = true)
        val factory = L2capSocketFactory()

        val specs = factory.buildDynamicConstructorRoutes(
            constructors = FakeAdjacentFdSocket::class.java.declaredConstructors.toList(),
            adapter = null,
            device = device,
            psm = 0x1001,
            parcelUuid = uuid,
        )

        specs shouldHaveSize 2
        val instance = factory.invokeDynamicConstructor(specs[0]) as FakeAdjacentFdSocket
        instance.type shouldBe L2capSocketFactory.TYPE_L2CAP
        instance.fd shouldBe -1
        instance.auth shouldBe true
        instance.encrypt shouldBe true
        instance.device shouldBe device
        instance.port shouldBe 0x1001
        instance.uuid shouldBe uuid
        instance.extraFlags shouldBe 0
    }

    @Test
    fun `dynamic constructor discovery skips known signatures, unsupported params, missing adapter, and prioritizes UUID`() {
        val adapter: BluetoothAdapter = mockk(relaxed = true)
        val uuid: ParcelUuid = mockk(relaxed = true)
        val factory = L2capSocketFactory()

        val allCtors = FakeMixedConstructorsSocket::class.java.declaredConstructors.toList()
        val knownSigToSkip = listOf(
            BluetoothDevice::class.java,
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            ParcelUuid::class.java,
        )

        // Without adapter: skips adapter-requiring ctor, skips knownSigToSkip, skips File param, skips 1-int ctor.
        val withoutAdapter = factory.buildDynamicConstructorRoutes(
            constructors = allCtors,
            adapter = null,
            device = device,
            psm = 0x1001,
            parcelUuid = uuid,
            skipSignatures = setOf(knownSigToSkip),
        )
        withoutAdapter shouldHaveSize 2
        // UUID-bearing constructor comes before non-UUID constructor
        val first = factory.invokeDynamicConstructor(withoutAdapter[0]) as FakeMixedConstructorsSocket
        val second = factory.invokeDynamicConstructor(withoutAdapter[1]) as FakeMixedConstructorsSocket
        first.label shouldBe "with_uuid_long"
        second.label shouldBe "without_uuid"

        // With adapter: adapter-bearing UUID ctor is also included and ordered ahead of non-UUID ctors
        val withAdapter = factory.buildDynamicConstructorRoutes(
            constructors = allCtors,
            adapter = adapter,
            device = device,
            psm = 0x1001,
            parcelUuid = uuid,
            skipSignatures = setOf(knownSigToSkip),
        )
        withAdapter shouldHaveSize 3
        val labels = withAdapter.map { (factory.invokeDynamicConstructor(it) as FakeMixedConstructorsSocket).label }
        labels shouldContainExactly listOf("with_uuid_long", "with_adapter_uuid", "without_uuid")
    }

    @Test
    fun `HiddenApiBypass does not cache prefixes when exemption call fails on JVM`() {
        HiddenApiBypass.resetForTesting()
        val result = HiddenApiBypass.ensureBluetoothExempted()
        // On desktop JVM (non-ART), official LSPosed HiddenApiBypass fails cleanly without poisoning the cache.
        result.isFailure shouldBe true
        // Calling a second time still attempts and fails cleanly rather than returning a false cached success.
        HiddenApiBypass.ensureBluetoothExempted().isFailure shouldBe true
    }

    @Test
    fun `HiddenApiBypass caches only after success and treats Android 8 as no-op`() {
        HiddenApiBypass.resetForTesting()
        var callCount = 0
        var lastPrefixes: List<String> = emptyList()
        HiddenApiBypass.sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        HiddenApiBypass.addExemptionsInvoker = { prefixes ->
            callCount++
            lastPrefixes = prefixes.toList()
            false
        }

        // First call returns false -> failure and NOT cached
        HiddenApiBypass.ensureBluetoothExempted().isFailure shouldBe true
        callCount shouldBe 1
        lastPrefixes shouldContainExactly listOf("L")

        // Second call flips to true -> succeeds and caches
        HiddenApiBypass.addExemptionsInvoker = { prefixes ->
            callCount++
            lastPrefixes = prefixes.toList()
            true
        }
        HiddenApiBypass.ensureBluetoothExempted().isSuccess shouldBe true
        callCount shouldBe 2

        // Third call hits cache -> invoker not called again
        HiddenApiBypass.ensureBluetoothExempted().isSuccess shouldBe true
        callCount shouldBe 2

        // Android 8.1 (API 27) succeeds as no-op without calling invoker
        HiddenApiBypass.resetForTesting()
        var oreoCalls = 0
        HiddenApiBypass.sdkIntProvider = { Build.VERSION_CODES.O_MR1 }
        HiddenApiBypass.addExemptionsInvoker = {
            oreoCalls++
            false
        }
        HiddenApiBypass.ensureBluetoothExempted().isSuccess shouldBe true
        oreoCalls shouldBe 0
    }

    private class FakeAndroid17Socket(
        val adapter: BluetoothAdapter,
        val device: BluetoothDevice,
        val type: Int,
        val auth: Boolean,
        val encrypt: Boolean,
        val port: Int,
        val uuid: ParcelUuid?,
        val dataPath: Int,
        val maxPacketSize: Int,
        val tag: String?,
    )

    private class FakeAdjacentFdSocket(
        val type: Int,
        val fd: Int,
        val auth: Boolean,
        val encrypt: Boolean,
        val device: BluetoothDevice,
        val port: Int,
        val uuid: ParcelUuid?,
        val extraFlags: Int,
    )

    private class FakeMixedConstructorsSocket {
        val label: String

        // Already-known signature (to verify deduplication)
        @Suppress("unused")
        constructor(
            device: BluetoothDevice,
            type: Int,
            auth: Boolean,
            encrypt: Boolean,
            port: Int,
            uuid: ParcelUuid?,
        ) {
            label = "known_6_arg"
        }

        // Unsupported param type (File) -> skipped
        @Suppress("unused")
        constructor(
            device: BluetoothDevice,
            type: Int,
            port: Int,
            unsupported: File,
        ) {
            label = "unsupported_file"
        }

        // Only 1 int -> skipped
        @Suppress("unused")
        constructor(
            device: BluetoothDevice,
            port: Int,
            uuid: ParcelUuid?,
        ) {
            label = "only_one_int"
        }

        // No UUID, 2 ints -> lower priority than UUID constructors
        @Suppress("unused")
        constructor(
            device: BluetoothDevice,
            type: Int,
            auth: Boolean,
            encrypt: Boolean,
            port: Int,
        ) {
            label = "without_uuid"
        }

        // With UUID + Long (7 params)
        @Suppress("unused")
        constructor(
            device: BluetoothDevice,
            type: Int,
            auth: Boolean,
            encrypt: Boolean,
            port: Int,
            uuid: ParcelUuid?,
            reserved: Long,
        ) {
            label = "with_uuid_long"
        }

        // With Adapter + UUID + extra Boolean (8 params)
        @Suppress("unused")
        constructor(
            adapter: BluetoothAdapter,
            device: BluetoothDevice,
            type: Int,
            auth: Boolean,
            encrypt: Boolean,
            port: Int,
            uuid: ParcelUuid?,
            mitm: Boolean,
        ) {
            label = "with_adapter_uuid"
        }
    }
}
