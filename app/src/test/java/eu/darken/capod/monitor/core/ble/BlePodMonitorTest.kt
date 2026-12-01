package eu.darken.capod.monitor.core.ble

import android.bluetooth.le.ScanFilter
import io.mockk.mockkConstructor
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.BleScanResult
import eu.darken.capod.common.bluetooth.BleScanException
import eu.darken.capod.common.bluetooth.BleScanner
import eu.darken.capod.common.bluetooth.BluetoothManager2
import eu.darken.capod.common.bluetooth.BluetoothDevice2
import eu.darken.capod.profiles.core.AppleDeviceProfile
import eu.darken.capod.common.bluetooth.ScannerMode
import eu.darken.capod.common.permissions.Permission
import eu.darken.capod.main.core.GeneralSettings
import eu.darken.capod.main.core.PermissionTool
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.ble.BlePodSnapshot
import eu.darken.capod.pods.core.apple.ble.PodFactory
import eu.darken.capod.pods.core.apple.ble.devices.ApplePods
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods
import eu.darken.capod.pods.core.apple.ble.protocol.ProximityPairing
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.TestTimeSource
import testhelpers.datastore.FakeDataStoreValue

class BlePodMonitorTest : BaseTest() {
    @Test
    fun `troubleshooting can scan when paired device is connected`() = runTest {
        mockkConstructor(ScanFilter.Builder::class)
        every { anyConstructed<ScanFilter.Builder>().build() } returns mockk()
        val connected = MutableStateFlow(listOf(BluetoothDevice2(ADDRESS_X, "Pods", java.time.Instant.EPOCH)))
        val profiles = MutableStateFlow(listOf(AppleDeviceProfile(label = "Pods", address = ADDRESS_X)))
        var starts = 0
        val fixture = createFixture(connected = connected, profileState = profiles) {
            starts++
            flow<Collection<BleScanResult>> { awaitCancellation() }
        }
        backgroundScope.launch { fixture.monitor.devices.collect {} }
        runCurrent()
        // onStart may briefly open a scan before connection state is delivered.
        val before = starts
        fixture.monitor.setUnfilteredOverride(true)
        advanceTimeBy(1_001); runCurrent()
        (starts > before) shouldBe true
    }
    @Test
    fun `scan keeps running while the audio connection has no control channel`() = runTest {
        val connected = MutableStateFlow<List<BluetoothDevice2>>(emptyList())
        val profiles = MutableStateFlow(listOf(AppleDeviceProfile(label = "Pods", address = ADDRESS_X)))
        var starts = 0
        var stops = 0
        val fixture = createFixture(connected = connected, profileState = profiles) {
            starts++
            flow<Collection<BleScanResult>> { try { awaitCancellation() } finally { stops++ } }
        }
        backgroundScope.launch { fixture.monitor.devices.collect {} }
        runCurrent()
        starts shouldBe 1

        // A2DP says "connected" but AAP never reached READY: stopping the scan here is what left the
        // app with neither channel ("plays music, PodTide goes offline").
        connected.value = listOf(BluetoothDevice2(ADDRESS_X, "Pods", java.time.Instant.EPOCH))
        runCurrent()
        stops shouldBe 0
        starts shouldBe 1
    }

    @Test
    fun `scan stops only once the control channel is ready and resumes after disconnect`() = runTest {
        val connected = MutableStateFlow<List<BluetoothDevice2>>(emptyList())
        val profiles = MutableStateFlow(listOf(AppleDeviceProfile(label = "Pods", address = ADDRESS_X)))
        val aapStates = MutableStateFlow<Map<String, AapPodState>>(emptyMap())
        var starts = 0
        var stops = 0
        val fixture = createFixture(
            connected = connected,
            profileState = profiles,
            aapStates = aapStates,
        ) {
            starts++
            flow<Collection<BleScanResult>> { try { awaitCancellation() } finally { stops++ } }
        }
        backgroundScope.launch { fixture.monitor.devices.collect {} }
        runCurrent()
        starts shouldBe 1

        connected.value = listOf(BluetoothDevice2(ADDRESS_X, "Pods", java.time.Instant.EPOCH))
        runCurrent()
        stops shouldBe 0

        aapStates.value = mapOf(ADDRESS_X to AapPodState(connectionState = AapPodState.ConnectionState.READY))
        runCurrent()
        stops shouldBe 1

        connected.value = emptyList()
        runCurrent()
        starts shouldBe 2
    }

