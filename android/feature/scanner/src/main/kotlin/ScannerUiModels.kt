package app.hamsafar.android.feature.scanner

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Freshness window for [ScannerController]'s coalesced latest-record cache. */
private const val LOAD_TTL_MS = 1_000L

/**
 * Scanner UI state models (Phase 7 completion, B.12). Pure mappers
 * from the persisted local record (session + local snapshot +
 * findings + jobs + permission states) to per-section states. Every
 * section distinguishes Loading / Empty / Success / Partial
 * (Content with limitations) / Permission Required / Unsupported /
 * Error. No overall security score exists anywhere in this layer,
 * and nothing here claims the device is "secure".
 */
sealed interface ScannerSectionState<out T> {
    data object Loading : ScannerSectionState<Nothing>
    data class Empty(val message: String) : ScannerSectionState<Nothing>
    data class Content<T>(val value: T, val limitations: List<String> = emptyList()) :
        ScannerSectionState<T>
    data class PermissionRequired(val area: String, val message: String) :
        ScannerSectionState<Nothing>
    data class Unsupported(val message: String) : ScannerSectionState<Nothing>
    data class ErrorState(val message: String) : ScannerSectionState<Nothing>
}

data class OverviewUi(
    val status: ScanStatus,
    val reportType: ScanReportType,
    val findingsTotal: Int,
    val findingsBySeverity: Map<String, Int>,
    val jobs: List<ScannerJob>,
    val coverages: List<ScanCoverage>,
    val pendingSyncCount: Int,
    val hasDeviceIdentity: Boolean,
)

data class DeviceUi(val device: DeviceSnapshot?, val memory: MemorySnapshot?)

/** A discovered media file merged across the large/old collector passes. */
data class DiscoveredFileUi(
    val file: FileCandidate,
    val isLarge: Boolean,
    val isOld: Boolean,
)

data class AppsUi(
    val count: Int,
    val apps: List<AppSummary>,
    val note: String?,
    val permissionsByPackage: Map<String, AppPermissionsSnapshot> = emptyMap(),
    val usageByPackage: Map<String, UsageEntry> = emptyMap(),
    val usageWindowHours: Int? = null,
)

data class PermissionsUi(
    val states: List<ScannerPermissionState>,
    val maxDangerousGranted: Int?,
    /** Per-app audit rows from the same scan snapshot (local-only). */
    val perApp: List<AppPermissionsSnapshot> = emptyList(),
)

data class StorageUi(
    val volumes: List<VolumeSnapshot>,
    val largeFileCount: Int,
    val oldFileCount: Int,
    val discoveredFiles: List<DiscoveredFileUi> = emptyList(),
)

data class FindingsUi(val items: List<ScannerFinding>)

data class AccessUi(
    val usageState: ScannerPermissionState?,
    val mediaState: ScannerPermissionState?,
)

object ScannerUiMapper {

    const val USAGE_AREA = "usage"
    const val MEDIA_AREA = "media_files"
    const val APPS_AREA = "apps"

    fun limitationsOf(coverages: List<ScanCoverage>): List<String> =
        coverages
            .filter { it.status != CoverageStatus.COMPLETE && it.status != CoverageStatus.NOT_APPLICABLE }
            .map { coverage ->
                val reason = coverage.reason?.let { " ($it)" }.orEmpty()
                "${coverage.area}: ${coverage.status.wire}$reason"
            }

    private fun permissionRequired(
        coverages: List<ScanCoverage>,
        vararg areas: String,
    ): ScannerSectionState.PermissionRequired? {
        val blocked = coverages.firstOrNull {
            it.area in areas && it.status == CoverageStatus.UNAVAILABLE &&
                it.reason == "permission_required"
        } ?: return null
        return ScannerSectionState.PermissionRequired(
            area = blocked.area,
            message = "Permission required for ${blocked.area}. Grant access in system settings, then run the scan again.",
        )
    }

