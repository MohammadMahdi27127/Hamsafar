package app.hamsafar.android.feature.scanner

import java.util.UUID

/**
 * Pure finding rules (Phase 7, Appendix B.5): snapshot bundle -> minimal
 * findings. Deterministic and unit-testable without Android.
 *
 * Privacy by construction: evidence contains only aggregates/buckets
 * (free-space percent, size tier, counts). Names, labels, package
 * names, paths and MediaStore ids never enter evidence — a file
 * finding keeps only an opaque [ScannerFinding.localOnlyRef] for the
 * local UI/recommendation flow (destructive action execution itself is out of
 * Phase 7 scope and stays disabled).
 *
 * Rules are intentionally conservative: a finding asserts only what
 * the collected numbers prove ("old" means old, not unnecessary —
 * B.3.3; unknown coverage never becomes a finding).
 */
object ScannerFindingFactory {

    private const val LOW_FREE_RATIO = 0.10
    private const val CRITICAL_FREE_RATIO = 0.05
    private const val MANY_APPS_THRESHOLD = 150
    private const val BROAD_PERMISSIONS_THRESHOLD = 6
    private const val LARGE_FILE_BYTES = 1_000_000_000L
    private const val OLD_FILE_MS = 365L * 24 * 60 * 60 * 1000

    fun findingsFrom(
        bundle: ScanBundle,
        reportId: String,
        nowEpochMs: Long,
        idFactory: () -> String = { UUID.randomUUID().toString() },
    ): List<ScannerFinding> {
        val out = mutableListOf<ScannerFinding>()

        bundle.storage?.volumes.orEmpty().forEach { volume ->
            val total = volume.totalBytes
            val available = volume.availableBytes
            if (total != null && available != null && total > 0) {
                val ratio = available.toDouble() / total.toDouble()
                val freePercent = (ratio * 100).toInt()
                if (ratio < LOW_FREE_RATIO) {
                    out += ScannerFinding(
                        id = idFactory(), reportId = reportId,
                        category = "storage_pressure",
                        severity = if (ratio < CRITICAL_FREE_RATIO) FindingSeverity.HIGH else FindingSeverity.MEDIUM,
                        title = "فضای ذخیره‌سازی کم است",
                        description = "کمتر از ${freePercent}٪ از حجم «${volumeLabelFa(volume.locationKey)}» آزاد است.",
                        evidence = mapOf(
                            "location" to volume.locationKey,
                            "free_percent" to freePercent,
                        ),
                        confidence = 0.95,
                        recommendation = mapOf("action" to "review_large_files"),
                    )
                }
            }
        }

        bundle.visibleApps?.let { apps ->
            if (apps.size > MANY_APPS_THRESHOLD) {
                out += ScannerFinding(
                    id = idFactory(), reportId = reportId,
                    category = "many_apps",
                    severity = FindingSeverity.INFO,
                    title = "تعداد برنامه‌های قابل مشاهده زیاد است",
                    description = "بیش از $MANY_APPS_THRESHOLD برنامه برای هم‌سفر قابل مشاهده است.",
                    evidence = mapOf("visible_app_count" to apps.size),
                    confidence = 0.9,
                    recommendation = mapOf("action" to "review_apps"),
                )
            }
            val maxDangerous = bundle.appPermissions.orEmpty()
                .maxOfOrNull { it.grantedDangerousCount } ?: 0
            if (maxDangerous >= BROAD_PERMISSIONS_THRESHOLD) {
                out += ScannerFinding(
                    id = idFactory(), reportId = reportId,
                    category = "broad_permissions",
                    severity = FindingSeverity.LOW,
                    title = "یک برنامه مجوزهای خطرناک زیادی دارد",
                    description = "دست‌کم یک برنامه ${maxDangerous} مجوز خطرناکِ اعطاشده دارد.",
                    evidence = mapOf("max_dangerous_granted" to maxDangerous),
                    confidence = 0.8,
                    recommendation = mapOf("action" to "review_permissions"),
                )
            }
        }

        bundle.largeFiles.filter { it.sizeBytes >= LARGE_FILE_BYTES }.forEach { file ->
            out += ScannerFinding(
                id = idFactory(), reportId = reportId,
                category = "large_file",
                severity = FindingSeverity.LOW,
                title = "فایل رسانه‌ای بزرگ",
                description = "یک فایل رسانه‌ای حداقل ۱ گیگابایتی در محدوده مجاز یافت شد.",
                evidence = mapOf(
                    "size_tier_gb" to (file.sizeBytes / 1_000_000_000L).toInt(),
                    "shared_scope" to "mediastore",
                ),
                confidence = 0.99,
                recommendation = mapOf("action" to "review_file"),
                localOnlyRef = "mediastore:${file.mediaStoreId}",
            )
        }

        bundle.oldFiles.filter { nowEpochMs - it.modifiedAtEpochMs >= OLD_FILE_MS }.forEach { file ->
            val ageYears = ((nowEpochMs - file.modifiedAtEpochMs) / OLD_FILE_MS).toInt()
            out += ScannerFinding(
                id = idFactory(), reportId = reportId,
                category = "old_file",
                severity = FindingSeverity.INFO,
                title = "فایل رسانه‌ای قدیمی",
                description = "یک فایل رسانه‌ای که دست‌کم $ageYears سال تغییر نکرده است در محدوده مجاز یافت شد.",
                evidence = mapOf(
                    "age_tier_years" to ageYears,
                    "shared_scope" to "mediastore",
                ),
                confidence = 0.8,
                recommendation = mapOf("action" to "review_file"),
                localOnlyRef = "mediastore:${file.mediaStoreId}",
            )
        }

        return out
    }

    /** Persian user-facing name for a coarse volume location key. */
    private fun volumeLabelFa(locationKey: String): String = when (locationKey) {
        "internal" -> "حافظه داخلی"
        "external_files" -> "حافظه خارجی برنامه"
        else -> locationKey
    }

    /** Aggregate-only summary for the session record (backend-capped). */
    fun summaryOf(bundle: ScanBundle, findings: List<ScannerFinding>): Map<String, Any?> {
        val summary = mutableMapOf<String, Any?>()
        bundle.device?.let { device ->
            summary["api_level"] = device.apiLevel
            summary["patch_level_known"] = device.patchLevel != null
        }
        bundle.storage?.volumes?.firstOrNull { it.locationKey == "internal" }?.let { volume ->
            val total = volume.totalBytes
            val available = volume.availableBytes
            if (total != null && available != null && total > 0) {
                summary["internal_free_percent"] = (available * 100 / total).toInt()
            }
        }
        summary["visible_app_count"] = bundle.visibleApps?.size
        summary["findings_by_severity"] = findings.groupingBy { it.severity.wire }.eachCount()
        summary["coverage"] = bundle.coverages.associate { it.area to it.status.wire }
        return summary
    }
}
