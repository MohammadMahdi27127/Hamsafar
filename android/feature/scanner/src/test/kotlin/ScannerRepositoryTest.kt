package app.hamsafar.android.feature.scanner

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repository behavior tests (Phase 7 completion): deferred sync,
 * offline outbox, partial/permission-revoked scans, cooperative
 * cancellation, process-death resume idempotency, account isolation
 * and sync-payload privacy. Pure JVM (fake collectors + in-memory
 * store); Room/WorkManager runtime behavior is covered by the
 * architect's Android build validation (no Gradle here).
 */
class ScannerRepositoryTest {

    private class FakeTransport(var fail: Boolean = false) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            return if (fail) {
                AppResult.Failure(AppError("NETWORK", "offline", retryable = true))
            } else {
                AppResult.Success(ApiResponse(200, """{"accepted":1,"rejected":0}"""))
            }
        }
    }

    private fun collectors(
        usageCoverage: ScanCoverage = ScanCoverage("usage", CoverageStatus.COMPLETE),
    ): ScannerCollectors = ScannerCollectors(
        device = DeviceInfoCollector {
            DeviceSnapshot("Model", "Maker", "14", 34, "2024-06-01") to
                ScanCoverage("device", CoverageStatus.COMPLETE)
        },
        memory = MemoryCollector {
            MemorySnapshot(8_000_000_000L, 4_000_000_000L, 1024L, false) to
                ScanCoverage("memory", CoverageStatus.COMPLETE)
        },
        storage = StorageCollector {
            StorageSnapshot(listOf(VolumeSnapshot("internal", 100L, 7L))) to
                ScanCoverage("storage", CoverageStatus.COMPLETE)
        },
        apps = InstalledAppsCollector { _, _ ->
            listOf(
                AppSummary("com.example.alpha", "Alpha", "1.0"),
                AppSummary("com.example.beta", "Beta", "2.0"),
            ) to ScanCoverage("apps", CoverageStatus.COMPLETE)
        },
        permissions = object : AppPermissionsCollector {
            override suspend fun collect(packageName: String) =
                AppPermissionsSnapshot(packageName, listOf("android.permission.CAMERA"), 1) to
                    ScanCoverage("permissions", CoverageStatus.COMPLETE)
            override suspend fun collectForVisibleApps(apps: List<AppSummary>) =
                apps.map { AppPermissionsSnapshot(it.packageName, listOf("android.permission.CAMERA"), 1) }
        },
        usage = UsageStatsCollector { UsageSnapshot(24, emptyList()) to usageCoverage },
        mediaFiles = object : MediaFilesCollector {
            override suspend fun findLarge(minSizeBytes: Long, limit: Int) =
                listOf(
                    FileCandidate(
                        mediaStoreId = 42L, sizeBytes = 2_000_000_000L,
                        modifiedAtEpochMs = 1_699_000_000_000L,
                        localDisplayName = "secret-name.mp4", mimeType = "video/mp4",
                    )
                ) to ScanCoverage("media_files", CoverageStatus.COMPLETE)
            override suspend fun findOld(olderThanEpochMs: Long, limit: Int) =
                emptyList<FileCandidate>() to ScanCoverage("media_files", CoverageStatus.COMPLETE)
        },
        security = SecurityCollector {
            SecurityPosture(34, "2024-06-01", true) to ScanCoverage("security", CoverageStatus.COMPLETE)
        },
    )

    private fun repository(
        store: ScannerLocalStore,
        deviceId: String?,
        transport: HamsafarApiTransport? = null,
        usageCoverage: ScanCoverage = ScanCoverage("usage", CoverageStatus.COMPLETE),
    ) = ScannerRepository(
        store = store,
        collectors = collectors(usageCoverage),
        deviceIdProvider = { deviceId },
        transport = transport,
        clockIso = { "2026-12-12T00:00:00Z" },
        clockEpochMs = { 1_700_000_000_000L },
    )

    @Test
    fun scanWithoutDeviceIdentityStaysLocalUntilRegistration() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val repo = repository(store, deviceId = null)
        val session = repo.runScan(ScanReportType.HYGIENE, sessionId = "s-deferred")

        assertNull(session.deviceId)
        assertTrue(store.pendingSyncs().isEmpty())
        assertEquals(ScanStatus.COMPLETED, session.status)
        assertTrue(store.findingsFor("s-deferred").isNotEmpty())

        val registered = repository(store, deviceId = "11111111-1111-1111-1111-111111111111")
        assertEquals(1, registered.enqueueDeferredSyncs())
        assertEquals(0, registered.enqueueDeferredSyncs())
        val pending = store.pendingSyncs()
        assertEquals(2, pending.size)
        val bodies = pending.joinToString("\n") { it.bodyJson }
        assertFalse(bodies.contains("secret-name.mp4"))
        assertFalse(bodies.contains("mediastore:"))
        assertFalse(bodies.contains("com.example"))
        assertTrue(bodies.contains("11111111-1111-1111-1111-111111111111"))
    }

    @Test
    fun usagePermissionRevokedIsPartialNotCompleted() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val repo = repository(
            store, deviceId = "11111111-1111-1111-1111-111111111111",
            usageCoverage = ScanCoverage("usage", CoverageStatus.UNAVAILABLE, "permission_required"),
        )
        val session = repo.runScan(ScanReportType.HYGIENE, sessionId = "s-partial")

        assertEquals(ScanStatus.PARTIAL, session.status)
        val jobs = store.jobsFor("s-partial")
        assertEquals(
            ScanJobStatus.BLOCKED_BY_PERMISSION,
            jobs.first { it.kind == ScanJobKind.USAGE_ANALYSIS }.status,
        )
        val states = store.permissionStatesFor("s-partial")
        assertEquals(
            "permission_required",
            states.first { it.area == "usage" }.state,
        )
    }

    @Test
    fun offlineOutboxSurvivesAndRetriesInOrder() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val transport = FakeTransport(fail = true)
        val repo = repository(
            store, deviceId = "11111111-1111-1111-1111-111111111111", transport = transport,
        )
        repo.runScan(ScanReportType.STORAGE, sessionId = "s-offline")
        assertEquals(2, store.pendingSyncs().size)

        repo.flushSync()
        assertEquals(2, store.pendingSyncs().size)
        assertEquals(1, store.pendingSyncs().first().attempts)

        transport.fail = false
        val outcome = repo.flushSync()
        assertEquals(ScanSyncOutcome(1, 0), outcome)
        assertTrue(store.pendingSyncs().isEmpty())
        assertEquals("/api/v1/scanner/sessions", transport.requests[1].path)
        assertEquals("/api/v1/scanner/sessions/s-offline/sync", transport.requests[2].path)
    }

    @Test
    fun resumeSameSessionIsIdempotent() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val repo = repository(store, deviceId = "11111111-1111-1111-1111-111111111111")
        val first = repo.runScan(ScanReportType.STORAGE, sessionId = "s-resume")
        val firstFindings = store.findingsFor("s-resume")

        // Simulated worker retry after process death, same session id.
        val second = repo.runScan(ScanReportType.STORAGE, sessionId = "s-resume")
        assertEquals(first.id, second.id)
        assertEquals(firstFindings.map { it.id }, store.findingsFor("s-resume").map { it.id })
        assertEquals(2, store.pendingSyncs().size)
    }

    @Test
    fun cooperativeCancellationMarksSessionAndJobsCancelled() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val repo = repository(store, deviceId = null)
        val session = repo.runScan(
            ScanReportType.HYGIENE, sessionId = "s-cancel", isCancelled = { true },
        )
        assertEquals(ScanStatus.CANCELLED, session.status)
        assertTrue(store.jobsFor("s-cancel").all { it.status == ScanJobStatus.CANCELLED })
        assertTrue(store.findingsFor("s-cancel").isEmpty())
    }

    @Test
    fun accountStoresAreIsolated() = runBlocking {
        val storeA = InMemoryScannerLocalStore("account-a")
        val storeB = InMemoryScannerLocalStore("account-b")
        val repoA = repository(storeA, deviceId = "11111111-1111-1111-1111-111111111111")
        repoA.runScan(ScanReportType.STORAGE, sessionId = "s-shared-id")

        assertEquals("s-shared-id", storeA.session("s-shared-id")?.id)
        assertNull(storeB.session("s-shared-id"))
        assertTrue(storeB.sessions().isEmpty())
        assertTrue(storeB.pendingSyncs().isEmpty())
    }

    @Test
    fun runningSessionIsRecoverableAfterProcessDeath() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        // A session persisted mid-run (process died before completion).
        store.saveSession(
            ScannerSession(
                id = "s-killed", deviceId = null, reportType = ScanReportType.STORAGE,
                status = ScanStatus.RUNNING, startedAt = "2026-12-12T00:00:00Z",
            )
        )
        val repo = repository(store, deviceId = "11111111-1111-1111-1111-111111111111")
        assertEquals(listOf("s-killed"), repo.interruptedSessions().map { it.id })

        val recovered = repo.runScan(ScanReportType.STORAGE, sessionId = "s-killed")
        assertEquals(ScanStatus.COMPLETED, recovered.status)
        assertTrue(repo.interruptedSessions().isEmpty())
    }
}
