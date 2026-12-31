package app.hamsafar.android.feature.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.permissions.AndroidToolPermissionIds
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android-side Scanner tools (Phase 7, Appendix B.4): the executors
 * behind the backend manifests in `app/agent/scanner_tools.py`.
 *
 * Dispatch flow is unchanged: Central Agent -> Tool Registry ->
 * Policy -> device delivery -> :core:tool-runtime (schema +
 * permission checks) -> these executors. Results are typed and
 * minimal (B.9): every output carries a tool-level `status`, plus
 * `coverage`/`limitations` so unavailable data is never dressed up
 * as a clean bill of health. File app-name/label data stays out of
 * tool outputs (local store only, B.11); outputs carry ids and
 * aggregates the user asked the agent to inspect.
 *
 * Phase 7 registers NO destructive tool: uninstall/delete manifests
 * stay unregistered on both sides until per-item confirmation +
 * local re-validation exist and are verified (brief §3, B.4).
 */
class ScannerLocalTools(
    private val context: Context,
    private val collectors: ScannerCollectors,
    private val clockIso: () -> String,
) {
    private fun manifest(
        toolId: String,
        title: String,
        permissionIds: Set<String> = emptySet(),
    ) = LocalToolManifest(
        toolId = toolId,
        schemaVersion = 1,
        titleKey = title,
        descriptionKey = title,
        requiresConfirmation = false,
        permissionIds = permissionIds,
    )

    private fun envelope(
        status: ToolStatus,
        coverage: ScanCoverage?,
        limitations: List<String> = emptyList(),
    ): JSONObject {
        val obj = JSONObject()
        obj.put("status", status.wire)
        obj.put("observed_at", clockIso())
        val cov = JSONObject()
        if (coverage != null) {
            cov.put("area", coverage.area)
            cov.put("status", coverage.status.wire)
            cov.put("reason", coverage.reason ?: JSONObject.NULL)
        }
        obj.put("coverage", cov)
        val arr = JSONArray()
        limitations.forEach { arr.put(it) }
        obj.put("limitations", arr)
        return obj
    }

    private fun payload(request: LocalToolRequest): JSONObject =
        try {
            JSONObject(request.payloadJson.ifBlank { "{}" })
        } catch (e: Exception) {
            JSONObject()
        }

    private fun statusFor(coverage: ScanCoverage): ToolStatus = when (coverage.status) {
        CoverageStatus.COMPLETE -> ToolStatus.SUCCEEDED
        CoverageStatus.LIMITED -> ToolStatus.PARTIAL
        CoverageStatus.UNAVAILABLE ->
            if (coverage.reason == "permission_required") ToolStatus.PERMISSION_REQUIRED
            else ToolStatus.UNSUPPORTED
        CoverageStatus.UNKNOWN -> ToolStatus.FAILED
        CoverageStatus.NOT_APPLICABLE -> ToolStatus.SUCCEEDED
    }

    fun executors(): List<LocalToolExecutor> = listOf(
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_device_info", "Device info")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val (snapshot, coverage) = collectors.device.collect()
                val out = envelope(statusFor(coverage), coverage)
                val device = JSONObject()
                device.put("model", snapshot.model ?: JSONObject.NULL)
                device.put("manufacturer", snapshot.manufacturer ?: JSONObject.NULL)
                device.put("android_version", snapshot.androidVersion ?: JSONObject.NULL)
                device.put("api_level", snapshot.apiLevel ?: JSONObject.NULL)
                device.put("patch_level", snapshot.patchLevel ?: JSONObject.NULL)
                out.put("device", device)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_memory_info", "Memory info")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val (snapshot, coverage) = collectors.memory.collect()
                val out = envelope(statusFor(coverage), coverage)
                out.put("total_bytes", snapshot.totalBytes ?: JSONObject.NULL)
                out.put("available_bytes", snapshot.availableBytes ?: JSONObject.NULL)
                out.put("low_memory", snapshot.lowMemory ?: JSONObject.NULL)
                out.put("threshold_bytes", snapshot.thresholdBytes ?: JSONObject.NULL)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_storage_info", "Storage info")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val (snapshot, coverage) = collectors.storage.collect()
                val out = envelope(statusFor(coverage), coverage)
                val volumes = JSONArray()
                snapshot.volumes.forEach { volume ->
                    val obj = JSONObject()
                    obj.put("location", volume.locationKey)
                    obj.put("total_bytes", volume.totalBytes ?: JSONObject.NULL)
                    obj.put("available_bytes", volume.availableBytes ?: JSONObject.NULL)
                    volumes.put(obj)
                }
                out.put("volumes", volumes)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.list_installed_apps", "List visible apps")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val body = payload(request)
                val limit = body.optInt("limit", 50).coerceIn(1, 200)
                val offset = body.optInt("offset", 0).coerceAtLeast(0)
                val (page, coverage) = collectors.apps.collectPage(offset, limit)
                val out = envelope(statusFor(coverage), coverage,
                    limitations = listOf("package_visibility_filtered"))
                val items = JSONArray()
                page.forEach { app ->
                    val obj = JSONObject()
                    obj.put("package_name", app.packageName)
                    obj.put("version_name", app.versionName ?: JSONObject.NULL)
                    items.put(obj)
                }
                out.put("items", items)
                out.put("offset", offset)
                out.put("returned", page.size)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_app_details", "App details")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val packageName = payload(request).optString("package_name")
                if (packageName.isBlank()) {
                    return LocalToolResult.Failure(AppError("INVALID_INPUT", "package_name is required"))
                }
                val (snapshot, coverage) = collectors.permissions.collect(packageName)
                val out = if (snapshot == null) {
                    envelope(ToolStatus.PARTIAL, coverage, listOf("package_not_visible"))
                } else {
                    envelope(statusFor(coverage), coverage)
                }
                if (snapshot != null) {
                    val app = JSONObject()
                    app.put("package_name", snapshot.packageName)
                    out.put("app", app)
                } else {
                    out.put("app", JSONObject.NULL)
                }
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_app_permissions", "App permissions")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val packageName = payload(request).optString("package_name")
                if (packageName.isBlank()) {
                    return LocalToolResult.Failure(AppError("INVALID_INPUT", "package_name is required"))
                }
                val (snapshot, coverage) = collectors.permissions.collect(packageName)
                val out = envelope(statusFor(coverage), coverage)
                val permissions = JSONArray()
                snapshot?.requestedPermissions.orEmpty().forEach { permission ->
                    val obj = JSONObject()
                    obj.put("permission", permission)
                    permissions.put(obj)
                }
                out.put("permissions", permissions)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_app_storage", "App storage")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val packageName = payload(request).optString("package_name")
                if (packageName.isBlank()) {
                    return LocalToolResult.Failure(AppError("INVALID_INPUT", "package_name is required"))
                }
                // Same collector the scan uses (public StorageStatsManager
                // API): a real size when Android provides it, UNSUPPORTED
                // with an explicit null when it withholds it — never 0.
                val bytes = collectors.apps.storageBytesFor(packageName)
                val coverage = if (bytes != null) {
                    ScanCoverage("app_storage", CoverageStatus.COMPLETE)
                } else {
                    ScanCoverage("app_storage", CoverageStatus.UNAVAILABLE, "unsupported")
                }
                val out = envelope(
                    statusFor(coverage),
                    coverage,
                    limitations = if (bytes != null) emptyList() else listOf("per_app_size_unavailable"),
                )
                out.put("package_name", packageName)
                out.put("size_bytes", bytes ?: JSONObject.NULL)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_usage_stats", "Usage stats", setOf(AndroidToolPermissionIds.USAGE_ACCESS))
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val windowHours = payload(request).optInt("window_hours", 24).coerceIn(1, 720)
                val (snapshot, coverage) = collectors.usage.collect(windowHours)
                if (coverage.status == CoverageStatus.UNAVAILABLE &&
                    coverage.reason == "permission_required"
                ) {
                    return LocalToolResult.PermissionRequired
                }
                val out = envelope(statusFor(coverage), coverage)
                val usage = JSONArray()
                snapshot?.entries.orEmpty().forEach { entry ->
                    val obj = JSONObject()
                    obj.put("package_name", entry.packageName)
                    obj.put("foreground_minutes", entry.foregroundMs / 60_000)
                    usage.put(obj)
                }
                out.put("usage", usage)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.get_security_posture", "Security posture")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val (snapshot, coverage) = collectors.security.collect()
                val out = envelope(statusFor(coverage), coverage)
                val posture = JSONObject()
                posture.put("api_level", snapshot.apiLevel ?: JSONObject.NULL)
                posture.put("patch_level", snapshot.patchLevel ?: JSONObject.NULL)
                posture.put("device_secure", snapshot.deviceSecure ?: JSONObject.NULL)
                out.put("posture", posture)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.find_large_files", "Find large files", setOf(AndroidToolPermissionIds.MEDIA_READ))
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val body = payload(request)
                val minSize = body.optLong("min_size_bytes", 1_000_000_000L).coerceAtLeast(0)
                val limit = body.optInt("limit", 50).coerceIn(1, 200)
                val (files, coverage) = collectors.mediaFiles.findLarge(minSize, limit)
                if (coverage.status == CoverageStatus.UNAVAILABLE &&
                    coverage.reason == "permission_required"
                ) {
                    return LocalToolResult.PermissionRequired
                }
                val out = envelope(statusFor(coverage), coverage,
                    limitations = listOf("permitted_scope_only"))
                val arr = JSONArray()
                files.forEach { file ->
                    val obj = JSONObject()
                    obj.put("size_bytes", file.sizeBytes)
                    obj.put("mime_type", file.mimeType ?: JSONObject.NULL)
                    arr.put(obj)
                }
                out.put("files", arr)
                out.put("returned", files.size)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.find_old_files", "Find old files", setOf(AndroidToolPermissionIds.MEDIA_READ))
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val body = payload(request)
                val days = body.optInt("older_than_days", 365).coerceAtLeast(0)
                val limit = body.optInt("limit", 50).coerceIn(1, 200)
                val threshold = System.currentTimeMillis() - days.toLong() * 24 * 60 * 60 * 1000
                val (files, coverage) = collectors.mediaFiles.findOld(threshold, limit)
                if (coverage.status == CoverageStatus.UNAVAILABLE &&
                    coverage.reason == "permission_required"
                ) {
                    return LocalToolResult.PermissionRequired
                }
                val out = envelope(statusFor(coverage), coverage,
                    limitations = listOf("permitted_scope_only"))
                val arr = JSONArray()
                files.forEach { file ->
                    val obj = JSONObject()
                    obj.put("size_bytes", file.sizeBytes)
                    obj.put("modified_at_epoch_ms", file.modifiedAtEpochMs)
                    obj.put("mime_type", file.mimeType ?: JSONObject.NULL)
                    arr.put(obj)
                }
                out.put("files", arr)
                out.put("returned", files.size)
                return LocalToolResult.Success(out.toString())
            }
        },
        object : LocalToolExecutor {
            override val manifest = manifest("scanner.open_app_settings", "Open app settings")
            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                val packageName = payload(request).optString("package_name")
                if (packageName.isBlank()) {
                    return LocalToolResult.Failure(AppError("INVALID_INPUT", "package_name is required"))
                }
                val out = envelope(ToolStatus.SUCCEEDED, null)
                val opened = try {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    true
                } catch (e: Exception) {
                    false
                }
                if (!opened) {
                    val failed = envelope(ToolStatus.FAILED, null, listOf("settings_page_unavailable"))
                    failed.put("opened", false)
                    return LocalToolResult.Success(failed.toString())
                }
                out.put("opened", true)
                return LocalToolResult.Success(out.toString())
            }
        },
    )
}
