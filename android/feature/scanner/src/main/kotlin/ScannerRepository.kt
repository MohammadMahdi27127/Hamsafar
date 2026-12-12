package app.hamsafar.android.feature.scanner

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.HamsafarApiTransport
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local Scanner store boundary (Phase 7, B.8).
 *
 * The full local record — including the local-only fields of
 * [ScannerFinding] (opaque refs, and via bundles the labels/names a
 * collector saw) — lives behind this interface only. Sessions and
 * pending sync payloads are persisted here so a scan survives process
 * death and syncs later (offline operation, B.8). The Room-backed
 * implementation lands in `:core:database` with the B-08 build
 * validation (entities mirror these models; no schema is invented
 * speculatively here). [InMemoryScannerLocalStore] is the Phase 7
 * reference implementation of the same contract.
 */
interface ScannerLocalStore {
    suspend fun saveSession(session: ScannerSession)
    suspend fun sessions(): List<ScannerSession>
    suspend fun saveFindings(findings: List<ScannerFinding>)
    suspend fun findingsFor(sessionId: String): List<ScannerFinding>

    /** Durable outbox entry: a sync payload not yet accepted by the backend. */
    suspend fun enqueueSync(entry: PendingSync)
    suspend fun pendingSyncs(): List<PendingSync>
    suspend fun removeSync(id: String)
}

data class PendingSync(
    val id: String,
    val sessionId: String,
    /** "create" or "sync" — ordered per session by [ScannerRepository]. */
    val stage: String,
    val bodyJson: String,
    val idempotencyKey: String,
    val attempts: Int = 0,
)

class InMemoryScannerLocalStore : ScannerLocalStore {
    private val sessionsById = LinkedHashMap<String, ScannerSession>()
    private val findingsBySession = LinkedHashMap<String, MutableList<ScannerFinding>>()
    private val outbox = LinkedHashMap<String, PendingSync>()

    override suspend fun saveSession(session: ScannerSession) {
        sessionsById[session.id] = session
    }

    override suspend fun sessions(): List<ScannerSession> = sessionsById.values.toList()

    override suspend fun saveFindings(findings: List<ScannerFinding>) {
        findings.forEach { finding ->
            val list = findingsBySession.getOrPut(finding.reportId) { mutableListOf() }
            list.removeAll { it.id == finding.id }
            list += finding
        }
    }

    override suspend fun findingsFor(sessionId: String): List<ScannerFinding> =
        findingsBySession[sessionId].orEmpty().toList()

    override suspend fun enqueueSync(entry: PendingSync) {
        outbox[entry.id] = entry
    }

    override suspend fun pendingSyncs(): List<PendingSync> = outbox.values.toList()

    override suspend fun removeSync(id: String) {
        outbox.remove(id)
    }
}

/**
 * Scan orchestration (Phase 7): run collectors -> derive findings ->
 * persist locally (full record) -> queue minimal sync payloads ->
 * flush when online. Cooperative cancellation is checked between
 * collectors (B.8): cancelling keeps whatever was collected, marks
 * the session cancelled, and still syncs the partial result.
 *
 * Sync is two ordered stages per session over the existing transport:
 * `POST /api/v1/scanner/sessions` (create, server id = local id) then
 * `POST /api/v1/scanner/sessions/{id}/sync`, both with
 * `Idempotency-Key`. Failures leave entries in the outbox for the next
 * flush (offline-first); a server-side rejected finding is counted in
 * the outcome, never retried blindly.
 */
