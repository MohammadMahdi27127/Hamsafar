package app.hamsafar.android.feature.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure UI-state mapper tests (Phase 7 completion, B.12): every
 * section distinguishes Loading/Empty/Content(+limitations)/
 * PermissionRequired/Unsupported, and degraded scans stay partial.
 */
class ScannerUiMapperTest {

    private val session = ScannerSession(
        id = "s1", deviceId = "11111111-1111-1111-1111-111111111111",
        reportType = ScanReportType.HYGIENE, status = ScanStatus.PARTIAL,
    )
    private val degraded = listOf(
        ScanCoverage("usage", CoverageStatus.UNAVAILABLE, "permission_required"),
        ScanCoverage("media_files", CoverageStatus.UNAVAILABLE, "permission_required"),
    )
    private val snapshot = ScannerLocalSnapshot(
        device = DeviceSnapshot("Pixel", "Google", "14", 34, "2024-06-01"),
        memory = MemorySnapshot(8_000L, 4_000L, 512L, false),
        volumes = listOf(VolumeSnapshot("internal", 100L, 7L)),
        visibleApps = listOf(AppSummary("com.example.alpha", "Alpha", "1.0")),
        coverages = degraded,
    )

    @Test
    fun overviewDistinguishesLoadingEmptyAndContent() {
        assertTrue(
            ScannerUiMapper.overview(null, emptyList(), emptyList(), emptyList(), 0, true)
                is ScannerSectionState.Loading
        )
        assertTrue(
            ScannerUiMapper.overview(null, emptyList(), emptyList(), emptyList(), 0, false)
                is ScannerSectionState.Empty
        )
        val content = ScannerUiMapper.overview(
            session, emptyList(), emptyList(), degraded, pendingSyncCount = 2, isLoading = false,
        ) as ScannerSectionState.Content<OverviewUi>
        assertEquals(ScanStatus.PARTIAL, content.value.status)
        assertEquals(2, content.value.pendingSyncCount)
        assertTrue(content.limitations.any { it.startsWith("usage") })
    }

    @Test
    fun storageRequiresMediaPermissionState() {
        val state = ScannerUiMapper.storage(session, snapshot, emptyList(), isLoading = false)
        assertTrue(state is ScannerSectionState.PermissionRequired)
        assertEquals("media_files", (state as ScannerSectionState.PermissionRequired).area)
    }

    @Test
    fun accessSurfacesPermissionStates() {
        val states = listOf(
            ScannerPermissionState("usage", "permission_required", "permission_required", 1L),
            ScannerPermissionState("media_files", "available", null, 1L),
        )
        val content = ScannerUiMapper.access(session, states, isLoading = false)
            as ScannerSectionState.Content<AccessUi>
        assertEquals("permission_required", content.value.usageState?.state)
        assertEquals("available", content.value.mediaState?.state)
    }

    @Test
    fun deviceUnsupportedWhenPlatformWithheldEverything() {
        val empty = ScannerLocalSnapshot(
            coverages = listOf(ScanCoverage("device", CoverageStatus.UNAVAILABLE)),
        )
        val state = ScannerUiMapper.device(session, empty, isLoading = false)
        assertTrue(state is ScannerSectionState.Unsupported)
    }

    @Test
    fun findingsEmptyIsContentWithLimitationsNotSuccessClaim() {
        val content = ScannerUiMapper.findings(
            session, emptyList(), degraded, isLoading = false,
        ) as ScannerSectionState.Content<FindingsUi>
        assertTrue(content.value.items.isEmpty())
        assertTrue(content.limitations.isNotEmpty())
    }
}
