package app.hamsafar.android.feature.scanner

/**
 * Collector boundaries (Phase 7, Appendix B.3/B.4).
 *
 * Each collector reads exactly one Android surface, returns a snapshot
 * plus its [ScanCoverage], and must never fabricate values the
 * platform withheld: unknown -> null + LIMITED/UNAVAILABLE coverage.
 * Implementations live in `AndroidScannerCollectors` (framework APIs);
 * the pure finding rules consume only these snapshots, which keeps
 * the policy logic unit-testable without a device.
 *
 * Permission honesty (B.4/B.11): usage stats require the user-granted
 * Usage Access special app-op; MediaStore file discovery works only
 * inside the media the app may read (own media + granted media
 * permissions) — Phase 7 never requests All-Files-Access.
 */
fun interface DeviceInfoCollector {
    suspend fun collect(): Pair<DeviceSnapshot, ScanCoverage>
}

fun interface MemoryCollector {
    suspend fun collect(): Pair<MemorySnapshot, ScanCoverage>
}

fun interface StorageCollector {
    suspend fun collect(): Pair<StorageSnapshot, ScanCoverage>
}

fun interface InstalledAppsCollector {
    /** One bounded page of *visible* packages (platform-filtered). */
    suspend fun collectPage(offset: Int, limit: Int): Pair<List<AppSummary>, ScanCoverage>

    /**
     * Per-app size (app+data+cache) via the platform storage-stats
     * API, or null when Android withholds it (no Usage Access /
     * restricted) — never a guessed zero. Default: unsupported.
     */
    suspend fun storageBytesFor(packageName: String): Long? = null
}

interface AppPermissionsCollector {
    suspend fun collect(packageName: String): Pair<AppPermissionsSnapshot?, ScanCoverage>
    suspend fun collectForVisibleApps(apps: List<AppSummary>): List<AppPermissionsSnapshot>
}

fun interface UsageStatsCollector {
    suspend fun collect(windowHours: Int): Pair<UsageSnapshot?, ScanCoverage>
}

interface MediaFilesCollector {
    suspend fun findLarge(minSizeBytes: Long, limit: Int): Pair<List<FileCandidate>, ScanCoverage>
    suspend fun findOld(olderThanEpochMs: Long, limit: Int): Pair<List<FileCandidate>, ScanCoverage>
}

fun interface SecurityCollector {
    suspend fun collect(): Pair<SecurityPosture, ScanCoverage>
}

/** All collectors a scan run needs; assembled by DI with Android impls. */
class ScannerCollectors(
    val device: DeviceInfoCollector,
    val memory: MemoryCollector,
    val storage: StorageCollector,
    val apps: InstalledAppsCollector,
    val permissions: AppPermissionsCollector,
    val usage: UsageStatsCollector,
    val mediaFiles: MediaFilesCollector,
    val security: SecurityCollector,
)
