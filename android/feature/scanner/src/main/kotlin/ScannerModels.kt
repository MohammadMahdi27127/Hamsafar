package app.hamsafar.android.feature.scanner

/**
 * Scanner domain models (Phase 7, Appendix B.2/B.5/B.9).
 *
 * Two tiers are kept strictly apart:
 *  - **Local-only** snapshots/findings may carry package names, labels,
 *    MediaStore ids and display names. They live only in the on-device
 *    store and are never serialised for sync (leakage test:
 *    `ScannerJson` builds payloads only from the *synced* fields).
 *  - **Synced** session/finding fields mirror the backend contract
 *    (`scanner_reports` / `scanner_findings`): summaries and minimal,
 *    redacted evidence only (B.10/B.11). Raw file names/paths/contents
 *    and granular usage history never appear here.
 *
 * Platform-unavailable data is represented explicitly
 * ([CoverageStatus]) — "unknown/unavailable", never a guessed zero
 * or an empty success (B.11, PermissionGateway contract).
 */

/** Wire values are the canonical `scanner_reports.report_type` set. */
enum class ScanReportType(val wire: String) {
    INVENTORY("inventory"),
    PERMISSIONS("permissions"),
    STORAGE("storage"),
    HYGIENE("hygiene"),
}

enum class ScanStatus(val wire: String) {
    QUEUED("queued"), RUNNING("running"), COMPLETED("completed"),
    PARTIAL("partial"), FAILED("failed"), CANCELLED("cancelled"), UNKNOWN("unknown"),
}

enum class CoverageStatus(val wire: String) {
    COMPLETE("complete"), LIMITED("limited"), UNAVAILABLE("unavailable"),
    UNKNOWN("unknown"), NOT_APPLICABLE("not_applicable"),
}

/** B.9 tool-result status vocabulary (distinct from session [ScanStatus]). */
enum class ToolStatus(val wire: String) {
    SUCCEEDED("succeeded"), PARTIAL("partial"), PERMISSION_REQUIRED("permission_required"),
    PERMISSION_REVOKED("permission_revoked"), UNSUPPORTED("unsupported"),
    CANCELLED("cancelled"), FAILED("failed"), EXPIRED("expired"),
    REJECTED_BY_POLICY("rejected_by_policy"),
}

enum class FindingSeverity(val wire: String) {
    INFO("info"), LOW("low"), MEDIUM("medium"), HIGH("high"), CRITICAL("critical"),
}

/** One collection area's reach in a scan, with a machine-readable reason. */
data class ScanCoverage(
    val area: String,
    val status: CoverageStatus,
    val reason: String? = null,
)

// ---- Local-only snapshots (never synced as-is) ----------------------------

data class DeviceSnapshot(
    val model: String?, val manufacturer: String?,
    val androidVersion: String?, val apiLevel: Int?, val patchLevel: String?,
)

data class MemorySnapshot(
    val totalBytes: Long?, val availableBytes: Long?,
    val thresholdBytes: Long?, val lowMemory: Boolean?,
)

data class VolumeSnapshot(
    /** Coarse location key ("internal"/"external_files"), never a path. */
    val locationKey: String, val totalBytes: Long?, val availableBytes: Long?,
)

data class StorageSnapshot(val volumes: List<VolumeSnapshot>)

/** Local-only: [label]/[versionName] stay on device. Null metadata means
 *  the platform withheld it — never a fabricated zero. */
data class AppSummary(
    val packageName: String,
    val label: String?,
    val versionName: String?,
    val versionCode: Long? = null,
    val firstInstallEpochMs: Long? = null,
    val lastUpdateEpochMs: Long? = null,
    /** App+data+cache size from StorageStatsManager; null = unavailable. */
    val storageBytes: Long? = null,
)

data class AppPermissionsSnapshot(
    val packageName: String,
    /** Local-only full list; only aggregates may sync. */
    val requestedPermissions: List<String>,
    val grantedDangerousCount: Int,
    /** Requested permissions actually granted (observable via flags). */
    val grantedPermissions: List<String> = emptyList(),
    /** Granted subset whose protection level is dangerous. */
    val dangerousPermissions: List<String> = emptyList(),
)

data class UsageEntry(
    val packageName: String,
    val foregroundMs: Long,
    val lastUsedEpochMs: Long? = null,
)

data class UsageSnapshot(val windowHours: Int, val entries: List<UsageEntry>)

/** Local-only: [mediaStoreId]/[localDisplayName] never sync (§B.11). */
data class FileCandidate(
    val mediaStoreId: Long,
    val sizeBytes: Long,
    val modifiedAtEpochMs: Long,
    val localDisplayName: String?,
    val mimeType: String?,
)

data class SecurityPosture(
    val apiLevel: Int?, val patchLevel: String?, val deviceSecure: Boolean?,
)