    @Test
    fun `scan security exception emits empty devices and rechecks permissions`() = runTest {
        val fixture = createFixture {
            flow<Collection<BleScanResult>> { throw SecurityException("scan denied") }
        }

        fixture.monitor.devices.drop(1).first() shouldBe emptyList()

        verify(exactly = 1) { fixture.permissionTool.recheck() }
        verify(exactly = 1) {
            fixture.bleScanner.scan(
                filters = any(),
                filterPolicy = any(),
                scannerMode = any(),
                disableOffloadFiltering = any(),
                disableOffloadBatching = any(),
                disableDirectScanCallback = any(),
            )
        }
    }

    @Test
    fun `non security scan failure retries`() = runTest {
        var attempts = 0
        val fixture = createFixture {
            attempts += 1
            if (attempts == 1) {
                flow<Collection<BleScanResult>> { throw IllegalStateException("temporary scanner failure") }
            } else {
                flowOf(emptyList())
            }
        }

        fixture.monitor.devices.drop(1).first() shouldBe emptyList()

        attempts shouldBe 2
        verify(exactly = 0) { fixture.permissionTool.recheck() }
        verify(exactly = 2) {
            fixture.bleScanner.scan(
                filters = any(),
                filterPolicy = any(),
                scannerMode = any(),
                disableOffloadFiltering = any(),
                disableOffloadBatching = any(),
                disableDirectScanCallback = any(),
            )
        }
    }

    @Test
    fun `rate limited scan waits for cooldown then retries without reopening activity`() = runTest {
        var attempts = 0
        val fixture = createFixture {
            attempts++
            if (attempts == 1) flow { throw BleScanException(6) }
            else flow { emit(emptyList<BleScanResult>()); awaitCancellation() }
        }
        backgroundScope.launch { fixture.monitor.devices.collect {} }
        runCurrent()
        attempts shouldBe 1
        advanceTimeBy(29_999); runCurrent()
        attempts shouldBe 1
        advanceTimeBy(1); runCurrent()
        attempts shouldBe 2
    }

    @Test
    fun `temporary permission scan error retries even if permission flow does not change`() = runTest {
        var attempts = 0
        val fixture = createFixture {
            attempts++
            if (attempts == 1) flow { throw SecurityException("temporary scanner denial") }
            else flow { emit(emptyList<BleScanResult>()); awaitCancellation() }
        }
        backgroundScope.launch { fixture.monitor.devices.collect {} }
        runCurrent()
        attempts shouldBe 1
        advanceTimeBy(3_000); runCurrent()
        attempts shouldBe 2
    }

    @Test
    fun `address moving to another identity evicts the old identity`() = runTest {
        val harness = createScanHarness()
        val podA = harness.pod(address = ADDRESS_X)
        val podB = harness.pod(address = ADDRESS_X)

        harness.scan(podA) shouldBe listOf(podA)
        harness.scan(podB) shouldBe listOf(podB)
        harness.scan() shouldBe listOf(podB)
    }

    @Test
    fun `address moving to a case context identity still evicts the old identity`() = runTest {
        val harness = createScanHarness()
        val idB = BlePodSnapshot.Id()
        val podA = harness.pod(address = ADDRESS_X)
        val podBCase = harness.pod(address = ADDRESS_Y, id = idB, caseContext = true)
        val podBNoCase = harness.pod(address = ADDRESS_X, id = idB, caseContext = false)

        harness.scan(podA, podBCase) shouldContainExactlyInAnyOrder listOf(podA, podBCase)
        harness.scan(podBNoCase) shouldBe listOf(podBCase)
    }

    @Test
    fun `address moving to another identity within one batch keeps only the new identity`() = runTest {
        val harness = createScanHarness()
        val podA = harness.pod(address = ADDRESS_X)
        val podB = harness.pod(address = ADDRESS_X)

        harness.scan(podA, podB) shouldBe listOf(podB)
    }

