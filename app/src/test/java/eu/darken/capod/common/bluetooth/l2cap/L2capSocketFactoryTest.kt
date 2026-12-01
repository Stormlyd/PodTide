package eu.darken.capod.common.bluetooth.l2cap

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class L2capSocketFactoryTest : BaseTest() {

    private val device: BluetoothDevice = mockk(relaxed = true)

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
    fun `HiddenApiBypass does not cache prefixes when exemption call fails on JVM`() {
        HiddenApiBypass.resetForTesting()
        val result = HiddenApiBypass.ensureBluetoothExempted()
        // On desktop JVM (non-ART), VMRuntime is absent so exemption returns failure without poisoning the cache.
        result.isFailure shouldBe true
        // Calling a second time still attempts and fails cleanly rather than returning a false cached success.
        HiddenApiBypass.ensureBluetoothExempted().isFailure shouldBe true
    }
}