    fun overview(
        session: ScannerSession?,
        findings: List<ScannerFinding>,
        jobs: List<ScannerJob>,
        coverages: List<ScanCoverage>,
        pendingSyncCount: Int,
        isLoading: Boolean,
    ): ScannerSectionState<OverviewUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) {
            return ScannerSectionState.Empty("No scan yet. Run a scan to see device health information.")
        }
        return ScannerSectionState.Content(
            OverviewUi(
                status = session.status,
                reportType = session.reportType,
                findingsTotal = findings.size,
                findingsBySeverity = findings.groupingBy { it.severity.wire }.eachCount(),
                jobs = jobs,
                coverages = coverages,
                pendingSyncCount = pendingSyncCount,
                hasDeviceIdentity = session.deviceId != null,
            ),
            limitations = limitationsOf(coverages),
        )
    }

    fun device(
        session: ScannerSession?,
        snapshot: ScannerLocalSnapshot?,
        isLoading: Boolean,
    ): ScannerSectionState<DeviceUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) return ScannerSectionState.Empty("No scan yet.")
        if (snapshot == null || (snapshot.device == null && snapshot.memory == null)) {
            val coverages = snapshot?.coverages.orEmpty()
            return if (coverages.any { it.status == CoverageStatus.UNAVAILABLE }) {
                ScannerSectionState.Unsupported("Device information is not available on this device.")
            } else {
                ScannerSectionState.Empty("No device information was collected in the last scan.")
            }
        }
        return ScannerSectionState.Content(
            DeviceUi(device = snapshot.device, memory = snapshot.memory),
            limitations = limitationsOf(snapshot.coverages),
        )
    }

    fun apps(
        session: ScannerSession?,
        snapshot: ScannerLocalSnapshot?,
        isLoading: Boolean,
    ): ScannerSectionState<AppsUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) return ScannerSectionState.Empty("No scan yet.")
        val coverages = snapshot?.coverages.orEmpty()
        permissionRequired(coverages, APPS_AREA)?.let { return it }
        if (snapshot == null) return ScannerSectionState.Empty("No app inventory was collected in the last scan.")
        // Full visible inventory (no artificial cap): the overview count
        // and this list always describe the same scan session records.
        val note = "Apps visible to Hamsafar on this device (platform visibility rules apply)."
        return ScannerSectionState.Content(
            AppsUi(
                count = snapshot.visibleApps.size,
                apps = snapshot.visibleApps,
                note = note,
                permissionsByPackage = snapshot.appPermissions.associateBy { it.packageName },
                usageByPackage = snapshot.usage?.entries.orEmpty().associateBy { it.packageName },
                usageWindowHours = snapshot.usage?.windowHours,
            ),
            limitations = limitationsOf(coverages),
        )
    }

    fun permissions(
        session: ScannerSession?,
        snapshot: ScannerLocalSnapshot?,
        states: List<ScannerPermissionState>,
        isLoading: Boolean,
    ): ScannerSectionState<PermissionsUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) return ScannerSectionState.Empty("No scan yet.")
        if (snapshot == null && states.isEmpty()) {
            return ScannerSectionState.Empty("No permission audit was collected in the last scan.")
        }
        return ScannerSectionState.Content(
            PermissionsUi(
                states = states,
                maxDangerousGranted = snapshot?.maxDangerousGranted,
                perApp = snapshot?.appPermissions.orEmpty(),
            ),
            limitations = limitationsOf(snapshot?.coverages.orEmpty()),
        )
    }

    fun storage(
        session: ScannerSession?,
        snapshot: ScannerLocalSnapshot?,
        findings: List<ScannerFinding>,
        isLoading: Boolean,
    ): ScannerSectionState<StorageUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) return ScannerSectionState.Empty("No scan yet.")
        val coverages = snapshot?.coverages.orEmpty()
        // Volume sizes do not need media permission; a missing media
        // permission is surfaced via limitations (media_files area),
        // not by hiding otherwise-valid storage data. The Files detail
        // distinguishes "no files found" from "permission required" by
        // that same coverage.
        if (snapshot == null) return ScannerSectionState.Empty("No storage information was collected in the last scan.")
        val merged = LinkedHashMap<Long, DiscoveredFileUi>()
        snapshot.largeFiles.forEach { f ->
            merged[f.mediaStoreId] = DiscoveredFileUi(f, isLarge = true, isOld = false)
        }
        snapshot.oldFiles.forEach { f ->
            val prev = merged[f.mediaStoreId]
            merged[f.mediaStoreId] = DiscoveredFileUi(
                file = prev?.file ?: f,
                isLarge = prev?.isLarge ?: false,
                isOld = true,
            )
        }
        return ScannerSectionState.Content(
            StorageUi(
                volumes = snapshot.volumes,
                largeFileCount = snapshot.largeFiles.size,
                oldFileCount = snapshot.oldFiles.size,
                discoveredFiles = merged.values.toList(),
            ),
            limitations = limitationsOf(coverages),
        )
    }

    fun findings(
        session: ScannerSession?,
        findings: List<ScannerFinding>,
        coverages: List<ScanCoverage>,
        isLoading: Boolean,
    ): ScannerSectionState<FindingsUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) return ScannerSectionState.Empty("No scan yet.")
        if (findings.isEmpty()) {
            return ScannerSectionState.Content(
                FindingsUi(emptyList()),
                limitations = limitationsOf(coverages),
            )
        }
        return ScannerSectionState.Content(
            FindingsUi(findings),
            limitations = limitationsOf(coverages),
        )
    }

    fun access(
        session: ScannerSession?,
        states: List<ScannerPermissionState>,
        isLoading: Boolean,
    ): ScannerSectionState<AccessUi> {
        if (isLoading) return ScannerSectionState.Loading
        if (session == null) return ScannerSectionState.Empty("No scan yet.")
        return ScannerSectionState.Content(
            AccessUi(
                usageState = states.firstOrNull { it.area == USAGE_AREA },
                mediaState = states.firstOrNull { it.area == MEDIA_AREA },
            )
        )
    }
}

