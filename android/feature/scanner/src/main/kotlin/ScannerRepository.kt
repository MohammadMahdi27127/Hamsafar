package app.hamsafar.android.feature.scanner

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.HamsafarApiTransport
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local Scanner store boundary (Phase 7 completion, B.8/B.6).
 *
 * The full local record — sessions, job states, findings (including
 * the local-only fields of [ScannerFinding]), permission states, the
 * local-only UI snapshot and the durable sync outbox — lives behind
 * this interface only. Implementations are bound to one account
 * (`@property ownerKey`): sessions/findings/outbox of another account
 * are structurally unreachable, so account switching cannot expose
 * another account's Scanner data.
 *
 * Implementations:
 *  - [RoomScannerLocalStore] (`:feature:scanner`, backed by
 *    `:core:database` Scanner entities) — durable across process
 *    death and device restart; the production implementation.
 *  - [InMemoryScannerLocalStore] — test/reference implementation only.
 *
 * Idempotency contract (WorkerManager retries / process-death
 * recovery): [enqueueSync] dedupes by entry id, [saveFindings]
 * replaces per session, and finding ids are deterministic per
 * session (see [ScannerRepository.runScan]) — re-running the same
 * session can never duplicate findings or uploads.
 */
interface ScannerLocalStore {
    suspend fun saveSession(session: ScannerSession)
    suspend fun session(id: String): ScannerSession?
    suspend fun sessions(): List<ScannerSession>

    /** Replace-for-session semantics (resume-safe). */
    suspend fun saveFindings(findings: List<ScannerFinding>)
    suspend fun findingsFor(sessionId: String): List<ScannerFinding>

    suspend fun saveJobs(jobs: List<ScannerJob>)
    suspend fun jobsFor(sessionId: String): List<ScannerJob>

    suspend fun savePermissionStates(sessionId: String, states: List<ScannerPermissionState>)
    suspend fun permissionStatesFor(sessionId: String): List<ScannerPermissionState>

    /** LOCAL-ONLY UI snapshot (device/apps detail). Never synced. */
    suspend fun saveLocalSnapshot(sessionId: String, snapshot: ScannerLocalSnapshot)
    suspend fun localSnapshot(sessionId: String): ScannerLocalSnapshot?