    @Test
    fun `identity with a different address is kept`() = runTest {
        val harness = createScanHarness()
        val podA = harness.pod(address = ADDRESS_Y)
        val podB = harness.pod(address = ADDRESS_X)

        harness.scan(podA) shouldBe listOf(podA)
        harness.scan(podB) shouldContainExactlyInAnyOrder listOf(podA, podB)
    }

    @Test
    fun `late older case frame cannot replace newer lid state in monitor cache`() = runTest {
        val harness = createScanHarness()
        val id = BlePodSnapshot.Id()
        val latest = harness.pod(address = ADDRESS_X, id = id, caseContext = false, ageSeconds = 1)
        val delayed = harness.pod(address = ADDRESS_X, id = id, caseContext = true, ageSeconds = 10)
        harness.scan(latest) shouldBe listOf(latest)
        harness.scan(delayed) shouldBe listOf(latest)
        harness.scan() shouldBe listOf(latest)
    }

    @Test
    fun `invalid native case frame cannot replace a measured snapshot`() = runTest {
        val harness = createScanHarness()
        val id = BlePodSnapshot.Id()
        val measured = harness.pod(address = ADDRESS_X, id = id, ageSeconds = 1)
        val invalid = harness.pod(address = ADDRESS_X, id = id, caseContext = true, nativeTimestampNanos = 0L)
        harness.scan(measured) shouldBe listOf(measured)
        harness.scan(invalid) shouldBe listOf(measured)
    }

    @Test
    fun `stale case context frame older than preference window yields to newer non-case frame`() = runTest {
        val harness = createScanHarness()
        val id = BlePodSnapshot.Id()
        val staleCase = harness.pod(address = ADDRESS_X, id = id, caseContext = true, ageSeconds = 4)
        val freshNoCase = harness.pod(address = ADDRESS_X, id = id, caseContext = false, ageSeconds = 0)

        harness.scan(staleCase) shouldBe listOf(staleCase)
        harness.scan(freshNoCase) shouldBe listOf(freshNoCase)
    }

    private fun TestScope.createScanHarness(): ScanHarness {
        val batches = Channel<Collection<BleScanResult>>(Channel.UNLIMITED)
        val snapshotsByScan = mutableMapOf<BleScanResult, BlePodSnapshot>()
        val podFactory = mockk<PodFactory>().apply {
            coEvery { createPod(any()) } answers {
                val scanResult = firstArg<BleScanResult>()
                snapshotsByScan[scanResult]?.let { PodFactory.Result(scanResult = scanResult, device = it) }
            }
        }
        val timeSource = TestTimeSource()
        val fixture = createFixture(podFactory = podFactory, timeSource = timeSource) { batches.receiveAsFlow() }

        val emissions = mutableListOf<List<BlePodSnapshot>>()
        backgroundScope.launch { fixture.monitor.devices.collect { emissions.add(it) } }
        runCurrent()

        return ScanHarness(
            testScope = this,
            batches = batches,
            snapshotsByScan = snapshotsByScan,
            emissions = emissions,
            timeSource = timeSource,
        )
    }

