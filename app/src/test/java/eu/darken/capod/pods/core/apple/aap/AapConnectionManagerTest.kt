package eu.darken.capod.pods.core.apple.aap

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.l2cap.L2capSocketFactory
import eu.darken.capod.common.debug.logging.Logging
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.engine.AapConnection
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceProfile
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.TestTimeSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AapConnectionManagerTest : BaseTest() {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var socketFactory: L2capSocketFactory
    private lateinit var manager: AapConnectionManager
    private val timeSource: TimeSource = TestTimeSource()

    private val testAddress = "AA:BB:CC:DD:EE:FF"
    private val testDevice: BluetoothDevice = mockk(relaxed = true) {
        every { address } returns testAddress
    }

    @BeforeEach
    fun setup() {
        socketFactory = mockk(relaxed = true)
        manager = AapConnectionManager(
            socketFactory = socketFactory,
            scope = testScope,
            timeSource = timeSource,
        )
    }

    @Nested
    inner class InitialState {
        @Test
        fun `allStates starts empty`() = testScope.runTest {
            manager.allStates.value.shouldBeEmpty()
        }
    }

    @Nested
    inner class SendCommand {
        @Test
        fun `sendCommand throws when not connected`() = testScope.runTest {
            shouldThrow<IllegalStateException> {
                manager.sendCommand(testAddress, AapCommand.SetAncMode(AapSetting.AncMode.Value.ON))
            }
        }
    }

    @Nested
    inner class Disconnect {
        @Test
        fun `disconnect on unknown address is no-op`() = testScope.runTest {
            manager.disconnect(testAddress)
            manager.allStates.value.shouldBeEmpty()
        }
    }

    @Nested
    inner class Connect {
        @Test
        fun `connect failure cleans up state`() = testScope.runTest {
            every { socketFactory.createSocket(any(), any()) } throws IOException("Connection refused")

            shouldThrow<IOException> {
                manager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
            }

            manager.allStates.value.shouldBeEmpty()
        }

        @Test
        fun `connect timeout closes in-flight socket and allows reconnect`() = testScope.runTest {
            val closeCalled = CountDownLatch(1)
            val closeCalls = AtomicInteger(0)
            val blockingSocket = mockk<BluetoothSocket>(relaxed = true) {
                every { connect() } answers {
                    closeCalled.await(1, TimeUnit.SECONDS)
                    throw IOException("closed")
                }
                every { close() } answers {
                    closeCalls.incrementAndGet()
                    closeCalled.countDown()
                }
            }
            val reconnectSocket = mockk<BluetoothSocket>(relaxed = true) {
                every { outputStream } returns ByteArrayOutputStream()
                every { inputStream } returns ByteArrayInputStream(byteArrayOf())
            }
            every { socketFactory.createSocket(any(), any()) } returnsMany listOf(blockingSocket, reconnectSocket)
            val connection = AapConnection(
                device = testDevice,
                profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
                socketFactory = socketFactory,
                timeSource = timeSource,
                connectTimeout = 50.milliseconds,
            )

            shouldThrow<TimeoutCancellationException> {
                connection.connect(testScope)
            }

            closeCalled.await(1, TimeUnit.SECONDS) shouldBe true
            closeCalls.get() shouldBe 1
            connection.state.value.connectionState shouldBe AapPodState.ConnectionState.DISCONNECTED

            connection.connect(testScope)
            advanceUntilIdle()
        }

        @Test
        fun `handshake timeout disconnects a silent session`() = runBlocking {
            // Socket connects and the handshake is sent, but the peer never replies: read() blocks
            // until the socket is closed. The handshake watchdog must time out and tear the session
            // down. This exercises real dispatchers + a real socket close, so it runs on REAL time
            // with generous bounds — mixing runTest's virtual time with Dispatchers.IO made it flaky.
            val readBlocked = CountDownLatch(1)
            val closeCalls = AtomicInteger(0)
            val blockingInput = object : InputStream() {
                // Block well past the test's own wait so the watchdog (not a read self-timeout) is
                // always what ends the read.
                override fun read(): Int {
                    readBlocked.await(30, TimeUnit.SECONDS)
                    return -1
                }

                override fun read(b: ByteArray): Int {
                    readBlocked.await(30, TimeUnit.SECONDS)
                    return -1
                }
            }
            val silentSocket = mockk<BluetoothSocket>(relaxed = true) {
                every { connect() } just Runs
                every { outputStream } returns ByteArrayOutputStream()
                every { inputStream } returns blockingInput
                every { close() } answers {
                    closeCalls.incrementAndGet()
                    readBlocked.countDown()
                }
            }
            every { socketFactory.createSocket(any(), any()) } returns silentSocket
            val connection = AapConnection(
                device = testDevice,
                profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
                socketFactory = socketFactory,
                timeSource = timeSource,
                connectTimeout = 1.seconds,
                handshakeTimeout = 200.milliseconds,
            )

            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            try {
                connection.connect(scope)

                // DISCONNECTED is published after the single teardown owner closes the socket.
                withTimeout(15.seconds) {
                    connection.state.first { it.connectionState == AapPodState.ConnectionState.DISCONNECTED }
                }
                closeCalls.get() shouldBe 1
            } finally {
                readBlocked.countDown()
                scope.cancel()
            }
        }

        @Test
        fun `unparseable frame is logged with its raw bytes`() = runBlocking {
            val captured = CopyOnWriteArrayList<Pair<Logging.Priority, String>>()
            val frameLogged = CountDownLatch(1)
            val capturingLogger = object : Logging.Logger {
                override fun log(
                    priority: Logging.Priority,
                    tag: String,
                    message: String,
                    metaData: Map<String, Any>?,
                ) {
                    captured.add(priority to message)
                    if (message.startsWith("Unparseable AAP frame")) frameLogged.countDown()
                }
            }
            // ConnectResponse header, but far shorter than the 18 bytes AapPacket.parse requires
            val socket = mockk<BluetoothSocket>(relaxed = true) {
                every { connect() } just Runs
                every { outputStream } returns ByteArrayOutputStream()
                every { inputStream } returns ByteArrayInputStream(byteArrayOf(0x01, 0x00, 0x04, 0x00, 0x00, 0x00))
            }
            every { socketFactory.createSocket(any(), any()) } returns socket
            val connection = AapConnection(
                device = testDevice,
                profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
                socketFactory = socketFactory,
                timeSource = timeSource,
            )

            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            Logging.install(capturingLogger)
            try {
                connection.connect(scope)
                frameLogged.await(15, TimeUnit.SECONDS) shouldBe true
            } finally {
                Logging.remove(capturingLogger)
                scope.cancel()
            }

            captured.filter { it.second.startsWith("Unparseable AAP frame") } shouldBe listOf(
                Logging.Priority.INFO to "Unparseable AAP frame len=6 raw=01 00 04 00 00 00",
            )
        }

        @Test
        fun `remote disconnect cleans up allStates`() = testScope.runTest {
            // Empty inputStream → readLoop gets -1 immediately → DISCONNECTED
            val socket = mockk<BluetoothSocket>(relaxed = true) {
                every { outputStream } returns ByteArrayOutputStream()
                every { inputStream } returns ByteArrayInputStream(byteArrayOf())
            }
            every { socketFactory.createSocket(any(), any()) } returns socket

            manager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
            advanceUntilIdle()

            // readLoop exited, collector cleaned up
            manager.allStates.value.containsKey(testAddress) shouldBe false
        }

        @Test
        fun `can reconnect after remote disconnect`() = testScope.runTest {
            val socket = mockk<BluetoothSocket>(relaxed = true) {
                every { outputStream } returns ByteArrayOutputStream()
                every { inputStream } returns ByteArrayInputStream(byteArrayOf())
            }
            every { socketFactory.createSocket(any(), any()) } returns socket

            manager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
            advanceUntilIdle()

            // Stale entry should be cleaned up — second connect should not throw "Already connected"
            manager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
            advanceUntilIdle()
        }

        @Test
        fun `SessionTaken suppresses contention banner during first two rebuilds and trips circuit breaker on third`() = runBlocking {
            val wires = listOf(FakeWire(), FakeWire(), FakeWire())
            every { socketFactory.createSocket(any(), any()) } returnsMany wires.map { it.socket }
            val realScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val realManager = AapConnectionManager(
                socketFactory = socketFactory,
                scope = realScope,
                timeSource = timeSource,
            )
            val rebuilds = CopyOnWriteArrayList<AapRebuildRequest>()
            realScope.launch { realManager.rebuildRequests.collect { rebuilds += it } }
            try {
                // 1st SessionTaken -> rebuild #1 granted, NO contention banner or circuit breaker
                realManager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
                wires[0].ready()
                withTimeoutOrNull(2_000L) {
                    while (realManager.allStates.value[testAddress]?.connectionState != AapPodState.ConnectionState.READY) delay(10L)
                }
                wires[0].receive(byteArrayOf(2, 0, 4, 0, 0, 0))
                withTimeoutOrNull(2_000L) {
                    while (rebuilds.size < 1 || realManager.allStates.value.containsKey(testAddress)) delay(10L)
                }
                rebuilds.size shouldBe 1
                rebuilds[0].reason shouldBe AapRenewReason.TAKEN
                rebuilds[0].attemptNumber shouldBe 1
                (realManager.diagnostics.value[testAddress]?.failureReason == AapFailureReason.CHANNEL_CONTENTION) shouldBe false
                (realManager.diagnostics.value[testAddress]?.circuitBroken == true) shouldBe false

                // 2nd SessionTaken -> rebuild #2 granted, still NO contention banner or circuit breaker
                realManager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
                wires[1].ready()
                withTimeoutOrNull(2_000L) {
                    while (realManager.allStates.value[testAddress]?.connectionState != AapPodState.ConnectionState.READY) delay(10L)
                }
                wires[1].receive(byteArrayOf(2, 0, 4, 0, 0, 0))
                withTimeoutOrNull(2_000L) {
                    while (rebuilds.size < 2 || realManager.allStates.value.containsKey(testAddress)) delay(10L)
                }
                rebuilds.size shouldBe 2
                rebuilds[1].reason shouldBe AapRenewReason.TAKEN
                rebuilds[1].attemptNumber shouldBe 2
                (realManager.diagnostics.value[testAddress]?.failureReason == AapFailureReason.CHANNEL_CONTENTION) shouldBe false
                (realManager.diagnostics.value[testAddress]?.circuitBroken == true) shouldBe false

                // 3rd SessionTaken -> budget exhausted, NOW surfaces CHANNEL_CONTENTION + circuitBroken
                realManager.connect(testAddress, testDevice, PodModel.AIRPODS_PRO3)
                wires[2].ready()
                withTimeoutOrNull(2_000L) {
                    while (realManager.allStates.value[testAddress]?.connectionState != AapPodState.ConnectionState.READY) delay(10L)
                }
                wires[2].receive(byteArrayOf(2, 0, 4, 0, 0, 0))
                withTimeoutOrNull(2_000L) {
                    while (realManager.diagnostics.value[testAddress]?.circuitBroken != true) delay(10L)
                }
                rebuilds.size shouldBe 2
                realManager.diagnostics.value[testAddress]?.failureReason shouldBe AapFailureReason.CHANNEL_CONTENTION
                realManager.diagnostics.value[testAddress]?.circuitBroken shouldBe true
            } finally {
                realManager.disconnect(testAddress)
                wires.forEach { it.end() }
                realScope.cancel()
            }
        }
    }

    private class FakeWire {
        private val frames = LinkedBlockingQueue<ByteArray>()
        private val input = object : InputStream() {
            override fun read(): Int = error("frame reads only")
            override fun read(b: ByteArray): Int {
                val frame = frames.take()
                if (frame.isEmpty()) return -1
                frame.copyInto(b)
                return frame.size
            }
        }
        private val output = object : OutputStream() {
            override fun write(b: Int) = error("frame writes only")
            override fun write(b: ByteArray) {}
        }
        val socket = mockk<BluetoothSocket>(relaxed = true) {
            every { inputStream } returns input
            every { outputStream } returns output
            every { close() } answers { end() }
        }
        fun receive(frame: ByteArray) { frames.put(frame) }
        fun end() { frames.put(byteArrayOf()) }
        fun ready() {
            receive(byteArrayOf(1, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
            receive(byteArrayOf(4, 0, 4, 0, 6, 0, 0, 0))
        }
    }
}
