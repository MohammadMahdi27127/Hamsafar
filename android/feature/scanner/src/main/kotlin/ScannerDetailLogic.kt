package app.hamsafar.android.feature.scanner

/**
 * Pure search/filter/sort logic for the Scanner detail screens
 * (Appendix B.12). Operates only on already-collected local records;
 * missing values (unknown storage/usage) always sort last and are
 * never treated as zero.
 */
object ScannerDetailLogic {

    enum class AppSort { NAME, STORAGE_DESC, STORAGE_ASC, USAGE_DESC, LAST_USED_DESC }

    enum class AppFilter { ALL, DANGEROUS_GRANTED, MANY_GRANTED, UNKNOWN_STORAGE, NO_PERMISSION_DATA }

    enum class FileSort { SIZE_DESC, SIZE_ASC, OLDEST_FIRST, NEWEST_FIRST }

    enum class FileFilter { ALL, LARGE, OLD }

    enum class PermissionStatusFilter { ALL, GRANTED, DENIED, DANGEROUS }

    const val MANY_GRANTED_THRESHOLD = 6

    fun filterApps(
        apps: List<AppSummary>,
        query: String,
        filter: AppFilter,
        sort: AppSort,
        permissionsByPackage: Map<String, AppPermissionsSnapshot>,
        usageByPackage: Map<String, UsageEntry>,
    ): List<AppSummary> {
        val q = query.trim().lowercase()
        val filtered = apps.filter { app ->
            (q.isEmpty() ||
                (app.label ?: "").lowercase().contains(q) ||
                app.packageName.lowercase().contains(q)) &&
                when (filter) {
                    AppFilter.ALL -> true
                    AppFilter.DANGEROUS_GRANTED ->
                        (permissionsByPackage[app.packageName]?.grantedDangerousCount ?: 0) > 0
                    AppFilter.MANY_GRANTED ->
                        (permissionsByPackage[app.packageName]?.grantedPermissions?.size ?: 0) >=
                            MANY_GRANTED_THRESHOLD
                    AppFilter.UNKNOWN_STORAGE -> app.storageBytes == null
                    AppFilter.NO_PERMISSION_DATA -> app.packageName !in permissionsByPackage
                }
        }
        fun Long?.lastKey(): Long = this ?: Long.MIN_VALUE
        return when (sort) {
            AppSort.NAME -> filtered.sortedWith(
                compareBy({ it.label?.lowercase() ?: it.packageName.lowercase() })
            )
            AppSort.STORAGE_DESC -> filtered.sortedWith(
                compareByDescending<AppSummary> { it.storageBytes != null }
                    .thenByDescending { it.storageBytes }
            )
            AppSort.STORAGE_ASC -> filtered.sortedWith(
                compareBy<AppSummary> { it.storageBytes == null }
                    .thenBy { it.storageBytes }
            )
            AppSort.USAGE_DESC -> filtered.sortedWith(
                compareByDescending<AppSummary> {
                    usageByPackage[it.packageName]?.foregroundMs != null
                }.thenByDescending { usageByPackage[it.packageName]?.foregroundMs }
            )
            AppSort.LAST_USED_DESC -> filtered.sortedByDescending {
                usageByPackage[it.packageName]?.lastUsedEpochMs.lastKey()
            }
        }
    }

    fun filterFiles(
        files: List<DiscoveredFileUi>,
        query: String,
        filter: FileFilter,
        sort: FileSort,
    ): List<DiscoveredFileUi> {
        val q = query.trim().lowercase()
        val filtered = files.filter { item ->
            (q.isEmpty() || (item.file.localDisplayName ?: "").lowercase().contains(q)) &&
                when (filter) {
                    FileFilter.ALL -> true
                    FileFilter.LARGE -> item.isLarge
                    FileFilter.OLD -> item.isOld
                }
        }
        return when (sort) {
            FileSort.SIZE_DESC -> filtered.sortedByDescending { it.file.sizeBytes }
            FileSort.SIZE_ASC -> filtered.sortedBy { it.file.sizeBytes }
            FileSort.OLDEST_FIRST -> filtered.sortedBy { it.file.modifiedAtEpochMs }
            FileSort.NEWEST_FIRST -> filtered.sortedByDescending { it.file.modifiedAtEpochMs }
        }
    }

    /** One flattened app/permission record for the Permissions screen. */
    data class PermissionRecord(
        val packageName: String,
        val permission: String,
        val groupKey: String,
        val granted: Boolean,
        val dangerous: Boolean,
    )