    /** Durable outbox entry: a sync payload not yet accepted by the backend. */
    suspend fun enqueueSync(entry: PendingSync)
    suspend fun pendingSyncs(): List<PendingSync>
    suspend fun removeSync(id: String)
    suspend fun bumpSyncAttempt(id: String)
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

/** Test/reference implementation. Production uses the Room store. */
class InMemoryScannerLocalStore(
    /** Account/device isolation key this instance is bound to. */
    val ownerKey: String,
) : ScannerLocalStore {
    // Coroutine-safe mutual exclusion (`@Synchronized` is illegal on
    // suspend functions): every operation runs under the same mutex,
    // preserving the reference store's atomicity guarantees.
    private val mutex = Mutex()
    private val sessionsById = LinkedHashMap<String, ScannerSession>()
    private val findingsBySession = LinkedHashMap<String, MutableList<ScannerFinding>>()
    private val jobsBySession = LinkedHashMap<String, MutableMap<String, ScannerJob>>()
    private val permissionStatesBySession = LinkedHashMap<String, List<ScannerPermissionState>>()
    private val snapshotsBySession = LinkedHashMap<String, ScannerLocalSnapshot>()
    private val outbox = LinkedHashMap<String, PendingSync>()

    override suspend fun saveSession(session: ScannerSession) {
        mutex.withLock { sessionsById[session.id] = session }
    }

    override suspend fun session(id: String): ScannerSession? =
        mutex.withLock { sessionsById[id] }

    override suspend fun sessions(): List<ScannerSession> =
        mutex.withLock { sessionsById.values.toList() }

    override suspend fun saveFindings(findings: List<ScannerFinding>) {
        mutex.withLock {
            // Replace-for-session (grouped by reportId): a resumed scan
            // re-derives the same deterministic ids and replaces, never duplicates.
            findings.groupBy { it.reportId }.forEach { (reportId, sessionFindings) ->
                findingsBySession[reportId] = sessionFindings.toMutableList()
            }
        }
    }

    override suspend fun findingsFor(sessionId: String): List<ScannerFinding> =
        mutex.withLock { findingsBySession[sessionId].orEmpty().toList() }

    override suspend fun saveJobs(jobs: List<ScannerJob>) {
        mutex.withLock {
            jobs.forEach { job ->
                val byKind = jobsBySession.getOrPut(job.sessionId) { LinkedHashMap() }
                byKind[job.kind.wire] = job
            }
        }
    }

    override suspend fun jobsFor(sessionId: String): List<ScannerJob> =
        mutex.withLock { jobsBySession[sessionId].orEmpty().values.toList() }

    override suspend fun savePermissionStates(sessionId: String, states: List<ScannerPermissionState>) {
        mutex.withLock { permissionStatesBySession[sessionId] = states }
    }

    override suspend fun permissionStatesFor(sessionId: String): List<ScannerPermissionState> =
        mutex.withLock { permissionStatesBySession[sessionId].orEmpty() }

    override suspend fun saveLocalSnapshot(sessionId: String, snapshot: ScannerLocalSnapshot) {
        mutex.withLock { snapshotsBySession[sessionId] = snapshot }
    }

    override suspend fun localSnapshot(sessionId: String): ScannerLocalSnapshot? =
        mutex.withLock { snapshotsBySession[sessionId] }

    override suspend fun enqueueSync(entry: PendingSync) {
        mutex.withLock {
            // Idempotent: the same deterministic entry id is enqueued once.
            if (entry.id !in outbox) outbox[entry.id] = entry
        }
    }

    override suspend fun pendingSyncs(): List<PendingSync> =
        mutex.withLock { outbox.values.toList() }

    override suspend fun removeSync(id: String) {
        mutex.withLock { outbox.remove(id) }
    }

    override suspend fun bumpSyncAttempt(id: String) {
        mutex.withLock {
            outbox[id]?.let { outbox[id] = it.copy(attempts = it.attempts + 1) }
        }
    }
}

/**
 * Scan orchestration (Phase 7 completion): run collectors as
 * independent persisted jobs (B.7 categories) -> derive findings ->
 * persist locally (full record incl. local-only snapshot, job states
 * and permission states) -> queue minimal sync payloads -> flush
 * when online.
 *
 * Device identity (architect decision): the backend requires a valid
 * registered `device_id`. A scan may run before device registration;
 * its result is retained locally and synchronization is deferred —
 * [enqueueDeferredSyncs] attaches the device id once
 * [deviceIdProvider] yields one. Null/fabricated ids are never sent
 * ([ScannerJson.sessionCreateBody] requires non-null).
 *
 * Recovery: [runScan] with an existing [sessionId] resumes that
 * session in place (WorkerManager retry / process-death recovery).
 * Finding ids are deterministic per (session, category, local ref),
 * the outbox ids are deterministic per session, and
 * [ScannerLocalStore.saveFindings] replaces per session — so a
 * resumed scan uploads each finding exactly once (server upserts by
 * id on top of that).
 *
 * Cancellation is cooperative: [isCancelled] (worker's `isStopped`
 * or [requestCancel]) is checked between steps; whatever was
 * collected is kept, jobs/session are marked cancelled, and the
 * partial result is still queued for sync.
 */
class ScannerRepository(
    private val store: ScannerLocalStore,
    private val collectors: ScannerCollectors,
    private val deviceIdProvider: () -> String? = { null },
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
        sessionId: String? = null,
        options: RunOptions = RunOptions(),
        onCoverages: (List<ScanCoverage>) -> Unit = {},
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { cancelRequested.get() },
    ): ScannerSession {
        cancelRequested.set(false)
        val sid = sessionId ?: idFactory()
        val existing = store.session(sid)
        require(existing == null || existing.reportType == reportType) {
            "Session $sid already exists with a different report type."
        }
        var session = existing?.copy(
            status = ScanStatus.RUNNING,
            startedAt = existing.startedAt ?: clockIso(),
            deviceId = existing.deviceId ?: deviceIdProvider(),
        ) ?: ScannerSession(
            id = sid, deviceId = deviceIdProvider(), reportType = reportType,
            status = ScanStatus.RUNNING, startedAt = clockIso(),
        )
        store.saveSession(session)

        // Independent B.7 job categories for this report type.
        val kinds = jobKindsFor(reportType, options)
        val jobs = LinkedHashMap<String, ScannerJob>()
        kinds.forEach { kind ->
            jobs[kind.wire] = ScannerJob(
                id = "$sid:${kind.wire}", sessionId = sid, kind = kind,
                reportType = reportType, status = ScanJobStatus.QUEUED,
                updatedAtEpochMs = clockEpochMs(),
            )
        }
        store.saveJobs(jobs.values.toList())
        val kindCoverages = mutableMapOf<String, MutableList<ScanCoverage>>()
        val failedKinds = mutableSetOf<String>()
        var completedSteps = 0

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

        val wantAll = reportType == ScanReportType.HYGIENE
        val inventoryGuard = wantAll || reportType == ScanReportType.INVENTORY ||
            reportType == ScanReportType.PERMISSIONS
        val storageGuard = wantAll || reportType == ScanReportType.STORAGE
        // Actual step() executions (device + memory share the
        // DEVICE_OVERVIEW job kind but are two separate steps):
        // progress is measured against EXECUTED steps, not persisted
        // job kinds, so it can never exceed 100% or reach 100%
        // before the last collector step has run.
        val plannedSteps = listOfNotNull(
            ScanJobKind.DEVICE_OVERVIEW,
            ScanJobKind.DEVICE_OVERVIEW,
            ScanJobKind.SECURITY_CHECKS,
            if (storageGuard) ScanJobKind.STORAGE_ANALYSIS else null,
            if (inventoryGuard) ScanJobKind.APP_INVENTORY else null,
            if (inventoryGuard) ScanJobKind.PERMISSION_AUDIT else null,
            if (options.includeUsage && wantAll) ScanJobKind.USAGE_ANALYSIS else null,
            if (options.includeMediaFiles && storageGuard) ScanJobKind.STORAGE_ANALYSIS else null,
        ).count { it in kinds }.coerceAtLeast(1)

        suspend fun step(kind: ScanJobKind, block: suspend () -> Unit) {
            if (kind !in kinds) return
            if (isCancelled()) {
                cancelled = true
                return
            }
            val job = jobs.getValue(kind.wire)
            jobs[kind.wire] = job.copy(status = ScanJobStatus.RUNNING, updatedAtEpochMs = clockEpochMs())
            store.saveJobs(listOf(jobs.getValue(kind.wire)))
            val before = coverages.size
            try {
                block()
            } catch (e: CancellationException) {
                // Coroutine cancellation is NOT a collector failure:
                // propagate it immediately so no subsequent step runs
                // and the worker stops cooperatively.
                throw e
            } catch (e: Exception) {
                failedKinds += kind.wire
                coverages += ScanCoverage(kind.wire, CoverageStatus.UNKNOWN, "collector_error")
            }
            kindCoverages.getOrPut(kind.wire) { mutableListOf() }
                .addAll(coverages.subList(before, coverages.size))
            completedSteps += 1
            // In-flight steps never report 100: the final slice is
            // reserved for persistence completing (signalled after
            // the finalize block below, and only when not cancelled).
            onProgress(minOf(99, (completedSteps * 100) / plannedSteps))
        }

        step(ScanJobKind.DEVICE_OVERVIEW) {
            val (snapshot, coverage) = collectors.device.collect()
            device = snapshot; coverages += coverage
        }
        step(ScanJobKind.DEVICE_OVERVIEW) {
            val (snapshot, coverage) = collectors.memory.collect()
            memory = snapshot; coverages += coverage
        }
        step(ScanJobKind.SECURITY_CHECKS) {
            val (snapshot, coverage) = collectors.security.collect()
            security = snapshot; coverages += coverage
        }
        if (storageGuard) {
            step(ScanJobKind.STORAGE_ANALYSIS) {
                val (snapshot, coverage) = collectors.storage.collect()
                storage = snapshot; coverages += coverage
            }
        }
        if (inventoryGuard) {
            step(ScanJobKind.APP_INVENTORY) {
                // Collect the FULL visible inventory across pages: a
                // single bounded page under-reports the installed-app
                // count on devices holding more packages than one
                // page. Pages continue until a short/empty page.
                val collected = mutableListOf<AppSummary>()
                var offset = 0
                while (true) {
                    val (page, coverage) = collectors.apps.collectPage(offset, options.appPageLimit)
                    collected += page
                    coverages += coverage
                    if (page.size < options.appPageLimit || page.isEmpty()) break
                    offset += page.size
                }
                apps = collected
            }
            step(ScanJobKind.PERMISSION_AUDIT) {
                if (reportType == ScanReportType.PERMISSIONS || wantAll) {
                    appPermissions = collectors.permissions.collectForVisibleApps(apps.orEmpty())
                }
            }
        }
        if (options.includeUsage && (wantAll)) {
            // Usage is a local-only job (B.7 usage_analysis): coverage
            // and permission state are persisted; entries never sync
            // and no findings are derived from them in Phase 7.
            step(ScanJobKind.USAGE_ANALYSIS) {
                val (snapshot, coverage) = collectors.usage.collect(options.usageWindowHours)
                usage = snapshot; coverages += coverage
            }
        }
        if (options.includeMediaFiles && storageGuard) {
            step(ScanJobKind.STORAGE_ANALYSIS) {
                val (large, largeCoverage) = collectors.mediaFiles.findLarge(
                    options.largeFileMinBytes, options.fileLimit)
                largeFiles = large; coverages += largeCoverage
                val oldThreshold = clockEpochMs() - 365L * 24 * 60 * 60 * 1000
                val (old, oldCoverage) = collectors.mediaFiles.findOld(
                    oldThreshold, options.fileLimit)
                oldFiles = old; coverages += oldCoverage
            }
        }
        if (isCancelled()) cancelled = true

        // Finalize job states from per-kind coverage (B.6 vocabulary).
        jobs.values.forEach { job ->
            val kindCoveragesForJob = kindCoverages[job.kind.wire].orEmpty()
            val status = when {
                cancelled && job.status != ScanJobStatus.COMPLETED &&
                    kindCoveragesForJob.isEmpty() -> ScanJobStatus.CANCELLED
                job.kind.wire in failedKinds -> ScanJobStatus.FAILED
                kindCoveragesForJob.any {
                    it.status == CoverageStatus.UNAVAILABLE && it.reason == "permission_required"
                } -> ScanJobStatus.BLOCKED_BY_PERMISSION
                kindCoveragesForJob.any {
                    it.status == CoverageStatus.UNAVAILABLE || it.status == CoverageStatus.UNKNOWN ||
                        it.status == CoverageStatus.LIMITED
                } -> ScanJobStatus.PARTIAL
                kindCoveragesForJob.isEmpty() && !cancelled -> job.status
                else -> ScanJobStatus.COMPLETED
            }
            jobs[job.kind.wire] = job.copy(
                status = status,
                progressPercent = if (status == ScanJobStatus.COMPLETED) 100 else job.progressPercent,
                errorCode = if (status == ScanJobStatus.FAILED) "collector_error" else null,
                updatedAtEpochMs = clockEpochMs(),
            )
        }
        store.saveJobs(jobs.values.toList())

        val bundle = ScanBundle(
            device = device, memory = memory, storage = storage,
            visibleApps = apps, appPermissions = appPermissions, usage = usage,
            largeFiles = largeFiles, oldFiles = oldFiles, security = security,
            coverages = coverages,
        )
        val derived = ScannerFindingFactory.findingsFrom(bundle, sid, clockEpochMs(), idFactory)
        // Deterministic ids: a resumed scan re-derives identical ids,
        // so server upsert + local replace can never duplicate.
        val findings = derived.map { finding ->
            val seed = "$sid|${finding.category}|${finding.localOnlyRef ?: finding.title}"
            finding.copy(id = UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString())
        }
        store.saveFindings(findings)
        store.saveLocalSnapshot(
            sid,
            ScannerLocalSnapshot(
                device = device,
                memory = memory,
                volumes = storage?.volumes.orEmpty(),
                visibleApps = apps.orEmpty(),
                maxDangerousGranted = appPermissions?.maxOfOrNull { it.grantedDangerousCount },
                coverages = coverages,
                appPermissions = appPermissions.orEmpty(),
                usage = usage,
                largeFiles = largeFiles,
                oldFiles = oldFiles,
            ),
        )
        store.savePermissionStates(sid, permissionStatesFrom(coverages, clockEpochMs()))
        onCoverages(coverages)
        if (!cancelled) onProgress(100)

        val degraded = coverages.any {
            it.status == CoverageStatus.UNAVAILABLE || it.status == CoverageStatus.UNKNOWN
        }
        val finalStatus = when {
            cancelled -> ScanStatus.CANCELLED
            failedKinds.isNotEmpty() && findings.isEmpty() && device == null && coverages.all {
                it.status == CoverageStatus.UNKNOWN
            } -> ScanStatus.FAILED
            degraded -> ScanStatus.PARTIAL
            else -> ScanStatus.COMPLETED
        }
        session = session.copy(
            status = finalStatus,
            summary = ScannerFindingFactory.summaryOf(bundle, findings),
            completedAt = clockIso(),
        )
        store.saveSession(session)
        // Deferred sync: without a valid device identity the result
        // stays local-only until enqueueDeferredSyncs() can attach one.
        if (session.deviceId != null) enqueueSync(session, findings)
        return session
    }

