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
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

// ─── Apps ─────────────────────────────────────────────────────────────────────

@Composable
internal fun AppsDetailScreen(
    state: ScannerSectionState<AppsUi>,
    query: String,
    onQueryChange: (String) -> Unit,
    sort: ScannerDetailLogic.AppSort,
    onSortChange: (ScannerDetailLogic.AppSort) -> Unit,
    filter: ScannerDetailLogic.AppFilter,
    onFilterChange: (ScannerDetailLogic.AppFilter) -> Unit,
    listState: LazyListState,
    onBack: () -> Unit,
    onAppClick: (String) -> Unit,
) {
    DetailScaffold(title = "برنامه‌ها", subtitle = "فهرست برنامه‌های قابل مشاهده در آخرین اسکن", onBack = onBack) {
        SectionGate(state) { apps, limitations ->
            val visible = ScannerDetailLogic.filterApps(
                apps.apps, query, filter, sort, apps.permissionsByPackage, apps.usageByPackage,
            )
            Column(modifier = Modifier.fillMaxSize()) {
                SearchField(query, onQueryChange, "جست‌وجو بر اساس نام یا شناسه بسته…")
                FilterDropdown(
                    label = "مرتب‌سازی",
                    options = listOf(
                        ScannerDetailLogic.AppSort.NAME to "نام",
                        ScannerDetailLogic.AppSort.STORAGE_DESC to "حجم: بزرگ‌ترین",
                        ScannerDetailLogic.AppSort.STORAGE_ASC to "حجم: کوچک‌ترین",
                        ScannerDetailLogic.AppSort.USAGE_DESC to "پرمصرف‌ترین",
                        ScannerDetailLogic.AppSort.LAST_USED_DESC to "آخرین استفاده",
                    ),
                    selected = sort,
                    onSelect = onSortChange,
                )
                FilterDropdown(
                    label = "فیلتر",
                    options = listOf(
                        ScannerDetailLogic.AppFilter.ALL to "همه",
                        ScannerDetailLogic.AppFilter.DANGEROUS_GRANTED to "دارای مجوز خطرناک",
                        ScannerDetailLogic.AppFilter.MANY_GRANTED to "مجوزهای مجاز زیاد",
                        ScannerDetailLogic.AppFilter.UNKNOWN_STORAGE to "حجم نامشخص",
                        ScannerDetailLogic.AppFilter.NO_PERMISSION_DATA to "بدون داده مجوز",
                    ),
                    selected = filter,
                    onSelect = onFilterChange,
                )
                val colors = LocalAppColors.current
                Text(
                    "${faNum(visible.size)} از ${faNum(apps.count)} برنامه نمایش داده می‌شود" +
                        (apps.usageWindowHours?.let { " • آمار استفاده: ${faNum(it)} ساعت اخیر" } ?: ""),
                    color = colors.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LimitationsBanner(limitations)
                if (visible.isEmpty()) {
                    CenteredNote("برنامه‌ای با این فیلترها پیدا نشد.")
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visible, key = { it.packageName }) { app ->
                            AppRow(app, apps, onClick = { onAppClick(app.packageName) })
                        }
                        item { Spacer(Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppSummary, apps: AppsUi, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    val perms = apps.permissionsByPackage[app.packageName]
    val usage = apps.usageByPackage[app.packageName]
    GlassCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        cornerRadius = 18.dp,
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconView(app.packageName, app.label)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(app.label ?: app.packageName, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                val meta = listOfNotNull(
                    app.versionName?.let { "نسخه ${fa(it)}" },
                    app.storageBytes?.let { faBytes(it) },
                    usage?.let { ScannerDetailLogic.formatDurationMs(it.foregroundMs)?.let { d -> "استفاده ${fa(d)}" } },
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(meta, color = colors.muted, fontSize = 12.sp)
                }
                if (perms != null) {
                    Text(
                        "مجوز مجاز: ${faNum(perms.grantedPermissions.size)}" +
                            if (perms.grantedDangerousCount > 0) " • ${faNum(perms.grantedDangerousCount)} خطرناک" else "",
                        color = if (perms.grantedDangerousCount > 0) Color(0xFFFB7185) else colors.muted,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

// ─── App detail ───────────────────────────────────────────────────────────────

@Composable
internal fun AppDetailScreen(
    state: ScannerSectionState<AppsUi>,
    packageName: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    DetailScaffold(title = "جزئیات برنامه", onBack = onBack) {
        SectionGate(state) { apps, limitations ->
            val app = apps.apps.firstOrNull { it.packageName == packageName }
            if (app == null) {
                CenteredNote("این برنامه در اسکن فعلی یافت نشد.")
                return@SectionGate
            }
            val colors = LocalAppColors.current
            val perms = apps.permissionsByPackage[packageName]
            val usage = apps.usageByPackage[packageName]
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconView(packageName, app.label, size = 56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(app.label ?: packageName, color = colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(16.dp))
                LimitationsBanner(limitations)
                DetailCard("اطلاعات عمومی") {
                    KvRow("نام", app.label ?: "نامشخص")
                    KvRow("شناسه بسته", packageName)
                    KvRow("نسخه", app.versionName?.let { fa(it) } ?: "ناموجود")
                    KvRow("کد نسخه", app.versionCode?.let { faNum(it.toInt()) } ?: "ناموجود")
                    KvRow("نصب", faDate(app.firstInstallEpochMs))
                    KvRow("آخرین به‌روزرسانی", faDate(app.lastUpdateEpochMs))
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("حجم ذخیره‌سازی") {
                    if (app.storageBytes != null) {
                        KvRow("حجم کل (برنامه+داده+کش)", faBytes(app.storageBytes))
                    } else {
                        Text(
                            "حجم این برنامه در دسترس نیست. معمولاً برای برنامه‌های دیگر به دسترسی آمار استفاده نیاز است و سیستم آن را ارائه نمی‌کند؛ مقدار صفر نمایش داده نمی‌شود.",
                            color = colors.muted, fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("آمار استفاده") {
                    if (usage != null) {
                        KvRow(
                            "مدت استفاده (${apps.usageWindowHours ?: "?"} ساعت اخیر)",
                            ScannerDetailLogic.formatDurationMs(usage.foregroundMs)?.let { fa(it) } ?: "ناموجود",
                        )
                        KvRow("آخرین استفاده", faDate(usage.lastUsedEpochMs))
                    } else {
                        Text(
                            if (apps.usageByPackage.isEmpty())
                                "آمار استفاده در دسترس نیست؛ احتمالاً دسترسی «آمار استفاده» داده نشده است. نبود داده به معنای «عدم استفاده» نیست."
                            else "برای این برنامه در بازه انتخاب‌شده آماری ثبت نشده است.",
                            color = colors.muted, fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("مجوزهای درخواستی") {
                    if (perms == null) {
                        Text("داده مجوزی برای این برنامه در آخرین اسکن موجود نیست.", color = colors.muted, fontSize = 13.sp)
                    } else {
                        Text(
                            "${faNum(perms.requestedPermissions.size)} مجوز درخواستی • ${faNum(perms.grantedPermissions.size)} مجوز داده‌شده • ${faNum(perms.grantedDangerousCount)} خطرناکِ داده‌شده",
                            color = colors.muted, fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        perms.requestedPermissions.forEach { permission ->
                            val granted = permission in perms.grantedPermissions
                            val dangerous = permission in perms.dangerousPermissions
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = when {
                                        dangerous -> Color(0xFFFB7185)
                                        granted -> Color(0xFF2DD4BF)
                                        else -> colors.muted
                                    },
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(permissionShortFa(permission), color = colors.ink, fontSize = 13.sp)
                                }
                                Text(
                                    when {
                                        dangerous -> "خطرناک • داده‌شده"
                                        granted -> "داده‌شده"
                                        else -> "داده نشده"
                                    },
                                    color = when {
                                        dangerous -> Color(0xFFFB7185)
                                        granted -> Color(0xFF2DD4BF)
                                        else -> colors.muted
                                    },
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DetailActionButton("تنظیمات برنامه") { openAppInfo(context, packageName) }
                    DetailActionButton("حذف برنامه") { openUninstall(context, packageName) }
                }
                Text(
                    "«حذف برنامه» فقط جریان رسمی حذف اندروید را باز می‌کند و بدون تأیید شما چیزی حذف نمی‌شود.",
                    color = colors.muted, fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
internal fun DetailCard(title: String, content: @Composable () -> Unit) {
    val colors = LocalAppColors.current
    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

// ─── Files ────────────────────────────────────────────────────────────────────

@Composable
internal fun FilesDetailScreen(
    state: ScannerSectionState<StorageUi>,
    query: String,
    onQueryChange: (String) -> Unit,
    sort: ScannerDetailLogic.FileSort,
    onSortChange: (ScannerDetailLogic.FileSort) -> Unit,
    filter: ScannerDetailLogic.FileFilter,
    onFilterChange: (ScannerDetailLogic.FileFilter) -> Unit,
    listState: LazyListState,
    onBack: () -> Unit,
    onFileClick: (Long) -> Unit,
    onOpenMediaSettings: (() -> Unit)?,
) {
    DetailScaffold(title = "فایل‌های کشف‌شده", subtitle = "از اسکن رسانه‌ای آخرین اسکن", onBack = onBack) {
        SectionGate(state) { storage, limitations ->
            val visible = ScannerDetailLogic.filterFiles(storage.discoveredFiles, query, filter, sort)
            val mediaBlocked = limitations.any { it.contains("media_files") && it.contains("permission_required") }
            Column(modifier = Modifier.fillMaxSize()) {
                if (mediaBlocked) {
                    PermissionBanner(
                        text = "دسترسی رسانه/فایل داده نشده است؛ فایل‌ها قابل خواندن نیستند. این به معنای نبودن فایل نیست.",
                        actionLabel = "باز کردن تنظیمات برنامه",
                        onAction = onOpenMediaSettings,
                    )
                }
                SearchField(query, onQueryChange, "جست‌وجو در نام فایل…")
                FilterDropdown(
                    label = "فیلتر",
                    options = listOf(
                        ScannerDetailLogic.FileFilter.ALL to "همه",
                        ScannerDetailLogic.FileFilter.LARGE to "بزرگ",
                        ScannerDetailLogic.FileFilter.OLD to "قدیمی",
                    ),
                    selected = filter, onSelect = onFilterChange,
                )
                FilterDropdown(
                    label = "مرتب‌سازی",
                    options = listOf(
                        ScannerDetailLogic.FileSort.SIZE_DESC to "بزرگ‌ترین",
                        ScannerDetailLogic.FileSort.SIZE_ASC to "کوچک‌ترین",
                        ScannerDetailLogic.FileSort.OLDEST_FIRST to "قدیمی‌ترین تغییر",
                        ScannerDetailLogic.FileSort.NEWEST_FIRST to "جدیدترین تغییر",
                    ),
                    selected = sort, onSelect = onSortChange,
                )
                val colors = LocalAppColors.current
                Text(
                    "${faNum(visible.size)} فایل نمایش داده می‌شود • بزرگ: ${faNum(storage.largeFileCount)} • قدیمی: ${faNum(storage.oldFileCount)}",
                    color = colors.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LimitationsBanner(limitations)
                if (visible.isEmpty()) {
                    CenteredNote(
                        if (mediaBlocked) "فهرست فایل‌ها به دلیل نبود دسترسی خالی است."
                        else "فایلی در محدوده مجاز آخرین اسکن یافت نشد."
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visible, key = { it.file.mediaStoreId }) { item ->
                            FileRow(item, onClick = { onFileClick(item.file.mediaStoreId) })
                        }
                        item { Spacer(Modifier.height(20.dp)) }
                    }
                }
                Text(
                    "تشخیص فایل‌های تکراری در نسخه فعلی پشتیبانی نمی‌شود؛ هم‌نامی به‌تنهایی نشانه تکراری بودن نیست و فایلی به این عنوان علامت نمی‌خورد.",
                    color = colors.muted, fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun FileRow(item: DiscoveredFileUi, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    val categories = listOfNotNull(
        if (item.isLarge) "بزرگ" else null,
        if (item.isOld) "قدیمی" else null,
    ).joinToString(" • ")
    val fileKind = ScannerDetailLogic.fileKind(item.file.mimeType, item.file.localDisplayName)
    val fileIcon = when (fileKind) {
        "audio" -> Icons.Default.MusicNote
        "video" -> Icons.Default.Movie
        "image" -> Icons.Default.Image
        "pdf" -> Icons.Default.PictureAsPdf
        "text" -> Icons.Default.Description
        "archive" -> Icons.Default.Archive
        else -> Icons.Default.InsertDriveFile
    }
    val fileTint = when (fileKind) {
        "audio" -> Color(0xFF8B7CF6)
        "video" -> Color(0xFFFB7185)
        "image" -> Color(0xFF2DD4BF)
        "pdf" -> Color(0xFFF87171)
        "text" -> Color(0xFFF2C94C)
        "archive" -> Color(0xFFFB923C)
        else -> Color(0xFF8B7CF6)
    }
    GlassCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), cornerRadius = 18.dp) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(44.dp).clip(HamsafarShape.full).background(fileTint.copy(0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(fileIcon, contentDescription = null, tint = fileTint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.file.localDisplayName ?: "فایل بدون نام",
                    color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${faBytes(item.file.sizeBytes)} • تغییر: ${faDate(item.file.modifiedAtEpochMs)}" +
                        if (categories.isNotBlank()) " • $categories" else "",
                    color = colors.muted, fontSize = 12.sp,
                )
                Text(
                    ScannerDetailLogic.fileTypeFa(item.file.mimeType, item.file.localDisplayName),
                    color = colors.muted, fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
internal fun FileDetailScreen(
    state: ScannerSectionState<StorageUi>,
    mediaStoreId: Long,
    onBack: () -> Unit,
) {
    DetailScaffold(title = "جزئیات فایل", onBack = onBack) {
        SectionGate(state) { storage, _ ->
            val item = storage.discoveredFiles.firstOrNull { it.file.mediaStoreId == mediaStoreId }
            if (item == null) {
                CenteredNote("این فایل در اسکن فعلی یافت نشد؛ ممکن است اسکن جدید اجرا شده باشد.")
                return@SectionGate
            }
            val colors = LocalAppColors.current
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                DetailCard("اطلاعات فایل") {
                    KvRow("نام", item.file.localDisplayName ?: "ناموجود")
                    KvRow("حجم", faBytes(item.file.sizeBytes))
                    KvRow("آخرین تغییر", faDate(item.file.modifiedAtEpochMs))
                    KvRow("نوع فایل", ScannerDetailLogic.fileTypeFa(item.file.mimeType, item.file.localDisplayName))
                    KvRow("محدوده دسترسی", "رسانه مشترک — فقط متادیتا، بدون مسیر کامل")
                }
                Spacer(Modifier.height(12.dp))
                DetailCard("چرا در نتایج آمده است؟") {
                    if (item.isLarge) {
                        Text("• در گروه فایل‌های بزرگ قرار گرفته است (حد آستانه اسکن: حداقل ۱ گیگابایت).", color = colors.ink, fontSize = 13.sp)
                    }
                    if (item.isOld) {
                        Text("• در گروه فایل‌های قدیمی قرار گرفته است (بیش از یک سال از آخرین تغییر گذشته است).", color = colors.ink, fontSize = 13.sp)
                    }
                    Text("• گروه تکراری: تشخیص تکراری در نسخه فعلی پشتیبانی نمی‌شود.", color = colors.muted, fontSize = 13.sp)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "حذف فایل در نسخه فعلی فعال نیست؛ هم‌سفر به‌صورت خودکار هیچ فایلی را حذف نمی‌کند.",
                    color = colors.muted, fontSize = 12.sp,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
internal fun PermissionBanner(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        cornerRadius = 14.dp, glowColor = Color(0xFFFB7185),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text, color = colors.ink, fontSize = 13.sp)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(8.dp))
                DetailActionButton(actionLabel, onAction)
            }
        }
    }
}
