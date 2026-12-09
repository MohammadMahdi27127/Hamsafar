package com.hamsafar.app.feature.scan

data class StorageSnapshot(
    val totalBytes: Long,
    val availableBytes: Long
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedPercent: Int
        get() = if (totalBytes <= 0L) 0 else ((usedBytes * 100.0) / totalBytes).toInt().coerceIn(0, 100)
}

data class RamSnapshot(
    val totalBytes: Long,
    val availableBytes: Long,
    val lowMemory: Boolean
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val availablePercent: Int
        get() = if (totalBytes <= 0L) 0 else ((availableBytes * 100.0) / totalBytes).toInt().coerceIn(0, 100)
}

data class AppStorageItem(
    val packageName: String,
    val appName: String,
    val totalBytes: Long?,
    val appBytes: Long?,
    val dataBytes: Long?,
    val cacheBytes: Long?,
    val lastUsedAtMillis: Long?,
    val isSystemApp: Boolean
)

enum class SecurityRiskLevel { REVIEW, ELEVATED }

data class SecurityFinding(
    val packageName: String,
    val appName: String,
    val riskLevel: SecurityRiskLevel,
    val reasons: List<String>
)

data class ScannedFile(
    val documentUri: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val isExecutableOrApk: Boolean
)

data class DeviceScanReport(
    val storage: StorageSnapshot,
    val ram: RamSnapshot,
    val apps: List<AppStorageItem>,
    val securityFindings: List<SecurityFinding>,
    val usageAccessGranted: Boolean,
    val scannedAtMillis: Long
)

data class ScanUiState(
    val isScanning: Boolean = false,
    val isScanningFolder: Boolean = false,
    val report: DeviceScanReport? = null,
    val scannedFiles: List<ScannedFile> = emptyList(),
    val selectedFolderName: String? = null,
    val error: String? = null,
    val notice: String? = null,
    val pendingDeleteFile: ScannedFile? = null
)