    fun permissionGroupKey(permission: String): String = when (permission) {
        "android.permission.CAMERA" -> "camera"
        "android.permission.RECORD_AUDIO" -> "microphone"
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION" -> "location"
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.GET_ACCOUNTS" -> "contacts"
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" -> "storage_media"
        "android.permission.READ_PHONE_STATE",
        "android.permission.CALL_PHONE",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.READ_PHONE_NUMBERS" -> "phone"
        "android.permission.POST_NOTIFICATIONS" -> "notifications"
        "android.permission.BODY_SENSORS",
        "android.permission.BODY_SENSORS_BACKGROUND" -> "sensors"
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.READ_SMS" -> "sms"
        else -> "other"
    }

    /** Persian label for a known Android permission; unknown ones keep their
     *  short technical suffix (last dot segment) so nothing is invented. */
    fun permissionLabelFa(permission: String): String = when (permission) {
        "android.permission.CAMERA" -> "دوربین"
        "android.permission.RECORD_AUDIO" -> "ضبط صدا"
        "android.permission.ACCESS_FINE_LOCATION" -> "موقعیت مکانی دقیق"
        "android.permission.ACCESS_COARSE_LOCATION" -> "موقعیت مکانی تقریبی"
        "android.permission.ACCESS_BACKGROUND_LOCATION" -> "موقعیت مکانی در پس‌زمینه"
        "android.permission.READ_CONTACTS" -> "خواندن مخاطبین"
        "android.permission.WRITE_CONTACTS" -> "نوشتن مخاطبین"
        "android.permission.GET_ACCOUNTS" -> "حساب‌های کاربری"
        "android.permission.READ_EXTERNAL_STORAGE" -> "خواندن حافظه خارجی"
        "android.permission.WRITE_EXTERNAL_STORAGE" -> "نوشتن حافظه خارجی"
        "android.permission.READ_MEDIA_IMAGES" -> "تصاویر"
        "android.permission.READ_MEDIA_VIDEO" -> "ویدیوها"
        "android.permission.READ_MEDIA_AUDIO" -> "فایل‌های صوتی"
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" -> "تصاویر انتخاب‌شده"
        "android.permission.READ_PHONE_STATE" -> "وضعیت و شناسه تلفن"
        "android.permission.CALL_PHONE" -> "برقراری تماس"
        "android.permission.READ_CALL_LOG" -> "خواندن گزارش تماس‌ها"
        "android.permission.WRITE_CALL_LOG" -> "نوشتن گزارش تماس‌ها"
        "android.permission.READ_PHONE_NUMBERS" -> "خواندن شماره تلفن"
        "android.permission.POST_NOTIFICATIONS" -> "نمایش اعلان‌ها"
        "android.permission.BODY_SENSORS" -> "حسگرهای بدن"
        "android.permission.BODY_SENSORS_BACKGROUND" -> "حسگرهای بدن در پس‌زمینه"
        "android.permission.SEND_SMS" -> "ارسال پیامک"
        "android.permission.RECEIVE_SMS" -> "دریافت پیامک"
        "android.permission.READ_SMS" -> "خواندن پیامک"
        "android.permission.READ_CALENDAR" -> "خواندن تقویم"
        "android.permission.WRITE_CALENDAR" -> "نوشتن تقویم"
        "android.permission.BLUETOOTH" -> "بلوتوث"
        "android.permission.BLUETOOTH_CONNECT" -> "اتصال بلوتوث"
        "android.permission.BLUETOOTH_SCAN" -> "جست‌وجوی بلوتوث"
        "android.permission.BLUETOOTH_ADVERTISE" -> "پخش بلوتوث"
        "android.permission.NFC" -> "ارتباط میدان نزدیک"
        "android.permission.ACCESS_WIFI_STATE" -> "وضعیت وای‌فای"
        "android.permission.CHANGE_WIFI_STATE" -> "تغییر تنظیمات وای‌فای"
        "android.permission.ACCESS_NETWORK_STATE" -> "وضعیت شبکه"
        "android.permission.INTERNET" -> "دسترسی به اینترنت"
        "android.permission.VIBRATE" -> "لرزش"
        "android.permission.WAKE_LOCK" -> "جلوگیری از خواب صفحه"
        "android.permission.FOREGROUND_SERVICE" -> "اجرای سرویس پس‌زمینه"
        "android.permission.SYSTEM_ALERT_WINDOW" -> "نمایش روی برنامه‌های دیگر"
        "android.permission.REQUEST_INSTALL_PACKAGES" -> "درخواست نصب برنامه‌ها"
        "android.permission.SCHEDULE_EXACT_ALARM" -> "هشدار دقیق زمانی"
        "android.permission.USE_BIOMETRIC" -> "احراز هویت بیومتریک"
        "android.permission.USE_FINGERPRINT" -> "اثر انگشت"
        else -> permission.substringAfterLast('.', permission)
    }

