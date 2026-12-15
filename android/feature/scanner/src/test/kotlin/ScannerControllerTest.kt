package app.hamsafar.android.feature.scanner

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Controller read-path tests (§4.6/§4.7): the UI must always see the
 * newest persisted session, and the short-TTL coalescing cache must
 * expire so a newly completed scan becomes visible.
 */
class ScannerControllerTest {

    private fun session(
        id: String,
        status: ScanStatus,
        startedAt: String,
    ) = ScannerSession(
        id = id, deviceId = null, reportType = ScanReportType.HYGIENE,
        status = status, startedAt = startedAt,
    )

    private fun snapshotWithModel(model: String) = ScannerLocalSnapshot(
        device = DeviceSnapshot(model, "Maker", "11", 30, null),
        memory = MemorySnapshot(8_000_000_000L, 4_000_000_000L, null, false),
        coverages = listOf(ScanCoverage("device", CoverageStatus.COMPLETE)),
    )

    private fun deviceModel(state: ScannerSectionState<DeviceUi>): String? =
        (state as? ScannerSectionState.Content)?.value?.device?.model

    @Test
    fun newestSessionWinsIncludingCurrentlyRunning() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        store.saveSession(session("s-old", ScanStatus.COMPLETED, "2026-12-12T00:00:00Z"))
        store.saveLocalSnapshot("s-old", snapshotWithModel("OldModel"))
        store.saveSession(session("s-new", ScanStatus.RUNNING, "2026-12-12T01:00:00Z"))
        store.saveLocalSnapshot("s-new", snapshotWithModel("NewModel"))
        val controller = ScannerController(store) { 0L }

        assertEquals("NewModel", deviceModel(controller.device()))
    }

    @Test
    fun cacheExpiresAfterTtlSoNewScanBecomesVisible() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        store.saveSession(session("s-first", ScanStatus.COMPLETED, "2026-12-12T00:00:00Z"))
        store.saveLocalSnapshot("s-first", snapshotWithModel("First"))
        var now = 1_000L
        val controller = ScannerController(store) { now }

        assertEquals("First", deviceModel(controller.device()))

        // A newer scan completes inside the TTL window: the coalesced
        // cache still serves the previous record (documented bound).
        store.saveSession(session("s-second", ScanStatus.COMPLETED, "2026-12-12T02:00:00Z"))
        store.saveLocalSnapshot("s-second", snapshotWithModel("Second"))
        assertEquals("First", deviceModel(controller.device()))

        // After the TTL the new scan must be visible — a newly
        // completed scan can never look empty forever.
        now += 1_001L
        assertEquals("Second", deviceModel(controller.device()))
    }

    @Test
    fun noSessionYieldsEmptyNotFabricatedContent() = runBlocking {
        val controller = ScannerController(InMemoryScannerLocalStore("account-a")) { 0L }

        assertTrue(controller.overview() is ScannerSectionState.Empty)
        assertTrue(controller.device() is ScannerSectionState.Empty)
        assertTrue(controller.apps() is ScannerSectionState.Empty)
    }
}