    private fun jobKindsFor(reportType: ScanReportType, options: RunOptions): List<ScanJobKind> {
        val all = reportType == ScanReportType.HYGIENE
        val kinds = mutableListOf<ScanJobKind>()
        if (all || reportType == ScanReportType.INVENTORY) {
            kinds += ScanJobKind.DEVICE_OVERVIEW
            kinds += ScanJobKind.SECURITY_CHECKS
            kinds += ScanJobKind.APP_INVENTORY
        }
        if (all || reportType == ScanReportType.PERMISSIONS) {
            if (ScanJobKind.APP_INVENTORY !in kinds) kinds += ScanJobKind.APP_INVENTORY
            kinds += ScanJobKind.PERMISSION_AUDIT
        }
        if (all || reportType == ScanReportType.STORAGE) kinds += ScanJobKind.STORAGE_ANALYSIS
        if (all && options.includeUsage) kinds += ScanJobKind.USAGE_ANALYSIS
        return kinds
    }

    private fun permissionStatesFrom(
        coverages: List<ScanCoverage>,
        observedAtEpochMs: Long,
    ): List<ScannerPermissionState> = coverages.map { coverage ->
        val state = when (coverage.status) {
            CoverageStatus.COMPLETE -> "available"
            CoverageStatus.LIMITED -> "limited"
            CoverageStatus.UNAVAILABLE ->
                if (coverage.reason == "permission_required") "permission_required" else "unavailable"
            CoverageStatus.UNKNOWN -> "unknown"
            CoverageStatus.NOT_APPLICABLE -> "not_applicable"
        }
        ScannerPermissionState(coverage.area, state, coverage.reason, observedAtEpochMs)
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
     * Attach the now-available device identity to locally retained
     * sessions and queue their sync. Returns how many sessions were
     * queued. Safe to call repeatedly (outbox ids dedupe).
     */
    suspend fun enqueueDeferredSyncs(): Int {
        val deviceId = deviceIdProvider() ?: return 0
        var queued = 0
        for (stored in store.sessions()) {
            if (stored.deviceId != null) continue
            if (stored.status == ScanStatus.RUNNING || stored.status == ScanStatus.QUEUED) continue
            val updated = stored.copy(deviceId = deviceId)
            store.saveSession(updated)
            enqueueSync(updated, store.findingsFor(stored.id))
            queued += 1
        }
        return queued
    }

    /** Sessions left RUNNING by process death — re-enqueue via WorkManager. */
    suspend fun interruptedSessions(): List<ScannerSession> =
        store.sessions().filter { it.status == ScanStatus.RUNNING }

    /**
     * Flush the outbox in order (create before sync per session).
     * Deferred sessions are queued first. Returns the last sync
     * outcome seen, or null when nothing was synced (offline / no
     * transport). Entries stay queued on failure (attempt counted).
     */
    suspend fun flushSync(): ScanSyncOutcome? {
        enqueueDeferredSyncs()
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
                        store.bumpSyncAttempt(entry.id)
                        return outcome
                    }
                }
                is AppResult.Failure -> {
                    store.bumpSyncAttempt(entry.id)
                    return outcome
                }
            }
        }
        return outcome
    }
}
