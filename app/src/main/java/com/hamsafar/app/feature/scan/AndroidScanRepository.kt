package com.hamsafar.app.feature.scan

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import android.app.usage.StorageStatsManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.database.Cursor
import android.os.StatFs
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidScanRepository(context: Context) : ScanRepository {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    override fun hasUsageAccess(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            appContext.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    override suspend fun scanDevice(): DeviceScanReport = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val storage = readStorage()
        val ram = readRam()
        val usageGranted = hasUsageAccess()
        val usageByPackage = if (usageGranted) readUsageStats(now) else emptyMap()
        val installedApps = readLaunchableApps()

        val appItems = installedApps.map { appInfo ->
            val packageName = appInfo.packageName
            val usage = usageByPackage[packageName]
            val storageStats = if (usageGranted) readPackageStorage(packageName) else null
            val total = storageStats?.let { it.appBytes + it.dataBytes + it.cacheBytes }
            AppStorageItem(
                packageName = packageName,
                appName = runCatching { packageManager.getApplicationLabel(appInfo).toString() }
                    .getOrDefault(packageName),
                totalBytes = total,
                appBytes = storageStats?.appBytes,
                dataBytes = storageStats?.dataBytes,
                cacheBytes = storageStats?.cacheBytes,
                lastUsedAtMillis = usage?.lastTimeUsed?.takeIf { it > 0L },
                isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            )
        }.sortedWith(
            compareByDescending<AppStorageItem> { it.lastUsedAtMillis?.let { lastUsed -> isInactive(lastUsed, now) } == true }
                .thenByDescending { it.totalBytes ?: -1L }
        )

        DeviceScanReport(
            storage = storage,
            ram = ram,
            apps = appItems,
            securityFindings = inspectInstalledApps(installedApps),
            usageAccessGranted = usageGranted,
            scannedAtMillis = now
        )
    }

    private fun readStorage(): StorageSnapshot {
        // The primary shared-storage path reflects the space users see in the phone's file manager.
        @Suppress("DEPRECATION")
        val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
        return StorageSnapshot(
            totalBytes = stat.totalBytes,
            availableBytes = stat.availableBytes
        )
    }

    private fun readRam(): RamSnapshot {
        val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        return RamSnapshot(
            totalBytes = memory.totalMem,
            availableBytes = memory.availMem,
            lowMemory = memory.lowMemory
        )
    }

    private fun readUsageStats(now: Long): Map<String, android.app.usage.UsageStats> {
        val manager = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = now - FIVE_YEARS_MILLIS
        return runCatching {
            manager.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, start, now)
                .orEmpty()
                .groupBy { it.packageName }
                .mapValues { (_, entries) -> entries.maxByOrNull { it.lastTimeUsed }!! }
        }.getOrDefault(emptyMap())
    }

    private fun readPackageStorage(packageName: String): android.app.usage.StorageStats? {
        return runCatching {
            val storageManager = appContext.getSystemService(StorageManager::class.java)
            val statsManager = appContext.getSystemService(StorageStatsManager::class.java)
            val volumeUuid = storageManager.getUuidForPath(Environment.getDataDirectory())
            statsManager.queryStatsForPackage(volumeUuid, packageName, Process.myUserHandle())
        }.getOrNull()
    }

    private fun readLaunchableApps(): List<ApplicationInfo> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(launcherIntent, 0)
        }
        return activities.mapNotNull { it.activityInfo?.applicationInfo }
            .filter { it.packageName != appContext.packageName }
            .distinctBy { it.packageName }
    }

    private fun inspectInstalledApps(apps: List<ApplicationInfo>): List<SecurityFinding> {
        val findings = ArrayList<SecurityFinding>()
        apps.filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }.forEach { app ->
            val requested = readRequestedPermissions(app.packageName)
            val sensitive = requested.intersect(SENSITIVE_PERMISSIONS)
            val installer = readInstallerPackage(app.packageName)
            val debuggable = (app.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val testOnly = (app.flags and ApplicationInfo.FLAG_TEST_ONLY) != 0
            val reasons = buildList {
                if (debuggable) add("نسخه نصب‌شده با قابلیت اشکال‌زدایی ساخته شده است.")
                if (testOnly) add("برنامه با پرچم آزمایشی نصب شده است.")
                if (sensitive.size >= 3) {
                    add("چند مجوز حساس درخواست شده است (${sensitive.size} مورد).")
                }
                if (installer == null && sensitive.isNotEmpty()) {
                    add("منبع نصب برنامه قابل تشخیص نیست.")
                }
            }
            if (reasons.isNotEmpty()) {
                val elevated = debuggable || testOnly || (installer == null && sensitive.size >= 3)
                findings += SecurityFinding(
                    packageName = app.packageName,
                    appName = runCatching { packageManager.getApplicationLabel(app).toString() }
                        .getOrDefault(app.packageName),
                    riskLevel = if (elevated) SecurityRiskLevel.ELEVATED else SecurityRiskLevel.REVIEW,
                    reasons = reasons
                )
            }
        }
        return findings.sortedByDescending { it.riskLevel == SecurityRiskLevel.ELEVATED }
            .take(MAX_SECURITY_FINDINGS)
    }

    private fun readRequestedPermissions(packageName: String): Set<String> {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            }
            info.requestedPermissions.orEmpty().toSet()
        }.getOrDefault(emptySet())
    }

    private fun readInstallerPackage(packageName: String): String? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                packageManager.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstallerPackageName(packageName)
            }
        }.getOrNull()
    }

    override suspend fun scanSelectedFolder(treeUri: Uri): List<ScannedFile> = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val result = ArrayList<ScannedFile>()
        val visited = HashSet<String>()
        collectFiles(treeUri, rootId, 0, visited, result)
        result.sortedWith(
            compareBy<ScannedFile> { it.lastModifiedMillis.takeIf { time -> time > 0L } ?: Long.MAX_VALUE }
                .thenByDescending { it.sizeBytes }
        )
    }

    private fun collectFiles(
        treeUri: Uri,
        parentDocumentId: String,
        depth: Int,
        visited: MutableSet<String>,
        output: MutableList<ScannedFile>
    ) {
        if (depth > MAX_FOLDER_DEPTH || output.size >= MAX_FOLDER_FILES) return
        if (!visited.add(parentDocumentId)) return

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        runCatching {
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext() && output.size < MAX_FOLDER_FILES) {
                    val documentId = cursor.stringValue(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        ?: continue
                    val name = cursor.stringValue(DocumentsContract.Document.COLUMN_DISPLAY_NAME) ?: "بدون نام"
                    val mimeType = cursor.stringValue(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        ?: "application/octet-stream"
                    if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                        collectFiles(treeUri, documentId, depth + 1, visited, output)
                    } else {
                        val size = cursor.longValue(DocumentsContract.Document.COLUMN_SIZE)
                        val modified = cursor.longValue(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                        output += ScannedFile(
                            documentUri = documentUri.toString(),
                            name = name,
                            mimeType = mimeType,
                            sizeBytes = size,
                            lastModifiedMillis = modified,
                            isExecutableOrApk = isExecutableFile(name, mimeType)
                        )
                    }
                }
            }
        }
    }

    override suspend fun deleteSelectedFile(documentUri: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            DocumentsContract.deleteDocument(
                appContext.contentResolver,
                Uri.parse(documentUri)
            )
        }.getOrDefault(false)
    }

    private fun isExecutableFile(name: String, mimeType: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.US)
        return extension in EXECUTABLE_EXTENSIONS ||
            mimeType == "application/vnd.android.package-archive"
    }

    private fun isInactive(lastUsedAtMillis: Long, now: Long): Boolean =
        now - lastUsedAtMillis >= TWO_MONTHS_MILLIS

    private fun Cursor.stringValue(column: String): String? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getString(index) else null
    }

    private fun Cursor.longValue(column: String): Long {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getLong(index) else 0L
    }

    private companion object {
        const val MAX_SECURITY_FINDINGS = 80
        const val MAX_FOLDER_DEPTH = 8
        const val MAX_FOLDER_FILES = 2_000
        const val FIVE_YEARS_MILLIS = 5L * 365L * 24L * 60L * 60L * 1_000L
        const val TWO_MONTHS_MILLIS = 60L * 24L * 60L * 60L * 1_000L

        val EXECUTABLE_EXTENSIONS = setOf(
            "apk", "dex", "jar", "sh", "bat", "cmd", "exe", "msi", "vbs", "ps1"
        )
        val SENSITIVE_PERMISSIONS = setOf(
            android.Manifest.permission.READ_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.READ_CALL_LOG,
            android.Manifest.permission.WRITE_CALL_LOG,
            android.Manifest.permission.REQUEST_INSTALL_PACKAGES,
            android.Manifest.permission.SYSTEM_ALERT_WINDOW,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.WRITE_CONTACTS,
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            android.Manifest.permission.READ_PHONE_STATE
        )
    }
}
