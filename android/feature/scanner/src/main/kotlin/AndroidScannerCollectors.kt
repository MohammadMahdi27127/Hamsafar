package app.hamsafar.android.feature.scanner

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.os.Process
import java.io.File

/**
 * Android framework collectors (Phase 7). Every value the platform
 * withholds becomes null + explicit coverage — PackageManager here is
 * visibility-filtered by the platform, so "package absent" is always
 * reported as not-visible/unknown, never as not-installed (B.3.2).
 * No All-Files-Access: media discovery uses MediaStore only.
 */
class AndroidDeviceInfoCollector(private val context: Context) : DeviceInfoCollector {
    override suspend fun collect(): Pair<DeviceSnapshot, ScanCoverage> {
        val snapshot = DeviceSnapshot(
            model = Build.MODEL,
            manufacturer = Build.MANUFACTURER,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            patchLevel = Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() },
        )
        val coverage = if (snapshot.patchLevel == null) {
            ScanCoverage("device", CoverageStatus.LIMITED, "patch_level_unavailable")
        } else {
            ScanCoverage("device", CoverageStatus.COMPLETE)
        }
        return snapshot to coverage
    }
}

class AndroidMemoryCollector(private val context: Context) : MemoryCollector {
    override suspend fun collect(): Pair<MemorySnapshot, ScanCoverage> {
        val manager = context.getSystemService(ActivityManager::class.java)
            ?: return MemorySnapshot(null, null, null, null) to
                ScanCoverage("memory", CoverageStatus.UNAVAILABLE, "activity_manager_unavailable")
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return MemorySnapshot(
            totalBytes = info.totalMem.takeIf { it > 0 },
            availableBytes = info.availMem,
            thresholdBytes = info.threshold,
            lowMemory = info.lowMemory,
        ) to ScanCoverage("memory", CoverageStatus.COMPLETE)
    }
}

class AndroidStorageCollector(private val context: Context) : StorageCollector {
    override suspend fun collect(): Pair<StorageSnapshot, ScanCoverage> {
        val volumes = mutableListOf<VolumeSnapshot>()
        fun addVolume(key: String, dir: File?) {
            if (dir == null) return
            try {
                val stat = StatFs(dir.absolutePath)
                volumes += VolumeSnapshot(
                    locationKey = key,
                    totalBytes = stat.totalBytes.takeIf { it > 0 },
                    availableBytes = stat.availableBytes,
                )
            } catch (e: Exception) {
                // Volume not readable right now: omitted, coverage says limited.
            }
        }
        addVolume("internal", context.filesDir)
        @Suppress("DEPRECATION")
        addVolume("external_files", context.getExternalFilesDir(null))
        // Environment.getDataDirectory() may equal filesDir's volume; not duplicated.
        // getExternalFilesDir usually sits on the SAME /data partition
        // as filesDir: identical (total, available) means the same
        // filesystem sampled twice — keep only the first listing so
        // the UI never presents one partition as two volumes.
        val deduped = volumes.distinctBy { it.totalBytes to it.availableBytes }
        val coverage = if (deduped.isEmpty()) {
            ScanCoverage("storage", CoverageStatus.UNAVAILABLE, "no_readable_volume")
        } else {
            ScanCoverage("storage", CoverageStatus.COMPLETE)
        }
        return StorageSnapshot(deduped) to coverage
    }
}