/** Everything one scan collected, pre-finding-derivation. */
data class ScanBundle(
    val device: DeviceSnapshot? = null,
    val memory: MemorySnapshot? = null,
    val storage: StorageSnapshot? = null,
    val visibleApps: List<AppSummary>? = null,
    val appPermissions: List<AppPermissionsSnapshot>? = null,
    val usage: UsageSnapshot? = null,
    val largeFiles: List<FileCandidate> = emptyList(),
    val oldFiles: List<FileCandidate> = emptyList(),
    val security: SecurityPosture? = null,
    val coverages: List<ScanCoverage> = emptyList(),
)

// ---- Synced-mirror models ----------------------------------------------------

/**
 * A finding. [localOnlyRef] (opaque MediaStore id / local key) and any
 * display data are excluded from sync JSON by construction — evidence
 * maps built by [ScannerFindingFactory] contain only aggregates.
 */
data class ScannerFinding(
    val id: String,
    val reportId: String,
    val category: String,
    val severity: FindingSeverity,
    val title: String,
    val description: String? = null,
    val evidence: Map<String, Any?>? = null,
    val confidence: Double? = null,
    /** Canonical name (Appendix B.6): versioned suggested-action guidance.
     *  Execution requests are the separate ScannerActionRequest concept;
     *  a recommendation is never an applied fix. */
    val recommendation: Map<String, Any?>? = null,
    val status: String = "open",
    val localOnlyRef: String? = null,
)

data class ScannerSession(
    val id: String,
    val deviceId: String?,
    val reportType: ScanReportType,
    val status: ScanStatus,
    /** Aggregate-only summary (counts/buckets/coverage), size-capped server-side. */
    val summary: Map<String, Any?>? = null,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val createdAt: String? = null,
)

/** Outcome of one sync attempt against the backend scanner endpoints. */
data class ScanSyncOutcome(val accepted: Int, val rejected: Int)

// ---- Jobs & permission states (Phase 7 completion, Appendix B.6/B.7) -------

/** Independent scan-job categories (B.7). Each runs and fails on its own. */
enum class ScanJobKind(val wire: String) {
    DEVICE_OVERVIEW("device_overview"),
    APP_INVENTORY("app_inventory"),
    PERMISSION_AUDIT("permission_audit"),
    USAGE_ANALYSIS("usage_analysis"),
    STORAGE_ANALYSIS("storage_analysis"),
    SECURITY_CHECKS("security_checks");

    companion object {
        fun fromWire(wire: String?): ScanJobKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** B.6 job status vocabulary. */
enum class ScanJobStatus(val wire: String) {
    QUEUED("queued"), RUNNING("running"), COMPLETED("completed"),
    PARTIAL("partial"), BLOCKED_BY_PERMISSION("blocked_by_permission"),
    FAILED("failed"), CANCELLED("cancelled"), UNKNOWN("unknown");

    companion object {
        fun fromWire(wire: String?): ScanJobStatus = entries.firstOrNull { it.wire == wire } ?: UNKNOWN
    }
}

data class ScannerJob(
    val id: String,
    val sessionId: String,
    val kind: ScanJobKind,
    val reportType: ScanReportType,
    val status: ScanJobStatus,
    val progressPercent: Int? = null,
    val errorCode: String? = null,
    val updatedAtEpochMs: Long = 0L,
)

/**
 * Persisted OS-permission state for one collection area (B.6
 * ScannerPermissionState). [state] vocabulary: `available`, `limited`,
 * `permission_required`, `unavailable`, `unknown`. This is a record
 * of the last observed state only — collectors re-check the real OS
 * permission on every execution and never trust this cache.
 */
data class ScannerPermissionState(
    val area: String,
    val state: String,
    val reason: String? = null,
    val observedAtEpochMs: Long = 0L,
)

/**
 * LOCAL-ONLY snapshot persisted next to a session for the Scanner UI
 * (device/apps/volumes detail). Stored only in the on-device Room
 * database; sync payloads are built exclusively from
 * [ScannerSession.summary] and finding evidence aggregates.
 */
data class ScannerLocalSnapshot(
    val device: DeviceSnapshot? = null,
    val memory: MemorySnapshot? = null,
    val volumes: List<VolumeSnapshot> = emptyList(),
    val visibleApps: List<AppSummary> = emptyList(),
    val maxDangerousGranted: Int? = null,
    val coverages: List<ScanCoverage> = emptyList(),
    /** Per-app permission audit (local-only detail for Apps/Permissions). */
    val appPermissions: List<AppPermissionsSnapshot> = emptyList(),
    /** Usage window entries (local-only; null = Usage Access unavailable). */
    val usage: UsageSnapshot? = null,
    /** MediaStore candidates found by this scan (local-only detail). */
    val largeFiles: List<FileCandidate> = emptyList(),
    val oldFiles: List<FileCandidate> = emptyList(),
)
