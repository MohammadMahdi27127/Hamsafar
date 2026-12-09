package com.hamsafar.app.feature.scan

import android.net.Uri

interface ScanRepository {
    suspend fun scanDevice(): DeviceScanReport
    suspend fun scanSelectedFolder(treeUri: Uri): List<ScannedFile>
    suspend fun deleteSelectedFile(documentUri: String): Boolean
    fun hasUsageAccess(): Boolean
}