    /**
     * Coarse kind of a discovered file for its icon/label: `audio`,
     * `video`, `image`, `pdf`, `text`, `archive` or `other`. The MIME
     * type wins; the display-name extension is only a fallback.
     */
    fun fileKind(mimeType: String?, displayName: String? = null): String {
        val mime = mimeType?.lowercase()?.trim().orEmpty()
        when {
            mime.startsWith("audio/") -> return "audio"
            mime.startsWith("video/") -> return "video"
            mime.startsWith("image/") -> return "image"
            mime == "application/pdf" -> return "pdf"
            mime.startsWith("text/") ||
                mime.contains("msword") || mime.contains("officedocument") -> return "text"
            mime.contains("zip") || mime.contains("compressed") ||
                mime.contains("archive") || mime.contains("tar") -> return "archive"
        }
        val ext = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return when (ext) {
            "mp3", "wav", "aac", "ogg", "oga", "m4a", "flac", "opus", "amr" -> "audio"
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v" -> "video"
            "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg" -> "image"
            "pdf" -> "pdf"
            "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "rtf", "odt" -> "text"
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz" -> "archive"
            else -> "other"
        }
    }

    /** Persian type label for a discovered file (see [fileKind]). */
    fun fileTypeFa(mimeType: String?, displayName: String? = null): String =
        when (fileKind(mimeType, displayName)) {
            "audio" -> "صوتی"
            "video" -> "ویدیویی"
            "image" -> "تصویر"
            "pdf" -> "پی‌دی‌اف (PDF)"
            "text" -> "سند/متن"
            "archive" -> "فایل فشرده"
            else -> if (mimeType.isNullOrBlank()) "نوع نامشخص" else "فایل"
        }

    fun permissionRecords(perApp: List<AppPermissionsSnapshot>): List<PermissionRecord> =
        perApp.flatMap { snap ->
            val grantedSet = snap.grantedPermissions.toSet()
            val dangerousSet = snap.dangerousPermissions.toSet()
            snap.requestedPermissions.map { permission ->
                PermissionRecord(
                    packageName = snap.packageName,
                    permission = permission,
                    groupKey = permissionGroupKey(permission),
                    granted = permission in grantedSet,
                    dangerous = permission in dangerousSet,
                )
            }
        }

    fun filterPermissions(
        records: List<PermissionRecord>,
        query: String,
        groupKey: String?,
        status: PermissionStatusFilter,
        labelForPackage: (String) -> String?,
    ): List<PermissionRecord> {
        val q = query.trim().lowercase()
        return records.filter { record ->
            (groupKey == null || record.groupKey == groupKey) &&
                when (status) {
                    PermissionStatusFilter.ALL -> true
                    PermissionStatusFilter.GRANTED -> record.granted
                    PermissionStatusFilter.DENIED -> !record.granted
                    PermissionStatusFilter.DANGEROUS -> record.dangerous
                } &&
                (q.isEmpty() ||
                    record.packageName.lowercase().contains(q) ||
                    record.permission.lowercase().contains(q) ||
                    (labelForPackage(record.packageName) ?: "").lowercase().contains(q))
        }
    }

    /** Human-readable byte size; unknown stays unknown (null -> null). */
    fun formatBytes(bytes: Long?): String? {
        if (bytes == null) return null
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        return if (unit == 0) "${value.toLong()} ${units[unit]}"
        else "%.1f %s".format(value, units[unit])
    }

    fun formatDurationMs(ms: Long?): String? {
        if (ms == null) return null
        val totalMinutes = ms / 60_000L
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m"
            else -> "<1m"
        }
    }

    /** Persian digits for display; input data itself is never altered. */
    fun toFaDigits(text: String): String = text.map { c ->
        if (c in '0'..'9') '۰' + (c - '0') else c
    }.joinToString("")
}