class AndroidInstalledAppsCollector(private val context: Context) : InstalledAppsCollector {
    override suspend fun collectPage(offset: Int, limit: Int): Pair<List<AppSummary>, ScanCoverage> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val all: List<PackageInfo> = pm.getInstalledPackages(0)
        val page = all.drop(offset).take(limit)
        val summaries = page.map { info ->
            val appInfo: ApplicationInfo? = info.applicationInfo
            AppSummary(
                packageName = info.packageName,
                label = appInfo?.let { pm.getApplicationLabel(it)?.toString() },
                versionName = info.versionName,
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    @Suppress("DEPRECATION") info.versionCode.toLong()
                },
                firstInstallEpochMs = info.firstInstallTime.takeIf { it > 0 },
                lastUpdateEpochMs = info.lastUpdateTime.takeIf { it > 0 },
                storageBytes = appStorageBytes(pm, info),
            )
        }
        // Visibility-filtered by the platform: absence != not installed.
        // With QUERY_ALL_PACKAGES granted the query is not filtered,
        // so the result is complete; without it, report LIMITED.
        @Suppress("DEPRECATION")
        val allVisible = pm.checkPermission(
            android.Manifest.permission.QUERY_ALL_PACKAGES, context.packageName,
        ) == PackageManager.PERMISSION_GRANTED
        val coverage = if (allVisible) {
            ScanCoverage("apps", CoverageStatus.COMPLETE)
        } else {
            ScanCoverage("apps", CoverageStatus.LIMITED, "package_visibility_filtered")
        }
        return summaries to coverage
    }

    override suspend fun storageBytesFor(packageName: String): Long? {
        val pm = context.packageManager
        val info = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        return appStorageBytes(pm, info)
    }

    fun detailsFor(packageName: String): AppSummary? {
        val pm = context.packageManager
        val info = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        return AppSummary(
            packageName = info.packageName,
            label = info.applicationInfo?.let { pm.getApplicationLabel(it)?.toString() },
            versionName = info.versionName,
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION") info.versionCode.toLong()
            },
            firstInstallEpochMs = info.firstInstallTime.takeIf { it > 0 },
            lastUpdateEpochMs = info.lastUpdateTime.takeIf { it > 0 },
            storageBytes = appStorageBytes(pm, info),
        )
    }

    /**
     * Per-app size via the public [StorageStatsManager] (API 26+).
     * Querying another uid's stats requires Usage Access on most
     * builds; any SecurityException/restriction becomes null
     * (unknown), never a guessed zero. Hidden size APIs are not used.
     */
    private fun appStorageBytes(pm: PackageManager, info: PackageInfo): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val manager = context.getSystemService(StorageStatsManager::class.java) ?: return null
        val appInfo: ApplicationInfo = info.applicationInfo ?: return null
        return runCatching {
            val stats = manager.queryStatsForUid(
                android.os.storage.StorageManager.UUID_DEFAULT,
                appInfo.uid,
            )
            (stats.appBytes + stats.dataBytes + stats.cacheBytes).takeIf { it >= 0 }
        }.getOrNull()
    }
}

