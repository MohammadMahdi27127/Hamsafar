package app.hamsafar.android.feature.scanner

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import kotlinx.coroutines.CancellationException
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

    /** Collectors with invocation counters + failure injection. */
    private class CountingCollectors {
        var deviceCalls = 0
        var memoryCalls = 0
        var securityCalls = 0
        var storageCalls = 0
        var appsCalls = 0
        var usageCalls = 0
        var deviceThrowsCancellation = false
        var securityThrows = false
        var totalApps = 2

        fun build(): ScannerCollectors = ScannerCollectors(
            device = DeviceInfoCollector {
                deviceCalls++
                if (deviceThrowsCancellation) throw CancellationException("cancelled-in-collector")
                DeviceSnapshot("Model", "Maker", "14", 34, "2024-06-01") to
                    ScanCoverage("device", CoverageStatus.COMPLETE)
            },
            memory = MemoryCollector {
                memoryCalls++
                MemorySnapshot(8_000_000_000L, 4_000_000_000L, 1024L, false) to
                    ScanCoverage("memory", CoverageStatus.COMPLETE)
            },
            storage = StorageCollector {
                storageCalls++
                StorageSnapshot(listOf(VolumeSnapshot("internal", 100L, 7L))) to
                    ScanCoverage("storage", CoverageStatus.COMPLETE)
            },
            apps = InstalledAppsCollector { offset, limit ->
                appsCalls++
                val end = minOf(offset + limit, totalApps)
                (offset until end).map { i ->
                    AppSummary("com.example.app$i", "App$i", "1.0")
                } to ScanCoverage("apps", CoverageStatus.COMPLETE)
            },
            permissions = object : AppPermissionsCollector {
                override suspend fun collect(packageName: String) =
                    AppPermissionsSnapshot(packageName, emptyList(), 0) to
                        ScanCoverage("permissions", CoverageStatus.COMPLETE)
                override suspend fun collectForVisibleApps(apps: List<AppSummary>) =
                    apps.map { AppPermissionsSnapshot(it.packageName, emptyList(), 0) }
            },
            usage = UsageStatsCollector {
                usageCalls++
                UsageSnapshot(24, emptyList()) to ScanCoverage("usage", CoverageStatus.COMPLETE)
            },
            mediaFiles = object : MediaFilesCollector {
                override suspend fun findLarge(minSizeBytes: Long, limit: Int) =
                    emptyList<FileCandidate>() to ScanCoverage("media_files", CoverageStatus.COMPLETE)
                override suspend fun findOld(olderThanEpochMs: Long, limit: Int) =
                    emptyList<FileCandidate>() to ScanCoverage("media_files", CoverageStatus.COMPLETE)
            },
            security = SecurityCollector {
                securityCalls++
                if (securityThrows) throw IllegalStateException("boom")
                SecurityPosture(34, "2024-06-01", true) to
                    ScanCoverage("security", CoverageStatus.COMPLETE)
            },
        )

        fun repository(store: ScannerLocalStore) = ScannerRepository(
            store = store,
            collectors = build(),
            deviceIdProvider = { null },
            clockIso = { "2026-12-12T00:00:00Z" },
            clockEpochMs = { 1_700_000_000_000L },
        )
    }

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

    @Test
    fun cancellationInsideCollectorPropagatesAndStopsSubsequentSteps() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val counting = CountingCollectors().apply { deviceThrowsCancellation = true }
        val repo = counting.repository(store)

        var cancelled = false
        try {
            repo.runScan(ScanReportType.HYGIENE, sessionId = "s-cancel-propagation")
        } catch (e: CancellationException) {
            cancelled = true
        }

        assertTrue("CancellationException must propagate out of runScan", cancelled)
        assertEquals(1, counting.deviceCalls)
        // No subsequent collector step may run after cancellation.
        assertEquals(0, counting.memoryCalls)
        assertEquals(0, counting.securityCalls)
        assertEquals(0, counting.storageCalls)
        assertEquals(0, counting.appsCalls)
        assertEquals(0, counting.usageCalls)
        // Nothing was finalized as a collector failure/success.
        assertNull(store.localSnapshot("s-cancel-propagation"))
        assertEquals(
            ScanStatus.RUNNING,
            store.session("s-cancel-propagation")?.status,
        )
    }

    @Test
    fun collectorExceptionBecomesUnknownCoverageAndScanContinues() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val counting = CountingCollectors().apply { securityThrows = true }
        val repo = counting.repository(store)

        val session = repo.runScan(ScanReportType.HYGIENE, sessionId = "s-collector-error")

        assertEquals(ScanStatus.PARTIAL, session.status)
        assertEquals(1, counting.securityCalls)
        // Later collectors still ran despite the security failure.
        assertEquals(1, counting.appsCalls)
        assertEquals(
            ScanJobStatus.FAILED,
            store.jobsFor("s-collector-error")
                .first { it.kind == ScanJobKind.SECURITY_CHECKS }.status,
        )
        val snapshot = store.localSnapshot("s-collector-error")
        assertTrue(snapshot != null && snapshot.device != null)
        assertTrue(
            snapshot!!.coverages.any {
                it.area == ScanJobKind.SECURITY_CHECKS.wire &&
                    it.status == CoverageStatus.UNKNOWN && it.reason == "collector_error"
            },
        )
    }

    @Test
    fun progressIsStepBasedBoundedAnd100OnlyAtEnd() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val repo = repository(store, deviceId = null)
        val progress = mutableListOf<Int>()

        repo.runScan(
            ScanReportType.HYGIENE, sessionId = "s-progress",
            onProgress = { progress += it },
        )

        assertTrue(progress.isNotEmpty())
        assertTrue("progress must never exceed 100: $progress", progress.all { it in 0..100 })
        assertEquals("progress must be monotonic: $progress", progress.sorted(), progress)
        assertEquals("final progress must be 100", 100, progress.last())
        assertTrue(
            "100 must be reached only at the end: $progress",
            progress.dropLast(1).all { it < 100 },
        )
        // HYGIENE executes 8 collector steps (device+memory are two
        // steps under one job kind): first emission is 1/8 = 12, not
        // the old job-count-based 1/6 = 16 (which later exceeded 100).
        assertEquals(12, progress.first())
    }

    @Test
    fun appInventoryCollectsAcrossAllPages() = runBlocking {
        val store = InMemoryScannerLocalStore("account-a")
        val counting = CountingCollectors().apply { totalApps = 5 }
        val repo = counting.repository(store)

        repo.runScan(
            ScanReportType.INVENTORY, sessionId = "s-paged",
            options = ScannerRepository.RunOptions(appPageLimit = 2),
        )

        assertEquals("pages of 2,2,1", 3, counting.appsCalls)
        assertEquals(5, store.localSnapshot("s-paged")?.visibleApps?.size)
    }
}
