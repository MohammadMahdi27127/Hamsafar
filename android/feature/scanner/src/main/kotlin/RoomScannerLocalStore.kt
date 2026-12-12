package app.hamsafar.android.feature.scanner

import app.hamsafar.android.core.common.HamsafarClock
import app.hamsafar.android.core.database.HamsafarDatabase
import app.hamsafar.android.core.database.ScannerFindingEntity
import app.hamsafar.android.core.database.ScannerJobEntity
import app.hamsafar.android.core.database.ScannerOutboxEntity
import app.hamsafar.android.core.database.ScannerPermissionStateEntity
import app.hamsafar.android.core.database.ScannerSessionEntity
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Room-backed [ScannerLocalStore] (Phase 7 completion; entities and
 * the v1 -> v2 migration live in `:core:database` — `ScannerRoom.kt`).
 *
 * Durable across process death and device restart: sessions, jobs,
 * findings, permission states, the local-only UI snapshot and the
 * pending-sync outbox all persist in SQLite. Every query is scoped
 * to [ownerKey] (account isolation); the store instance itself is
 * bound to one account at construction.
 *
 * Threading: the DAO methods are blocking Room calls, so every
 * operation is dispatched to [Dispatchers.IO] here, at the store
 * boundary. Callers (Compose `produceState` on the main thread,
 * WorkManager workers, repository) may therefore invoke the
 * suspending contract from any dispatcher — Room's main-thread
 * guard is never tripped and no `allowMainThreadQueries()` is used.
 * Multi-step operations (read-then-write, transactional replaces)
 * stay inside a single IO block to preserve their atomicity.
 */