class AndroidAppPermissionsCollector(private val context: Context) : AppPermissionsCollector {
    override suspend fun collect(packageName: String): Pair<AppPermissionsSnapshot?, ScanCoverage> {
        val pm = context.packageManager
        val info = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        } catch (e: PackageManager.NameNotFoundException) {
            return null to ScanCoverage("permissions", CoverageStatus.UNKNOWN, "package_not_visible")
        }
        return snapshotOf(pm, info) to ScanCoverage("permissions", CoverageStatus.COMPLETE)
    }

    override suspend fun collectForVisibleApps(apps: List<AppSummary>): List<AppPermissionsSnapshot> =
        apps.mapNotNull { collect(it.packageName).first }

    private fun snapshotOf(pm: PackageManager, info: PackageInfo): AppPermissionsSnapshot {
        val requested = info.requestedPermissions?.toList().orEmpty()
        val flags = info.requestedPermissionsFlags ?: IntArray(0)
        val granted = mutableListOf<String>()
        val dangerous = mutableListOf<String>()
        requested.forEachIndexed { index, permission ->
            val isGranted = index < flags.size &&
                (flags[index] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            if (isGranted) {
                granted += permission
                if (isDangerous(pm, permission)) dangerous += permission
            }
        }
        return AppPermissionsSnapshot(
            packageName = info.packageName,
            requestedPermissions = requested,
            grantedDangerousCount = dangerous.size,
            grantedPermissions = granted,
            dangerousPermissions = dangerous,
        )
    }

    private fun isDangerous(pm: PackageManager, permission: String): Boolean = try {
        val permissionInfo = pm.getPermissionInfo(permission, 0)
        (permissionInfo.protectionLevel and 0x0f) == PermissionInfo.PROTECTION_DANGEROUS
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}

class AndroidUsageStatsCollector(private val context: Context) : UsageStatsCollector {
    override suspend fun collect(windowHours: Int): Pair<UsageSnapshot?, ScanCoverage> {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val granted = ops != null && ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
        if (!granted) {
            return null to ScanCoverage("usage", CoverageStatus.UNAVAILABLE, "permission_required")
        }
        val manager = context.getSystemService(UsageStatsManager::class.java)
            ?: return null to ScanCoverage("usage", CoverageStatus.UNAVAILABLE, "usage_stats_unavailable")
        val end = System.currentTimeMillis()
        val begin = end - windowHours.toLong() * 60 * 60 * 1000
        val stats = try {
            manager.queryUsageStats(UsageStatsManager.INTERVAL_BEST, begin, end)
        } catch (e: Exception) {
            null
        }
        if (stats.isNullOrEmpty()) {
            return null to ScanCoverage("usage", CoverageStatus.UNAVAILABLE, "no_usage_data")
        }
        val entries = stats
            .filter { it.totalTimeInForeground > 0 }
            .map {
                UsageEntry(
                    it.packageName,
                    it.totalTimeInForeground,
                    it.lastTimeUsed.takeIf { t -> t > 0 },
                )
            }
        return UsageSnapshot(windowHours, entries) to ScanCoverage("usage", CoverageStatus.COMPLETE)
    }
}

class AndroidMediaFilesCollector(private val context: Context) : MediaFilesCollector {

    override suspend fun findLarge(minSizeBytes: Long, limit: Int): Pair<List<FileCandidate>, ScanCoverage> =
        queryFiles(selection = "${MediaStore.Files.FileColumns.SIZE} >= ?", args = arrayOf(minSizeBytes.toString()), limit = limit)

    override suspend fun findOld(olderThanEpochMs: Long, limit: Int): Pair<List<FileCandidate>, ScanCoverage> =
        queryFiles(
            selection = "${MediaStore.Files.FileColumns.DATE_MODIFIED} < ?",
            args = arrayOf((olderThanEpochMs / 1000).toString()), limit = limit,
        )

    private fun queryFiles(selection: String, args: Array<String>, limit: Int): Pair<List<FileCandidate>, ScanCoverage> {
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
        )
        val results = mutableListOf<FileCandidate>()
        try {
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modifiedIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                while (cursor.moveToNext() && results.size < limit) {
                    results += FileCandidate(
                        mediaStoreId = cursor.getLong(idIdx),
                        sizeBytes = cursor.getLong(sizeIdx),
                        modifiedAtEpochMs = cursor.getLong(modifiedIdx) * 1000,
                        localDisplayName = if (nameIdx >= 0) cursor.getString(nameIdx) else null,
                        mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null,
                    )
                }
            }
        } catch (e: SecurityException) {
            return results to ScanCoverage("media_files", CoverageStatus.UNAVAILABLE, "permission_required")
        } catch (e: Exception) {
            return results to ScanCoverage("media_files", CoverageStatus.UNKNOWN, "query_failed")
        }
        val coverage = if (results.isEmpty()) {
            ScanCoverage("media_files", CoverageStatus.LIMITED, "permitted_scope_only")
        } else {
            ScanCoverage("media_files", CoverageStatus.COMPLETE)
        }
        return results to coverage
    }
}

class AndroidSecurityCollector(private val context: Context) : SecurityCollector {
    override suspend fun collect(): Pair<SecurityPosture, ScanCoverage> {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val posture = SecurityPosture(
            apiLevel = Build.VERSION.SDK_INT,
            patchLevel = Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() },
            deviceSecure = keyguard?.isDeviceSecure,
        )
        val coverage = if (posture.patchLevel == null || posture.deviceSecure == null) {
            ScanCoverage("security", CoverageStatus.LIMITED, "indicators_unavailable")
        } else {
            ScanCoverage("security", CoverageStatus.COMPLETE)
        }
        return posture to coverage
    }
}