class ScannerRepository(
    private val store: ScannerLocalStore,
    private val collectors: ScannerCollectors,
    private val transport: HamsafarApiTransport? = null,
    private val clockIso: () -> String,
    private val clockEpochMs: () -> Long,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    private val cancelRequested = AtomicBoolean(false)

    fun requestCancel() {
        cancelRequested.set(true)
    }

    data class RunOptions(
        val appPageLimit: Int = 200,
        val usageWindowHours: Int = 24,
        val largeFileMinBytes: Long = 1_000_000_000L,
        val fileLimit: Int = 50,
        val includeUsage: Boolean = true,
        val includeMediaFiles: Boolean = true,
    )

    suspend fun runScan(
        reportType: ScanReportType,
        deviceId: String? = null,
        options: RunOptions = RunOptions(),
        onCoverages: (List<ScanCoverage>) -> Unit = {},
    ): ScannerSession {
        cancelRequested.set(false)
        val sessionId = idFactory()
        var session = ScannerSession(
            id = sessionId, deviceId = deviceId, reportType = reportType,
            status = ScanStatus.RUNNING, startedAt = clockIso(),
        )
        store.saveSession(session)

        val coverages = mutableListOf<ScanCoverage>()
        var device: DeviceSnapshot? = null
        var memory: MemorySnapshot? = null
        var storage: StorageSnapshot? = null
        var apps: List<AppSummary>? = null
        var appPermissions: List<AppPermissionsSnapshot>? = null
        var usage: UsageSnapshot? = null
        var largeFiles: List<FileCandidate> = emptyList()
        var oldFiles: List<FileCandidate> = emptyList()
        var security: SecurityPosture? = null
        var cancelled = false
        var failed = false

        suspend fun step(block: suspend () -> Unit) {
            if (cancelRequested.get()) {
                cancelled = true
                return
            }
            try {
                block()
            } catch (e: Exception) {
                failed = true
                coverages += ScanCoverage("step", CoverageStatus.UNKNOWN, "collector_error")
            }
        }

        val wantAll = reportType == ScanReportType.HYGIENE
        step {
            val (snapshot, coverage) = collectors.device.collect()
            device = snapshot; coverages += coverage
        }
        step {
            val (snapshot, coverage) = collectors.memory.collect()
            memory = snapshot; coverages += coverage
        }
        step {
            val (snapshot, coverage) = collectors.security.collect()
            security = snapshot; coverages += coverage
        }
        if (wantAll || reportType == ScanReportType.STORAGE) {
            step {
                val (snapshot, coverage) = collectors.storage.collect()
                storage = snapshot; coverages += coverage
            }
        }
        if (wantAll || reportType == ScanReportType.INVENTORY || reportType == ScanReportType.PERMISSIONS) {
            step {
                val (page, coverage) = collectors.apps.collectPage(0, options.appPageLimit)
                apps = page; coverages += coverage
                if (reportType == ScanReportType.PERMISSIONS || wantAll) {
                    appPermissions = collectors.permissions.collectForVisibleApps(page)
                }
            }
        }
        // Usage stats are tool-only (explicit agent/user request, B.4);
        // they are not part of a persisted scan session in Phase 7.
        if (wantAll || reportType == ScanReportType.STORAGE) {
            step {
                val (large, largeCoverage) = collectors.mediaFiles.findLarge(
                    options.largeFileMinBytes, options.fileLimit)
                largeFiles = large; coverages += largeCoverage
                val oldThreshold = clockEpochMs() - 365L * 24 * 60 * 60 * 1000
                val (old, oldCoverage) = collectors.mediaFiles.findOld(
                    oldThreshold, options.fileLimit)
                oldFiles = old; coverages += oldCoverage
            }
        }

        val bundle = ScanBundle(
            device = device, memory = memory, storage = storage,
            visibleApps = apps, appPermissions = appPermissions, usage = usage,
            largeFiles = largeFiles, oldFiles = oldFiles, security = security,
            coverages = coverages,
        )
        val findings = ScannerFindingFactory.findingsFrom(bundle, sessionId, clockEpochMs(), idFactory)
        store.saveFindings(findings)
        onCoverages(coverages)

        val degraded = coverages.any {
            it.status == CoverageStatus.UNAVAILABLE || it.status == CoverageStatus.UNKNOWN
        }
        val finalStatus = when {
            cancelled -> ScanStatus.CANCELLED
            failed && findings.isEmpty() && device == null -> ScanStatus.FAILED
            degraded -> ScanStatus.PARTIAL
            else -> ScanStatus.COMPLETED
        }
        session = session.copy(
            status = finalStatus,
            summary = ScannerFindingFactory.summaryOf(bundle, findings),
            completedAt = if (finalStatus == ScanStatus.RUNNING) null else clockIso(),
        )
        store.saveSession(session)
        enqueueSync(session, findings)
        return session
    }

    private suspend fun enqueueSync(session: ScannerSession, findings: List<ScannerFinding>) {
        store.enqueueSync(
            PendingSync(
                id = "create:${session.id}", sessionId = session.id, stage = "create",
                bodyJson = ScannerJson.sessionCreateBody(session),
                idempotencyKey = "scanner-create-${session.id}",
            )
        )
        store.enqueueSync(
            PendingSync(
                id = "sync:${session.id}", sessionId = session.id, stage = "sync",
                bodyJson = ScannerJson.sessionSyncBody(session.status, findings),
                idempotencyKey = "scanner-sync-${session.id}",
            )
        )
    }

    /**
     * Flush the outbox in order (create before sync per session).
     * Returns the last sync outcome seen, or null when nothing was
     * synced (offline / no transport). Entries stay queued on failure.
     */
    suspend fun flushSync(): ScanSyncOutcome? {
        val transport = transport ?: return null
        var outcome: ScanSyncOutcome? = null
        for (entry in store.pendingSyncs()) {
            if (store.pendingSyncs().none { it.id == entry.id }) continue
            val path = if (entry.stage == "create") {
                "/api/v1/scanner/sessions"
            } else {
                "/api/v1/scanner/sessions/${entry.sessionId}/sync"
            }
            val result = transport.execute(
                ApiRequest(
                    method = "POST", path = path,
                    headers = mapOf("Idempotency-Key" to entry.idempotencyKey),
                    bodyJson = entry.bodyJson,
                )
            )
            when (result) {
                is AppResult.Success -> {
                    if (result.value.statusCode in 200..299) {
                        if (entry.stage == "sync") {
                            outcome = ScannerJson.parseSyncOutcome(result.value.bodyJson)
                        }
                        store.removeSync(entry.id)
                    } else {
                        return outcome
                    }
                }
                is AppResult.Failure -> return outcome
            }
        }
        return outcome
    }
}