    private class ScanHarness(
        private val testScope: TestScope,
        private val batches: Channel<Collection<BleScanResult>>,
        private val snapshotsByScan: MutableMap<BleScanResult, BlePodSnapshot>,
        private val emissions: List<List<BlePodSnapshot>>,
        private val timeSource: TestTimeSource,
    ) {
        private var scanCounter = 0L

        fun pod(
            address: String,
            id: BlePodSnapshot.Id = BlePodSnapshot.Id(),
            caseContext: Boolean = false,
            ageSeconds: Long = 0,
            nativeTimestampNanos: Long? = null,
        ): DualApplePods {
            val nativeAt = nativeTimestampNanos ?: 100_000_000_000L - ageSeconds * 1_000_000_000L
            val authoritative = nativeAt > 0L && nativeAt <= 100_000_000_000L
            val seenAt = if (authoritative) timeSource.now().minusSeconds(ageSeconds) else timeSource.now()
            val scan = BleScanResult(
                receivedAt = timeSource.now(),
                address = address,
                rssi = -50,
                generatedAtNanos = nativeAt,
                manufacturerSpecificData = emptyMap(),
                observedAt = seenAt.takeIf { authoritative },
                observedElapsedRealtimeNanos = nativeAt.takeIf { authoritative },
            )
            return mockk<DualApplePods>(relaxed = true).apply {
                every { identifier } returns id
                every { this@apply.address } returns address
                every { seenLastAt } returns seenAt
                every { scanResult } returns scan
                every { hasCaseContext } returns caseContext
                every { meta } returns ApplePods.AppleMeta()
            }
        }

        fun scan(vararg pods: BlePodSnapshot): List<BlePodSnapshot> {
            val batch = pods.map { pod ->
                scanCounter += 1
                BleScanResult(
                    receivedAt = timeSource.now(),
                    address = "scan-$scanCounter",
                    rssi = -50,
                    generatedAtNanos = scanCounter,
                    manufacturerSpecificData = emptyMap(),
                ).also { snapshotsByScan[it] = pod }
            }
            val emissionsBefore = emissions.size
            batches.trySend(batch)
            testScope.runCurrent()
            emissions.size shouldBe emissionsBefore + 1
            return emissions.last()
        }
    }

    private fun TestScope.createFixture(
        podFactory: PodFactory = mockk(relaxed = true),
        timeSource: TimeSource = TestTimeSource(),
        connected: MutableStateFlow<List<BluetoothDevice2>> = MutableStateFlow(emptyList()),
        profileState: MutableStateFlow<List<AppleDeviceProfile>> = MutableStateFlow(emptyList()),
        aapStates: MutableStateFlow<Map<String, AapPodState>> = MutableStateFlow(emptyMap()),
        scanFlowFactory: () -> Flow<Collection<BleScanResult>>,
    ): Fixture {
        mockkObject(ProximityPairing)
        every { ProximityPairing.getBleScanFilter() } returns emptySet()

        val bleScanner = mockk<BleScanner>().apply {
            every {
                scan(
                    filters = any(),
                    filterPolicy = any(),
                    scannerMode = any(),
                    disableOffloadFiltering = any(),
                    disableOffloadBatching = any(),
                    disableDirectScanCallback = any(),
                )
            } answers { scanFlowFactory() }
        }

        val scanModeController = mockk<BleScanModeController>().apply {
            every { scannerMode } returns MutableStateFlow(ScannerMode.BALANCED)
        }
        val generalSettings = mockk<GeneralSettings>().apply {
            every { isOffloadedBatchingDisabled } returns FakeDataStoreValue(false).mock
            every { isOffloadedFilteringDisabled } returns FakeDataStoreValue(false).mock
            every { useIndirectScanResultCallback } returns FakeDataStoreValue(false).mock
        }
        val permissionTool = mockk<PermissionTool>().apply {
            every { missingScanPermissions } returns MutableStateFlow<Set<Permission>>(emptySet())
            every { recheck() } just Runs
        }
        val bluetoothManager = mockk<BluetoothManager2>().apply {
            every { isBluetoothEnabled } returns MutableStateFlow(true)
            every { connectedDevices } returns connected
        }
        val profilesRepo = mockk<DeviceProfilesRepo>().apply {
            every { profiles } returns profileState
        }
        val aapManager = mockk<AapConnectionManager>().apply {
            every { allStates } returns aapStates
        }
        return Fixture(
            monitor = BlePodMonitor(
                appScope = backgroundScope,
                bleScanner = bleScanner,
                bleScanModeController = scanModeController,
                podFactory = podFactory,
                timeSource = timeSource,
                generalSettings = generalSettings,
                bluetoothManager = bluetoothManager,
                permissionTool = permissionTool,
                profilesRepo = profilesRepo,
                aapManager = aapManager,
            ),
            bleScanner = bleScanner,
            permissionTool = permissionTool,
        )
    }

    private data class Fixture(
        val monitor: BlePodMonitor,
        val bleScanner: BleScanner,
        val permissionTool: PermissionTool,
    )

    companion object {
        private const val ADDRESS_X = "00:11:22:33:44:01"
        private const val ADDRESS_Y = "00:11:22:33:44:02"
    }
}
