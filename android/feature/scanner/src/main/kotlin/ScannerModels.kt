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

/** Local-only: [label]/[versionName] stay on device. */
data class AppSummary(val packageName: String, val label: String?, val versionName: String?)

data class AppPermissionsSnapshot(
    val packageName: String,
    /** Local-only full list; only aggregates may sync. */
    val requestedPermissions: List<String>,
    val grantedDangerousCount: Int,
)

data class UsageEntry(val packageName: String, val foregroundMs: Long)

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
    val remediation: Map<String, Any?>? = null,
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