class RoomScannerLocalStore(
    private val database: HamsafarDatabase,
    /** Account isolation key this store instance is bound to. */
    private val ownerKey: String,
    private val clock: HamsafarClock,
) : ScannerLocalStore {

    private val dao get() = database.scannerDao()

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    override suspend fun saveSession(session: ScannerSession) {
        io {
            val existing = dao.getSession(ownerKey, session.id)
            dao.upsertSession(
                ScannerSessionEntity(
                    ownerKey = ownerKey,
                    id = session.id,
                    deviceId = session.deviceId,
                    reportType = session.reportType.wire,
                    status = session.status.wire,
                    summaryJson = session.summary?.let { ScannerJson.toJsonObject(it).toString() },
                    startedAtEpochMs = session.startedAt?.let { parseIsoOrNull(it) },
                    completedAtEpochMs = session.completedAt?.let { parseIsoOrNull(it) },
                    createdAtEpochMs = session.createdAt?.let { parseIsoOrNull(it) }
                        ?: existing?.createdAtEpochMs
                        ?: clock.nowEpochMs(),
                    // The local snapshot is saved separately; a plain
                    // session upsert must never wipe it.
                    localSnapshotJson = existing?.localSnapshotJson,
                )
            )
        }
    }

    override suspend fun session(id: String): ScannerSession? =
        io { dao.getSession(ownerKey, id)?.toModel() }

    override suspend fun sessions(): List<ScannerSession> =
        io { dao.sessionsForOwner(ownerKey).map { it.toModel() } }

    override suspend fun saveFindings(findings: List<ScannerFinding>) {
        io {
            findings.groupBy { it.reportId }.forEach { (sessionId, sessionFindings) ->
                dao.replaceFindings(ownerKey, sessionId, sessionFindings.map { it.toEntity() })
            }
        }
    }

    override suspend fun findingsFor(sessionId: String): List<ScannerFinding> =
        io { dao.findingsFor(ownerKey, sessionId).map { it.toModel() } }

    override suspend fun saveJobs(jobs: List<ScannerJob>) {
        if (jobs.isEmpty()) return
        io { dao.upsertJobs(jobs.map { it.toEntity() }) }
    }

    override suspend fun jobsFor(sessionId: String): List<ScannerJob> =
        io { dao.jobsFor(ownerKey, sessionId).mapNotNull { it.toModel() } }

    override suspend fun savePermissionStates(sessionId: String, states: List<ScannerPermissionState>) {
        io {
            dao.replacePermissionStates(
                ownerKey, sessionId,
                states.map { state ->
                    ScannerPermissionStateEntity(
                        id = "$sessionId|${state.area}",
                        ownerKey = ownerKey,
                        sessionId = sessionId,
                        area = state.area,
                        state = state.state,
                        reason = state.reason,
                        observedAtEpochMs = state.observedAtEpochMs,
                    )
                },
            )
        }
    }

    override suspend fun permissionStatesFor(sessionId: String): List<ScannerPermissionState> =
        io {
            dao.permissionStatesFor(ownerKey, sessionId).map { entity ->
                ScannerPermissionState(
                    area = entity.area, state = entity.state, reason = entity.reason,
                    observedAtEpochMs = entity.observedAtEpochMs,
                )
            }
        }

    override suspend fun saveLocalSnapshot(sessionId: String, snapshot: ScannerLocalSnapshot) {
        io {
            val existing = dao.getSession(ownerKey, sessionId) ?: return@io
            dao.upsertSession(existing.copy(localSnapshotJson = ScannerJson.snapshotToJson(snapshot)))
        }
    }

    override suspend fun localSnapshot(sessionId: String): ScannerLocalSnapshot? =
        io { dao.getSession(ownerKey, sessionId)?.localSnapshotJson?.let { ScannerJson.snapshotFromJson(it) } }

    override suspend fun enqueueSync(entry: PendingSync) {
        io {
            // Idempotent: deterministic entry ids enqueue exactly once;
            // the ABORT insert below is the backstop, never the mechanism.
            // Check + insert stay in one IO block so concurrent callers
            // cannot both pass the check.
            if (dao.outboxById(ownerKey, entry.id) != null) return@io
            dao.insertOutbox(
                ScannerOutboxEntity(
                    id = entry.id,
                    ownerKey = ownerKey,
                    sessionId = entry.sessionId,
                    stage = entry.stage,
                    bodyJson = entry.bodyJson,
                    idempotencyKey = entry.idempotencyKey,
                    attemptCount = entry.attempts,
                    createdAtEpochMs = clock.nowEpochMs(),
                )
            )
        }
    }

    override suspend fun pendingSyncs(): List<PendingSync> =
        io {
            dao.outboxForOwner(ownerKey).map { entity ->
                PendingSync(
                    id = entity.id, sessionId = entity.sessionId, stage = entity.stage,
                    bodyJson = entity.bodyJson, idempotencyKey = entity.idempotencyKey,
                    attempts = entity.attemptCount,
                )
            }
        }

    override suspend fun removeSync(id: String) {
        io { dao.deleteOutbox(ownerKey, id) }
    }

    override suspend fun bumpSyncAttempt(id: String) {
        io { dao.bumpAttempt(ownerKey, id) }
    }

    // ---- mapping ------------------------------------------------------------

    private fun ScannerSessionEntity.toModel(): ScannerSession = ScannerSession(
        id = id,
        deviceId = deviceId,
        reportType = ScanReportType.entries.firstOrNull { it.wire == reportType }
            ?: ScanReportType.HYGIENE,
        status = ScanStatus.entries.firstOrNull { it.wire == status } ?: ScanStatus.UNKNOWN,
        summary = ScannerJson.mapFromJson(summaryJson),
        startedAt = startedAtEpochMs?.let { Instant.ofEpochMilli(it).toString() },
        completedAt = completedAtEpochMs?.let { Instant.ofEpochMilli(it).toString() },
        createdAt = Instant.ofEpochMilli(createdAtEpochMs).toString(),
    )

    private fun ScannerFinding.toEntity(): ScannerFindingEntity = ScannerFindingEntity(
        id = id,
        ownerKey = ownerKey,
        sessionId = reportId,
        category = category,
        severity = severity.wire,
        title = title,
        description = description,
        evidenceJson = evidence?.let { ScannerJson.toJsonObject(it).toString() },
        confidence = confidence,
        recommendationJson = recommendation?.let { ScannerJson.toJsonObject(it).toString() },
        status = status,
        localOnlyRef = localOnlyRef,
    )

    private fun ScannerFindingEntity.toModel(): ScannerFinding = ScannerFinding(
        id = id,
        reportId = sessionId,
        category = category,
        severity = FindingSeverity.entries.firstOrNull { it.wire == severity } ?: FindingSeverity.INFO,
        title = title,
        description = description,
        evidence = ScannerJson.mapFromJson(evidenceJson),
        confidence = confidence,
        recommendation = ScannerJson.mapFromJson(recommendationJson),
        status = status,
        localOnlyRef = localOnlyRef,
    )

    private fun ScannerJob.toEntity(): ScannerJobEntity = ScannerJobEntity(
        id = id,
        ownerKey = ownerKey,
        sessionId = sessionId,
        kind = kind.wire,
        reportType = reportType.wire,
        status = status.wire,
        progressPercent = progressPercent,
        errorCode = errorCode,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    private fun ScannerJobEntity.toModel(): ScannerJob? {
        val kindModel = ScanJobKind.fromWire(kind) ?: return null
        return ScannerJob(
            id = id, sessionId = sessionId, kind = kindModel,
            reportType = ScanReportType.entries.firstOrNull { it.wire == reportType }
                ?: ScanReportType.HYGIENE,
            status = ScanJobStatus.fromWire(status),
            progressPercent = progressPercent, errorCode = errorCode,
            updatedAtEpochMs = updatedAtEpochMs,
        )
    }

    private fun parseIsoOrNull(value: String): Long? =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
}
