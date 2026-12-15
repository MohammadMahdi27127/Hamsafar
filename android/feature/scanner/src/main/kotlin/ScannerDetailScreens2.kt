package app.hamsafar.android.feature.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.LocalAppColors

// ─── Permissions ──────────────────────────────────────────────────────────────

private val permissionGroupKeys = listOf(
    "camera", "microphone", "location", "contacts", "storage_media",
    "phone", "notifications", "sensors", "sms", "other",
)

@Composable
internal fun PermissionsDetailScreen(
    state: ScannerSectionState<PermissionsUi>,
    appsState: ScannerSectionState<AppsUi>,
    query: String,
    onQueryChange: (String) -> Unit,
    groupKey: String?,
    onGroupChange: (String?) -> Unit,
    status: ScannerDetailLogic.PermissionStatusFilter,
    onStatusChange: (ScannerDetailLogic.PermissionStatusFilter) -> Unit,
    listState: LazyListState,
    onBack: () -> Unit,
    onAppClick: (String) -> Unit,
) {
    DetailScaffold(title = "مجوزهای برنامه‌ها", subtitle = "مجوزهای واقعی مشاهده‌شده در آخرین اسکن", onBack = onBack) {
        SectionGate(state) { permissions, limitations ->
            val labels = (appsState as? ScannerSectionState.Content)?.value
                ?.apps?.associate { it.packageName to (it.label ?: it.packageName) }
                .orEmpty()
            val records = remember(permissions.perApp) {
                ScannerDetailLogic.permissionRecords(permissions.perApp)
            }
            val visible = ScannerDetailLogic.filterPermissions(
                records, query, groupKey, status, labelForPackage = { labels[it] },
            )
            val colors = LocalAppColors.current
            Column(modifier = Modifier.fillMaxSize()) {
                SearchField(query, onQueryChange, "جست‌وجو بر اساس برنامه، بسته یا مجوز…")
                FilterDropdown(
                    label = "گروه مجوز",
                    options = listOf<Pair<String?, String>>(null to "همه گروه‌ها") +
                        permissionGroupKeys.map { it to permissionGroupFa(it) },
                    selected = groupKey, onSelect = onGroupChange,
                )
                FilterDropdown(
                    label = "وضعیت",
                    options = listOf(
                        ScannerDetailLogic.PermissionStatusFilter.ALL to "همه وضعیت‌ها",
                        ScannerDetailLogic.PermissionStatusFilter.GRANTED to "داده‌شده",
                        ScannerDetailLogic.PermissionStatusFilter.DENIED to "داده‌نشده",
                        ScannerDetailLogic.PermissionStatusFilter.DANGEROUS to "خطرناکِ داده‌شده",
                    ),
                    selected = status, onSelect = onStatusChange,
                )
                Text(
                    "${faNum(visible.size)} رکورد نمایش داده می‌شود • بیشترین مجوز خطرناک یک برنامه: " +
                        (permissions.maxDangerousGranted?.let { faNum(it) } ?: "ناموجود"),
                    color = colors.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LimitationsBanner(limitations)
                if (permissions.perApp.isEmpty()) {
                    CenteredNote("در آخرین اسکن، داده مجوزی برای برنامه‌ها جمع‌آوری نشده است (اسکن مجوزها/کامل لازم است).")
                } else if (visible.isEmpty()) {
                    CenteredNote("رکوردی با این فیلترها پیدا نشد.")
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visible, key = { it.packageName + "|" + it.permission }) { record ->
                            PermissionRecordRow(
                                record = record,
                                appLabel = labels[record.packageName] ?: record.packageName,
                                onClick = { onAppClick(record.packageName) },
                            )
                        }
                        item { Spacer(Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRecordRow(
    record: ScannerDetailLogic.PermissionRecord,
    appLabel: String,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    GlassCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), cornerRadius = 16.dp) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconView(record.packageName, appLabel)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(appLabel, color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "${permissionShortFa(record.permission)} • ${permissionGroupFa(record.groupKey)}",
                    color = colors.muted, fontSize = 12.sp,
                )
            }
            if (record.dangerous) {
                Icon(Icons.Default.Warning, contentDescription = "خطرناک", tint = Color(0xFFFB7185), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                if (record.granted) "داده‌شده" else "داده‌نشده",
                color = if (record.granted) Color(0xFF2DD4BF) else colors.muted,
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// ─── Storage ──────────────────────────────────────────────────────────────────

@Composable
internal fun StorageDetailScreen(
    state: ScannerSectionState<StorageUi>,
    onBack: () -> Unit,
    onFilesClick: () -> Unit,
    onOpenMediaSettings: (() -> Unit)?,
) {
    DetailScaffold(title = "فضای ذخیره‌سازی", onBack = onBack) {
        SectionGate(state) { storage, limitations ->
            val colors = LocalAppColors.current
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                LimitationsBanner(limitations)
                if (storage.volumes.isEmpty()) {
                    CenteredNote("حجم ذخیره‌سازی در آخرین اسکن در دسترس نیست.")
                } else {
                    storage.volumes.forEach { volume ->
                        val total = volume.totalBytes
                        val available = volume.availableBytes
                        val used = if (total != null && available != null) total - available else null
                        val freePercent = if (total != null && available != null && total > 0) {
                            (available * 100 / total).toInt()
                        } else null
                        DetailCard(
                            if (volume.locationKey == "internal") "حافظه داخلی" else "حافظه خارجی برنامه"
                        ) {
                            KvRow("حجم کل", faBytes(total))
                            KvRow("فضای آزاد", faBytes(available))
                            KvRow("فضای استفاده‌شده", faBytes(used))
                            KvRow("درصد فضای آزاد", freePercent?.let { "${faNum(it)}٪" } ?: "ناموجود")
                            if (total != null && available != null && total > 0) {
                                Spacer(Modifier.height(8.dp))
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(8.dp)
                                        .clip(HamsafarShape.full).background(colors.card),
                                ) {
                                    val fraction = ((total - available).toFloat() / total).coerceIn(0f, 1f)
                                    Box(
                                        modifier = Modifier.fillMaxWidth(fraction).height(8.dp)
                                            .clip(HamsafarShape.full).background(colors.accent1),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                DetailCard("فایل‌های کشف‌شده توسط اسکنر") {
                    KvRow("فایل‌های بزرگ (حداقل ۱ گیگابایت)", faNum(storage.largeFileCount))
                    KvRow("فایل‌های قدیمی (بیش از یک سال)", faNum(storage.oldFileCount))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "این اعداد فقط فایل‌های داخل محدوده مجاز اسکنر هستند و با کل فضای استفاده‌شده دستگاه یکی نیستند.",
                        color = colors.muted, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    DetailActionButton("مشاهده فایل‌ها") { onFilesClick() }
                }
                Spacer(Modifier.height(12.dp))
                val mediaBlocked = limitations.any { it.contains("media_files") && it.contains("permission_required") }
                if (mediaBlocked) {
                    PermissionBanner(
                        text = "دسترسی رسانه/فایل ندارد؛ بخش فایل‌ها خالی می‌ماند اما حجم‌های بالا معتبرند.",
                        actionLabel = "باز کردن تنظیمات برنامه",
                        onAction = onOpenMediaSettings,
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ─── Device ───────────────────────────────────────────────────────────────────

@Composable
internal fun DeviceDetailScreen(
    state: ScannerSectionState<DeviceUi>,
    onBack: () -> Unit,
) {
    DetailScaffold(title = "دستگاه و حافظه", onBack = onBack) {
        SectionGate(state) { deviceUi, limitations ->
            val device = deviceUi.device
            val memory = deviceUi.memory
            val colors = LocalAppColors.current
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                LimitationsBanner(limitations)
                DetailCard("مشخصات دستگاه") {
                    KvRow("سازنده", device?.manufacturer ?: "ناموجود")
                    KvRow("مدل", device?.model ?: "ناموجود")
                    KvRow("نسخه اندروید", device?.androidVersion?.let { fa(it) } ?: "ناموجود")
                    KvRow("سطح API", device?.apiLevel?.let { faNum(it) } ?: "ناموجود")
                    KvRow("سطح وصله امنیتی", device?.patchLevel ?: "در دسترس نیست")
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("حافظه RAM") {
                    KvRow("کل حافظه", faBytes(memory?.totalBytes))
                    KvRow("حافظه در دسترس", faBytes(memory?.availableBytes))
                    KvRow("آستانه کم‌حافظه", faBytes(memory?.thresholdBytes))
                    KvRow(
                        "وضعیت کم‌حافظه",
                        when (memory?.lowMemory) {
                            true -> "کم‌حافظه"
                            false -> "عادی"
                            null -> "ناموجود"
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "«در دسترس» با «خالی (free)» متفاوت است: حافظه در دسترس شامل حافظه کشِ قابل آزادسازی است. هم‌سفر برنامه‌های دیگر را نمی‌بندد و قابلیت پاکسازی RAM ندارد.",
                        color = colors.muted, fontSize = 12.sp,
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ─── Findings ─────────────────────────────────────────────────────────────────

private fun severityFa(severity: FindingSeverity): Pair<String, Color> = when (severity) {
    FindingSeverity.INFO -> "اطلاع" to Color(0xFF38BDF8)
    FindingSeverity.LOW -> "کم" to Color(0xFF2DD4BF)
    FindingSeverity.MEDIUM -> "متوسط" to Color(0xFFF2C94C)
    FindingSeverity.HIGH -> "بالا" to Color(0xFFFB923C)
    FindingSeverity.CRITICAL -> "بحرانی" to Color(0xFFFB7185)
}

internal fun findingCategoryFa(category: String): String = when (category) {
    "storage_pressure" -> "فشار فضای ذخیره‌سازی"
    "many_apps" -> "تعداد زیاد برنامه‌ها"
    "broad_permissions" -> "مجوزهای گسترده"
    "large_file" -> "فایل بزرگ"
    "old_file" -> "فایل قدیمی"
    else -> category
}

/** Persian finding title; also translates legacy English titles stored by older scans. */
private fun findingTitleFa(title: String): String {
    val translated = when (title) {
        "Storage space is low" -> "فضای ذخیره‌سازی کم است"
        "Many visible apps" -> "تعداد برنامه‌های قابل مشاهده زیاد است"
        "An app holds many dangerous permissions" -> "یک برنامه مجوزهای خطرناک زیادی دارد"
        "Large media file" -> "فایل رسانه‌ای بزرگ"
        "Old media file" -> "فایل رسانه‌ای قدیمی"
        else -> title
    }
    return fa(translated)
}

/** Persian finding description; translates the legacy English formats with their numbers. */
private fun findingDescriptionFa(description: String): String {
    val lowSpace = Regex("""Less than (\d+)% of the (.+) volume is free\.""")
        .matchEntire(description)
    if (lowSpace != null) {
        val (percent, location) = lowSpace.destructured
        val locationFa = when (location.trim()) {
            "internal" -> "حافظه داخلی"
            "external_files" -> "حافظه خارجی برنامه"
            else -> location.trim()
        }
        return "کمتر از ${fa(percent)}٪ از حجم «$locationFa» آزاد است."
    }
    val manyApps = Regex("""More than (\d+) apps are visible to Hamsafar\.""")
        .matchEntire(description)
    if (manyApps != null) {
        return "بیش از ${fa(manyApps.groupValues[1])} برنامه برای هم‌سفر قابل مشاهده است."
    }
    val broad = Regex("""At least one visible app has (\d+) granted dangerous permissions\.""")
        .matchEntire(description)
    if (broad != null) {
        return "دست‌کم یک برنامه ${fa(broad.groupValues[1])} مجوز خطرناکِ اعطاشده دارد."
    }
    if (description == "A media file of at least 1 GB was found in the permitted scope.") {
        return "یک فایل رسانه‌ای حداقل ۱ گیگابایتی در محدوده مجاز یافت شد."
    }
    val old = Regex("""A media file not modified for at least (\d+) year\(s\) was found in the permitted scope\.""")
        .matchEntire(description)
    if (old != null) {
        return "یک فایل رسانه‌ای که دست‌کم ${fa(old.groupValues[1])} سال تغییر نکرده است در محدوده مجاز یافت شد."
    }
    return fa(description)
}

private fun evidenceKeyFa(key: String): String = when (key) {
    "location" -> "مکان"
    "free_percent" -> "درصد فضای آزاد"
    "visible_app_count" -> "تعداد برنامه‌های قابل مشاهده"
    "max_dangerous_granted" -> "بیشترین مجوز خطرناکِ اعطاشده در یک برنامه"
    "size_tier_gb" -> "اندازه تقریبی (گیگابایت)"
    "age_tier_years" -> "عمر تقریبی (سال)"
    "shared_scope" -> "محدوده بررسی"
    else -> fa(key.replace('_', ' '))
}

private fun evidenceValueFa(key: String, value: Any?): String {
    val raw = value?.toString() ?: return "—"
    val translated = when {
        key == "location" && raw == "internal" -> "حافظه داخلی"
        key == "location" && raw == "external_files" -> "حافظه خارجی برنامه"
        key == "shared_scope" && raw == "mediastore" -> "رسانه مشترک"
        else -> raw
    }
    return fa(translated)
}

private fun recommendationKeyFa(key: String): String = when (key) {
    "action" -> "اقدام پیشنهادی"
    else -> fa(key.replace('_', ' '))
}

private fun recommendationValueFa(key: String, value: Any?): String {
    val raw = value?.toString() ?: return "—"
    val translated = when {
        key == "action" && raw == "review_large_files" -> "بررسی فایل‌های بزرگ"
        key == "action" && raw == "review_apps" -> "بررسی برنامه‌ها"
        key == "action" && raw == "review_permissions" -> "بررسی مجوزها"
        key == "action" && raw == "review_file" -> "بررسی فایل مرتبط"
        else -> raw
    }
    return fa(translated)
}

private fun findingStatusFa(status: String): String = when (status) {
    "open" -> "باز"
    "closed" -> "بسته"
    "resolved" -> "برطرف‌شده"
    "confirmed" -> "تأییدشده"
    "dismissed" -> "ردشده"
    else -> fa(status)
}

@Composable
internal fun FindingsDetailScreen(
    state: ScannerSectionState<FindingsUi>,
    severityFilter: FindingSeverity?,
    onSeverityChange: (FindingSeverity?) -> Unit,
    listState: LazyListState,
    onBack: () -> Unit,
    onFindingClick: (String) -> Unit,
) {
    DetailScaffold(title = "یافته‌های اسکن", onBack = onBack) {
        SectionGate(state) { findings, limitations ->
            val visible = findings.items.filter {
                severityFilter == null || it.severity == severityFilter
            }
            val colors = LocalAppColors.current
            Column(modifier = Modifier.fillMaxSize()) {
                FilterDropdown(
                    label = "شدت",
                    options = listOf<Pair<FindingSeverity?, String>>(null to "همه") +
                        FindingSeverity.entries.map { it to severityFa(it).first },
                    selected = severityFilter, onSelect = onSeverityChange,
                )
                Text(
                    "${faNum(visible.size)} یافته نمایش داده می‌شود",
                    color = colors.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LimitationsBanner(limitations)
                if (findings.items.isEmpty()) {
                    CenteredNote("در محدوده بررسی‌شده، یافته‌ای ثبت نشده است. این به معنای «کاملاً امن بودن» دستگاه نیست؛ فقط یعنی قاعده‌ای از قواعد فعال، موردی نیافت.")
                } else if (visible.isEmpty()) {
                    CenteredNote("یافته‌ای با این شدت پیدا نشد.")
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visible, key = { it.id }) { finding ->
                            FindingRow(finding, onClick = { onFindingClick(finding.id) })
                        }
                        item { Spacer(Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FindingRow(finding: ScannerFinding, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    val (label, severityColor) = severityFa(finding.severity)
    GlassCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), cornerRadius = 18.dp) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.clip(HamsafarShape.full).background(severityColor.copy(0.2f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(label, color = severityColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(8.dp))
                Text(findingCategoryFa(finding.category), color = colors.muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(findingTitleFa(finding.title), color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            finding.description?.let {
                Text(findingDescriptionFa(it), color = colors.muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun FindingDetailScreen(
    state: ScannerSectionState<FindingsUi>,
    findingId: String,
    onBack: () -> Unit,
    onFileClick: (Long) -> Unit,
) {
    DetailScaffold(title = "جزئیات یافته", onBack = onBack) {
        SectionGate(state) { findings, _ ->
            val finding = findings.items.firstOrNull { it.id == findingId }
            if (finding == null) {
                CenteredNote("این یافته در اسکن فعلی یافت نشد.")
                return@SectionGate
            }
            val colors = LocalAppColors.current
            val (severityLabel, severityColor) = severityFa(finding.severity)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                DetailCard("یافته") {
                    KvRow("عنوان", findingTitleFa(finding.title))
                    KvRow("دسته", findingCategoryFa(finding.category))
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("شدت", color = colors.muted, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier.clip(HamsafarShape.full).background(severityColor.copy(0.2f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(severityLabel, color = severityColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    KvRow("وضعیت", findingStatusFa(finding.status))
                    KvRow("اطمینان", finding.confidence?.let { "${faNum((it * 100).toInt())}٪" } ?: "ناموجود")
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("شرح و شواهد") {
                    finding.description?.let {
                        Text(findingDescriptionFa(it), color = colors.ink, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                    }
                    val evidence = finding.evidence
                    if (evidence.isNullOrEmpty()) {
                        Text("شواهد عددی در دسترس نیست.", color = colors.muted, fontSize = 13.sp)
                    } else {
                        evidence.forEach { (key, value) ->
                            KvRow(evidenceKeyFa(key), evidenceValueFa(key, value))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "منبع: داده جمع‌آوری‌شده اسکنر از APIهای سیستم در همان اسکن. نام فایل/مسیر کامل عمداً در شواهد نگه داشته نمی‌شود.",
                        color = colors.muted, fontSize = 11.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("پیشنهاد") {
                    val recommendation = finding.recommendation
                    if (recommendation.isNullOrEmpty()) {
                        Text("پیشنهاد مشخصی ثبت نشده است.", color = colors.muted, fontSize = 13.sp)
                    } else {
                        recommendation.forEach { (key, value) ->
                            KvRow(recommendationKeyFa(key), recommendationValueFa(key, value))
                        }
                    }
                    Text(
                        "پیشنهاد فقط راهنماست و هیچ اقدامی خودکار اجرا نمی‌شود.",
                        color = colors.muted, fontSize = 11.sp,
                    )
                }
                val fileId = finding.localOnlyRef
                    ?.removePrefix("mediastore:")?.toLongOrNull()
                if (fileId != null) {
                    Spacer(Modifier.height(12.dp))
                    DetailActionButton("مشاهده فایل مرتبط") { onFileClick(fileId) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ─── Access management ────────────────────────────────────────────────────────

@Composable
internal fun AccessDetailScreen(
    state: ScannerSectionState<AccessUi>,
    onBack: () -> Unit,
    onOpenUsageSettings: (() -> Unit)?,
    onOpenMediaSettings: (() -> Unit)?,
) {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val usageGrantedNow = remember(tick, context) { isUsageAccessGranted(context) }
    val mediaGrantedNow = remember(tick, context) { isMediaAccessGranted(context) }
    DetailScaffold(title = "مدیریت دسترسی‌ها", subtitle = "وضعیت زنده روی بازگشت به برنامه به‌روز می‌شود", onBack = onBack) {
        SectionGate(state) { access, _ ->
            val colors = LocalAppColors.current
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                DetailCard("دسترسی به آمار استفاده") {
                    Text(
                        "چرا لازم است؟ برای مدت استفاده و آخرین استفاده برنامه‌ها. بدون آن، این مقادیر «ناموجود» نمایش داده می‌شوند (نه صفر).",
                        color = colors.muted, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    KvRow("وضعیت فعلی (زنده)", if (usageGrantedNow) "اعطا شده" else "اعطا نشده")
                    KvRow(
                        "آخرین وضعیت ثبت‌شده اسکن",
                        access.usageState?.let { "${permissionStateFa(it.state)} — بررسی: ${faDate(it.observedAtEpochMs)}" } ?: "ثبت نشده",
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("لغو: تنظیمات سیستم > دسترسی ویژه برنامه > دسترسی به آمار استفاده > هم‌سفر > خاموش.", color = colors.muted, fontSize = 12.sp)
                    if (onOpenUsageSettings != null) {
                        Spacer(Modifier.height(10.dp))
                        DetailActionButton("باز کردن تنظیمات آمار استفاده", onOpenUsageSettings)
                    }
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("دسترسی رسانه و فایل") {
                    Text(
                        "چرا لازم است؟ برای یافتن فایل‌های بزرگ/قدیمی از MediaStore در محدوده مجاز. دسترسی «همه فایل‌ها» درخواست نمی‌شود.",
                        color = colors.muted, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    KvRow("وضعیت فعلی (زنده)", if (mediaGrantedNow) "اعطا شده (حداقل یکی از مجوزهای رسانه)" else "اعطا نشده")
                    KvRow(
                        "آخرین وضعیت ثبت‌شده اسکن",
                        access.mediaState?.let { "${permissionStateFa(it.state)} — بررسی: ${faDate(it.observedAtEpochMs)}" } ?: "ثبت نشده",
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("لغو: تنظیمات سیستم > برنامه‌ها > هم‌سفر > مجوزها.", color = colors.muted, fontSize = 12.sp)
                    if (onOpenMediaSettings != null) {
                        Spacer(Modifier.height(10.dp))
                        DetailActionButton("باز کردن تنظیمات برنامه", onOpenMediaSettings)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "وضعیت ثبت‌شده اسکن فقط آخرین مشاهده است؛ هنگام اجرا، اسکنر مجوز را از سیستم دوباره بررسی می‌کند و به کش اعتماد نمی‌کند.",
                    color = colors.muted, fontSize = 12.sp,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
