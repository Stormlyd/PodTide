package eu.darken.capod.pods.core.apple.aap.engine

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import eu.darken.capod.common.bluetooth.l2cap.L2capSocketFactory
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceProfile
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.TestTimeSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

class AapConnectionHandshakeTest : BaseTest() {

    private val address = "AA:BB:CC:DD:EE:FF"
    private val device = mockk<BluetoothDevice> { every { address } returns this@AapConnectionHandshakeTest.address }

    @Test
    fun `route returning immediate EOF switches to next route and completes staged handshake`() = runBlocking {
        val eofRouteSocket = mockk<BluetoothSocket>(relaxed = true) {
            every { outputStream } returns ByteArrayOutputStream()
            every { inputStream } returns ByteArrayInputStream(byteArrayOf()) // immediate EOF
        }
        val goodWire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_eof", secure = true) { eofRouteSocket },
                L2capSocketFactory.SocketRoute("route_good", secure = true) { goodWire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            firstReadProbeMs = 300L,
            handshakeStepDelayMs = 15L,
            connectResponseWaitMs = 200L,
            resubscribeDelayMs = 5_000L,
            postReadyEqUnlockDelayMs = 20L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            // Queue ConnectResponse + EarDetection so route_good succeeds immediately after Handshake.
            goodWire.receive(byteArrayOf(1, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
            goodWire.receive(byteArrayOf(4, 0, 4, 0, 6, 0, 0, 0))

            connection.connect(scope)

            awaitUntil { connection.state.value.connectionState == AapPodState.ConnectionState.READY }
            awaitUntil { goodWire.writes.any { it.size >= 5 && it[4] == 0x30.toByte() } }
            awaitUntil { goodWire.writes.any { it.size >= 5 && it[4] == 0x29.toByte() } }

            connection.diagnostics.lastRouteName shouldBe "route_good"
            connection.diagnostics.routeAttempts.map { it.routeName to it.outcome } shouldContain ("route_eof" to "eof_on_first_read")

            // Verify lean staged order for H2 ANC model: Handshake -> 0x4D -> 0x0F -> 0x30 (and 0x29 deferred after READY)
            val opcodes = goodWire.writes.map { frame ->
                if (frame.size == 16 && frame[0] == 0x00.toByte()) -1 else frame[4].toInt() and 0xFF
            }
            val idxHandshake = opcodes.indexOf(-1)
            val idxInitExt = opcodes.indexOf(0x4D)
            val idxNotify = opcodes.indexOf(0x0F)
            val idxEqUnlock = opcodes.indexOf(0x29)
            val idxKeys = opcodes.indexOf(0x30)
            (idxHandshake == 0) shouldBe true
            (idxInitExt in (idxHandshake + 1) until idxNotify) shouldBe true
            (idxNotify in (idxInitExt + 1) until idxKeys) shouldBe true
            (idxEqUnlock >= 0) shouldBe true
        } finally {
            connection.disconnect()
            goodWire.end()
            scope.cancel()
        }
    }

    @Test
    fun `non-ANC Gen 4 skips 0x4D InitExt while still sending 0x0F and 0x29`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_good", secure = true) { wire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_GEN4),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            handshakeStepDelayMs = 15L,
            connectResponseWaitMs = 150L,
            resubscribeDelayMs = 5_000L,
            postReadyEqUnlockDelayMs = 20L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            wire.receive(byteArrayOf(1, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
            wire.receive(byteArrayOf(4, 0, 4, 0, 6, 0, 0, 0))

            connection.connect(scope)
            awaitUntil { wire.writes.any { it.size >= 5 && it[4] == 0x30.toByte() } }
            awaitUntil { wire.writes.any { it.size >= 5 && it[4] == 0x29.toByte() } }

            val opcodes = wire.writes.map { frame ->
                if (frame.size == 16 && frame[0] == 0x00.toByte()) -1 else frame[4].toInt() and 0xFF
            }
            opcodes.contains(0x4D) shouldBe false
            opcodes.contains(0x0F) shouldBe true
            opcodes.contains(0x29) shouldBe true
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    @Test
    fun `re-subscribes on the same socket when no data arrives after ConnectResponse`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_good", secure = true) { wire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            handshakeStepDelayMs = 10L,
            connectResponseWaitMs = 100L,
            resubscribeDelayMs = 120L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            // Only ConnectResponse arrives, no battery/settings frames -> triggers same-socket re-subscribe.
            wire.receive(byteArrayOf(1, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))

            connection.connect(scope)
            awaitUntil { wire.writes.count { it.size >= 5 && it[4] == 0x4D.toByte() } >= 2 }

            wire.writes.count { it.size >= 5 && it[4] == 0x4D.toByte() } shouldBe 2
            wire.closeCount.get() shouldBe 0
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    @Test
    fun `send SetCustomEq guarantees 0x29 EQ unlock is sent beforehand`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_good", secure = true) { wire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            handshakeStepDelayMs = 2_000L, // Deliberately slow so handshake hasn't sent 0x29 yet
            connectResponseWaitMs = 2_000L,
            resubscribeDelayMs = 5_000L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            wire.receive(byteArrayOf(4, 0, 4, 0, 6, 0, 0, 0)) // Make session READY immediately
            connection.connect(scope)
            awaitUntil { connection.state.value.connectionState == AapPodState.ConnectionState.READY }

            connection.send(AapCommand.SetCustomEq(AapSetting.CustomEq(2, 60, 50, 40)))

            val opcodes = wire.writes.map { frame ->
                if (frame.size == 16 && frame[0] == 0x00.toByte()) -1 else frame[4].toInt() and 0xFF
            }
            val idxUnlock = opcodes.indexOf(0x29)
            val idxEq = opcodes.indexOf(0x63)
            (idxUnlock >= 0) shouldBe true
            (idxEq > idxUnlock) shouldBe true
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    @Test
    fun `battery present without mode triggers single delayed mode chase and marks exhausted`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_good", secure = true) { wire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            handshakeStepDelayMs = 10L,
            connectResponseWaitMs = 80L,
            firstBatteryCheckMs = 80L,
            secondCheckMs = 80L,
            batteryChaseWaitMs = 80L,
            modeChaseDelayMs = 120L,
            probeWaitMs = 80L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val renewSignals = CopyOnWriteArrayList<AapConnection.SessionRenewSignal>()
        scope.launch { connection.renewSignals.collect { renewSignals += it } }
        try {
            wire.receive(byteArrayOf(1, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
            // Single bud battery (left=80%, right/case missing) — must NOT trigger battery rebuild!
            wire.receive(byteArrayOf(4, 0, 4, 0, 4, 0, 1, 4, 1, 80, 2, 1))

            connection.connect(scope)
            awaitUntil { connection.state.value.telemetry.modeChaseExhausted }

            connection.state.value.hasAnyEarbudBattery shouldBe true
            connection.state.value.telemetry.modeResubscribeCount shouldBe 1
            connection.state.value.telemetry.modeChaseExhausted shouldBe true
            // Missing right bud / case must never trigger a whole-session rebuild.
            renewSignals.isEmpty() shouldBe true
            // Never wrote a guessed ANC mode (opcode 0x09 with control 0x0D).
            wire.writes.none { it.size >= 7 && it[4] == 0x09.toByte() && it[6] == 0x0D.toByte() } shouldBe true
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    @Test
    fun `completely silent channel after ConnectResponse emits SILENT renew signal`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_good", secure = true) { wire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            handshakeStepDelayMs = 10L,
            connectResponseWaitMs = 60L,
            firstBatteryCheckMs = 60L,
            secondCheckMs = 80L,
            resubscribeDelayMs = 60L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val renewSignals = CopyOnWriteArrayList<AapConnection.SessionRenewSignal>()
        scope.launch { connection.renewSignals.collect { renewSignals += it } }
        try {
            wire.receive(byteArrayOf(1, 0, 4, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
            connection.connect(scope)

            awaitUntil { renewSignals.contains(AapConnection.SessionRenewSignal.SILENT) }
            renewSignals shouldContain AapConnection.SessionRenewSignal.SILENT
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    @Test
    fun `probeChannel reports ALIVE when new packet arrives and SILENT when unresponsive`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_good", secure = true) { wire.socket },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_PRO3),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            handshakeStepDelayMs = 10L,
            connectResponseWaitMs = 80L,
            firstBatteryCheckMs = 5_000L,
            modeChaseDelayMs = 5_000L,
            probeWaitMs = 120L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            wire.receive(byteArrayOf(4, 0, 4, 0, 6, 0, 0, 0))
            connection.connect(scope)
            awaitUntil { connection.state.value.connectionState == AapPodState.ConnectionState.READY }

            // No reply -> SILENT
            connection.probeChannel(waitMs = 80L) shouldBe AapConnection.ProbeResult.SILENT

            // Reply arrives during probe -> ALIVE
            scope.launch {
                delay(25L)
                wire.receive(byteArrayOf(4, 0, 4, 0, 4, 0, 1, 4, 1, 88, 2, 1))
            }
            connection.probeChannel(waitMs = 300L) shouldBe AapConnection.ProbeResult.ALIVE
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    @Test
    fun `multi-route connection does not wait a second connectResponseWaitMs after firstReadProbeMs`() = runBlocking {
        val wire = FakeWire()
        val factory = mockk<L2capSocketFactory>(relaxed = true) {
            every { candidateRoutes(any(), any()) } returns listOf(
                L2capSocketFactory.SocketRoute("route_primary", secure = true) { wire.socket },
                L2capSocketFactory.SocketRoute("route_backup", secure = true) { mockk(relaxed = true) },
            )
        }
        val connection = AapConnection(
            device = device,
            profile = AapDeviceProfile.forModel(PodModel.AIRPODS_GEN5),
            socketFactory = factory,
            timeSource = TestTimeSource(),
            firstReadProbeMs = 80L,
            connectResponseWaitMs = 5_000L, // Deliberately huge: must NOT be waited a second time!
            handshakeStepDelayMs = 10L,
            firstBatteryCheckMs = 80L,
            secondCheckMs = 80L,
            resubscribeDelayMs = 80L,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val renewSignals = CopyOnWriteArrayList<AapConnection.SessionRenewSignal>()
        scope.launch { connection.renewSignals.collect { renewSignals += it } }
        try {
            val startMs = System.currentTimeMillis()
            connection.connect(scope)

            // 0x4D InitExt and 0x0F NotificationEnable must arrive well before connectResponseWaitMs (5s).
            withTimeoutOrNull(1_000L) {
                while (wire.writes.none { it.size >= 5 && it[4] == 0x0F.toByte() }) delay(10L)
            }
            val elapsedToNotifyMs = System.currentTimeMillis() - startMs
            wire.writes.any { it.size >= 5 && it[4] == 0x4D.toByte() } shouldBe true
            wire.writes.any { it.size >= 5 && it[4] == 0x0F.toByte() } shouldBe true
            (elapsedToNotifyMs < 1_000L) shouldBe true

            // Staged SILENT renew signal still fires normally.
            awaitUntil { renewSignals.contains(AapConnection.SessionRenewSignal.SILENT) }
            renewSignals shouldContain AapConnection.SessionRenewSignal.SILENT
        } finally {
            connection.disconnect()
            wire.end()
            scope.cancel()
        }
    }

    private suspend fun awaitUntil(predicate: () -> Boolean) {
        withTimeoutOrNull(2500L) {
            while (!predicate()) delay(10L)
        }
    }

    private class FakeWire {
        private val frames = LinkedBlockingQueue<ByteArray>()
        val writes = CopyOnWriteArrayList<List<Byte>>()
        val closeCount = AtomicInteger()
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
            override fun write(b: ByteArray) { writes += b.toList() }
        }
        val socket = mockk<BluetoothSocket>(relaxed = true) {
            every { inputStream } returns input
            every { outputStream } returns output
            every { close() } answers {
                closeCount.incrementAndGet()
                end()
            }
        }
        fun receive(frame: ByteArray) { frames.put(frame) }
        fun end() { frames.put(byteArrayOf()) }
    }
}