/**
 * Reads the persisted local record (latest session) and maps it to
 * section states for the Compose UI. Reads are off the main thread
 * by the caller's dispatcher; failures surface as [ScannerSectionState.ErrorState].
 */
class ScannerController(
    private val store: ScannerLocalStore,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {

    private data class Latest(
        val session: ScannerSession?,
        val snapshot: ScannerLocalSnapshot?,
        val findings: List<ScannerFinding>,
        val jobs: List<ScannerJob>,
        val states: List<ScannerPermissionState>,
        val pendingSyncCount: Int,
    )

    // Section loads arrive concurrently (one produceState per section),
    // but all of them read the SAME latest record. Coalesce them:
    // serialized loads under [loadMutex] with a short TTL cache, so one
    // refresh cycle costs one set of store reads instead of seven.
    // Staleness is bounded by the TTL (UI polls at a longer interval).
    private val loadMutex = Mutex()
    private var cachedLatest: Latest? = null
    private var cachedAtMs: Long = 0L

    private suspend fun latest(): Latest {
        loadMutex.withLock {
            val cached = cachedLatest
            if (cached != null && nowMs() - cachedAtMs < LOAD_TTL_MS) {
                return cached
            }
            val loaded = loadLatest()
            cachedLatest = loaded
            cachedAtMs = nowMs()
            return loaded
        }
    }

    private suspend fun loadLatest(): Latest {
        val session = store.sessions()
            .maxByOrNull { it.startedAt ?: it.createdAt ?: "" }
        if (session == null) {
            return Latest(null, null, emptyList(), emptyList(), emptyList(), 0)
        }
        return Latest(
            session = session,
            snapshot = store.localSnapshot(session.id),
            findings = store.findingsFor(session.id),
            jobs = store.jobsFor(session.id),
            states = store.permissionStatesFor(session.id),
            pendingSyncCount = store.pendingSyncs().size,
        )
    }

    private suspend fun <T> section(
        map: (Latest) -> ScannerSectionState<T>,
    ): ScannerSectionState<T> = try {
        map(latest())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ScannerSectionState.ErrorState(e.message ?: "read_error")
    }

    suspend fun overview(): ScannerSectionState<OverviewUi> = section { latest ->
        ScannerUiMapper.overview(
            session = latest.session,
            findings = latest.findings,
            jobs = latest.jobs,
            coverages = latest.snapshot?.coverages.orEmpty(),
            pendingSyncCount = latest.pendingSyncCount,
            isLoading = false,
        )
    }

    suspend fun device(): ScannerSectionState<DeviceUi> =
        section { ScannerUiMapper.device(it.session, it.snapshot, isLoading = false) }

    suspend fun apps(): ScannerSectionState<AppsUi> =
        section { ScannerUiMapper.apps(it.session, it.snapshot, isLoading = false) }

    suspend fun permissions(): ScannerSectionState<PermissionsUi> = section {
        ScannerUiMapper.permissions(it.session, it.snapshot, it.states, isLoading = false)
    }

    suspend fun storage(): ScannerSectionState<StorageUi> = section {
        ScannerUiMapper.storage(it.session, it.snapshot, it.findings, isLoading = false)
    }

    suspend fun findings(): ScannerSectionState<FindingsUi> = section {
        ScannerUiMapper.findings(
            it.session, it.findings, it.snapshot?.coverages.orEmpty(), isLoading = false,
        )
    }

    suspend fun access(): ScannerSectionState<AccessUi> =
        section { ScannerUiMapper.access(it.session, it.states, isLoading = false) }
}
