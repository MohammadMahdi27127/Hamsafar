package com.hamsafar.app.feature.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.ScreenHeading
import com.hamsafar.app.core.ui.SoftChip
import com.hamsafar.app.theme.LocalAppColors
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ScanDetailScreen(
    detail: ScanDetail,
    state: ScanUiState,
    onBack: () -> Unit,
    onChooseFolder: () -> Unit,
    onGrantUsageAccess: () -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onDeleteFile: (ScannedFile) -> Unit
) {
    val c = LocalAppColors.current
    val title = when (detail) {
        ScanDetail.STORAGE -> "جزئیات فضای ذخیره‌سازی"
        ScanDetail.SECURITY -> "گزارش امنیتی"
        ScanDetail.RAM -> "وضعیت حافظه RAM"
    }
    val subtitle = when (detail) {
        ScanDetail.STORAGE -> "برنامه‌ها، فایل‌های قدیمی و پیشنهادهای پاکسازی"
        ScanDetail.SECURITY -> "نشانه‌های ریسک در برنامه‌ها و فایل‌های انتخاب‌شده"
        ScanDetail.RAM -> "مقدار حافظه در دسترس در لحظه اسکن"
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(Icons.Outlined.ArrowBack, "بازگشت", onBack, tint = c.accent1)
            Spacer(Modifier.width(8.dp))
            ScreenHeading(title, subtitle, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (detail) {
                ScanDetail.STORAGE -> StorageDetails(
                    state = state,
                    onChooseFolder = onChooseFolder,
                    onGrantUsageAccess = onGrantUsageAccess,
                    onOpenAppSettings = onOpenAppSettings,
                    onDeleteFile = onDeleteFile
                )
                ScanDetail.SECURITY -> SecurityDetails(
                    state = state,
                    onChooseFolder = onChooseFolder,
                    onOpenAppSettings = onOpenAppSettings
                )
                ScanDetail.RAM -> RamDetails(state)
            }
            state.error?.let { Text(it, color = c.accent2, fontSize = 11.sp) }
            state.notice?.let { Text(it, color = c.accent1, fontSize = 11.sp) }
        }
    }
}

@Composable
private fun StorageDetails(
    state: ScanUiState,
    onChooseFolder: () -> Unit,
    onGrantUsageAccess: () -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onDeleteFile: (ScannedFile) -> Unit
) {
    val c = LocalAppColors.current
    val report = state.report

    if (report == null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("هنوز اسکن انجام نشده است.", color = c.ink, fontWeight = FontWeight.Bold)
            Text("به صفحه قبل برگرد و اسکن دستگاه را شروع کن.", color = c.muted, fontSize = 11.sp)
        }
        return
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.Storage, contentDescription = "فضای ذخیره‌سازی", first = Color(0xFF16A085), second = Color(0xFF087F8C))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("فضای اشغال‌شده", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("${formatBytes(report.storage.usedBytes)} از ${formatBytes(report.storage.totalBytes)}", color = c.muted, fontSize = 11.sp)
            }
            Text("${report.storage.usedPercent}٪", color = c.accent1, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { report.storage.usedPercent / 100f },
            modifier = Modifier.fillMaxWidth().height(9.dp),
            color = c.accent1,
            trackColor = c.chip
        )
        Spacer(Modifier.height(7.dp))
        Text("${formatBytes(report.storage.availableBytes)} فضای آزاد", color = c.muted, fontSize = 11.sp)
    }

    if (!report.usageAccessGranted) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("دسترسی آمار استفاده فعال نیست", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                "برای خواندن حجم داده و کش برنامه‌ها و زمان آخرین استفاده، باید دسترسی Usage Access را از تنظیمات اندروید فعال کنی.",
                color = c.muted,
                fontSize = 11.sp
            )
            GradientButton("فعال‌سازی دسترسی آمار برنامه‌ها", Modifier.fillMaxWidth(), onClick = onGrantUsageAccess)
        }
    }

    SectionTitle("برنامه‌ها بر اساس حجم و میزان استفاده")
    if (report.apps.isEmpty()) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("برنامه قابل‌نمایشی پیدا نشد.", color = c.muted, fontSize = 11.sp)
        }
    } else {
        report.apps.take(40).forEach { app ->
            AppStorageRow(app = app, onOpenSettings = { onOpenAppSettings(app.packageName) })
        }
    }

    SectionTitle("فایل‌های پوشه انتخاب‌شده")
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "برای رعایت حریم خصوصی، هم‌سفر فقط پوشه‌ای را بررسی می‌کند که خودت انتخاب می‌کنی؛ دسترسی کلی به حافظه گوشی درخواست نمی‌شود. قدمت فایل بر اساس آخرین زمان تغییر است، نه آخرین زمان باز شدن.",
            color = c.muted,
            fontSize = 11.sp
        )
        GradientButton(
            text = if (state.isScanningFolder) "در حال بررسی پوشه…" else "انتخاب پوشه برای اسکن فایل‌ها",
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isScanningFolder,
            onClick = onChooseFolder
        )
        state.selectedFolderName?.let { Text("$it · ${state.scannedFiles.size} فایل", color = c.accent1, fontSize = 10.sp) }
    }
    if (state.scannedFiles.isNotEmpty()) {
        state.scannedFiles
            .sortedByDescending { isOldFile(it.lastModifiedMillis) }
            .take(100)
            .forEach { file -> ScannedFileRow(file = file, onDelete = { onDeleteFile(file) }) }
    }
}

@Composable
private fun AppStorageRow(
    app: AppStorageItem,
    onOpenSettings: () -> Unit
) {
    val c = LocalAppColors.current
    val age = app.lastUsedAtMillis?.let(::inactivityLabel) ?: "زمان استفاده در دسترس نیست"
    val days = app.lastUsedAtMillis?.let {
        ((System.currentTimeMillis() - it).coerceAtLeast(0L) / DAY_MILLIS).toInt()
    }
    val inactiveForReview = days != null && days >= 60

    GlassCard(Modifier.fillMaxWidth(), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                icon = Icons.Outlined.Apps,
                size = 42.dp,
                first = c.accent1,
                second = c.accent2,
                contentDescription = "برنامه ${app.appName}"
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    app.appName,
                    color = c.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(app.packageName, color = c.muted, fontSize = 9.sp, maxLines = 1)
                Text(
                    if (app.isSystemApp) "برنامه سیستمی" else "برنامه نصب‌شده",
                    color = c.muted,
                    fontSize = 9.sp
                )
            }
            if (inactiveForReview) {
                SoftChip("بررسی برای حذف", selected = true)
            }
        }

        Spacer(Modifier.height(13.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("حجم کل برنامه", color = c.muted, fontSize = 10.sp)
                Text(
                    app.totalBytes?.let(::formatStorageBytes) ?: "نامشخص",
                    color = c.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                if (app.totalBytes == null) "نیازمند دسترسی آمار استفاده" else "فضای اشغال‌شده",
                color = c.muted,
                fontSize = 9.sp
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            AppSizeMetric(
                label = "خود برنامه",
                value = app.appBytes?.let(::formatStorageBytes) ?: "نامشخص",
                modifier = Modifier.weight(1f)
            )
            AppSizeMetric(
                label = "داده‌ها",
                value = app.dataBytes?.let(::formatStorageBytes) ?: "نامشخص",
                modifier = Modifier.weight(1f)
            )
            AppSizeMetric(
                label = "حافظه کش",
                value = app.cacheBytes?.let(::formatStorageBytes) ?: "نامشخص",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.AccessTime,
                contentDescription = null,
                tint = c.muted,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("آخرین استفاده", color = c.muted, fontSize = 9.sp)
                Text(
                    app.lastUsedAtMillis?.let(::formatDate) ?: "اطلاعات در دسترس نیست",
                    color = c.ink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            if (inactiveForReview) {
                SoftChip("غیرفعال", selected = true)
            } else {
                Text(age, color = c.muted, fontSize = 9.sp)
            }
        }

        if (inactiveForReview) {
            Text(
                "این برنامه حداقل دو ماه استفاده نشده است. اگر به آن نیاز نداری، حذفش را بررسی کن.",
                color = c.muted,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text(
                if (app.isSystemApp) "مشاهده اطلاعات برنامه" else "مدیریت برنامه در تنظیمات",
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun AppSizeMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val c = LocalAppColors.current
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(c.chip)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(label, color = c.muted, fontSize = 9.sp, maxLines = 1)
        Text(
            value,
            color = c.ink,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2
        )
    }
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes < 0L) return "نامشخص"
    val units = listOf("بایت", "کیلوبایت", "مگابایت", "گیگابایت", "ترابایت")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    val formatter = NumberFormat.getNumberInstance(Locale("fa", "IR")).apply {
        maximumFractionDigits = if (unitIndex == 0) 0 else 1
        minimumFractionDigits = if (unitIndex == 0) 0 else 1
    }
    return "${formatter.format(value)} ${units[unitIndex]}"
}

@Composable
private fun SecurityDetails(
    state: ScanUiState,
    onChooseFolder: () -> Unit,
    onOpenAppSettings: (String) -> Unit
) {
    val c = LocalAppColors.current
    val report = state.report

    if (report == null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("برای دریافت گزارش امنیتی ابتدا اسکن دستگاه را اجرا کن.", color = c.muted, fontSize = 11.sp)
        }
    } else {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Outlined.Security, contentDescription = "امنیت", first = Color(0xFFD97706), second = Color(0xFFB45309))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("موارد نیازمند بررسی", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("${report.securityFindings.size} نشانه در برنامه‌های نصب‌شده", color = c.muted, fontSize = 10.sp)
                }
            }
            Text(
                "این موارد به معنی آلوده بودن قطعی برنامه نیستند؛ فقط شاخص‌هایی مانند نسخه آزمایشی، اشکال‌زدایی، منبع نصب نامشخص یا چند مجوز حساس را نشان می‌دهند.",
                color = c.muted,
                fontSize = 10.sp
            )
        }

        if (report.securityFindings.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("نشانه مهمی بر اساس بررسی‌های فعلی پیدا نشد.", color = c.accent1, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("این نتیجه تضمین نمی‌کند که دستگاه عاری از بدافزار است.", color = c.muted, fontSize = 10.sp)
            }
        } else {
            report.securityFindings.forEach { finding ->
                GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(
                            Icons.Outlined.Security,
                            size = 38.dp,
                            first = if (finding.riskLevel == SecurityRiskLevel.ELEVATED) Color(0xFFDC5555) else Color(0xFFD97706),
                            second = Color(0xFF8C3D76),
                            contentDescription = "نشانه امنیتی"
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(finding.appName, color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            SoftChip(
                                if (finding.riskLevel == SecurityRiskLevel.ELEVATED) "ریسک بالاتر" else "نیازمند بررسی",
                                selected = true
                            )
                        }
                    }
                    finding.reasons.forEach { reason ->
                        Text("• $reason", color = c.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    TextButton(onClick = { onOpenAppSettings(finding.packageName) }, modifier = Modifier.align(Alignment.End)) {
                        Text("باز کردن اطلاعات برنامه")
                    }
                }
            }
        }
    }

    SectionTitle("بررسی فایل‌های اجرایی و APK")
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "برای بررسی فایل‌های یک پوشه، آن را انتخاب کن. هم‌سفر پسوند فایل‌های اجرایی و APK را علامت‌گذاری می‌کند؛ تشخیص قطعی بدافزار به موتور ضدبدافزار و پایگاه امضای به‌روز نیاز دارد.",
            color = c.muted,
            fontSize = 10.sp
        )
        GradientButton(
            text = if (state.isScanningFolder) "در حال بررسی پوشه…" else "انتخاب پوشه برای بررسی امنیتی",
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isScanningFolder,
            onClick = onChooseFolder
        )
    }
    state.scannedFiles.filter { it.isExecutableOrApk }.forEach { file ->
        ScannedFileRow(file = file, onDelete = null)
    }
}

@Composable
private fun RamDetails(state: ScanUiState) {
    val c = LocalAppColors.current
    val report = state.report
    val ram = report?.ram
    if (report == null || ram == null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("برای مشاهده RAM ابتدا اسکن دستگاه را اجرا کن.", color = c.muted, fontSize = 11.sp)
        }
        return
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.AccessTime, contentDescription = "حافظه RAM", first = Color(0xFF3979CB), second = Color(0xFF6555C7))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("RAM در دسترس", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("در زمان ${formatTime(report.scannedAtMillis)}", color = c.muted, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(formatBytes(ram.availableBytes), color = c.accent1, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("از ${formatBytes(ram.totalBytes)} حافظه کل", color = c.muted, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { ram.availablePercent / 100f },
            modifier = Modifier.fillMaxWidth().height(9.dp),
            color = c.accent1,
            trackColor = c.chip
        )
        Spacer(Modifier.height(7.dp))
        Text("${ram.availablePercent}٪ در دسترس · ${formatBytes(ram.usedBytes)} در حال استفاده", color = c.muted, fontSize = 10.sp)
        if (ram.lowMemory) {
            SoftChip("سیستم حافظه کمی در اختیار دارد", selected = true)
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = c.accent1)
            Spacer(Modifier.width(8.dp))
            Text("نکته درباره RAM", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Text(
            "مقدار RAM در دسترس دائماً با اجرای برنامه‌ها تغییر می‌کند. هم‌سفر فقط وضعیت واقعی سیستم را گزارش می‌کند و برای آزادسازی حافظه، برنامه‌های دیگر را به‌زور نمی‌بندد؛ اندروید خودش حافظه را مدیریت می‌کند.",
            color = c.muted,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun ScannedFileRow(file: ScannedFile, onDelete: (() -> Unit)?) {
    val c = LocalAppColors.current
    val ageLabel = fileAgeLabel(file.lastModifiedMillis)
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                Icons.Outlined.FolderOpen,
                size = 36.dp,
                first = if (file.isExecutableOrApk) Color(0xFFD97706) else c.accent1,
                second = c.accent2,
                contentDescription = "فایل ${file.name}"
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(file.name, color = c.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text("${formatBytes(file.sizeBytes)} · ${formatDate(file.lastModifiedMillis)}", color = c.muted, fontSize = 9.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ageLabel?.let { SoftChip(it, selected = true) }
                    if (file.isExecutableOrApk) SoftChip("فایل اجرایی / APK", selected = true)
                }
            }
            if (onDelete != null) {
                TextButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف فایل", tint = c.accent2)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val c = LocalAppColors.current
    Text(text, color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}

private const val DAY_MILLIS = 24L * 60L * 60L * 1_000L

private fun inactivityLabel(lastUsedAtMillis: Long): String {
    val days = ((System.currentTimeMillis() - lastUsedAtMillis).coerceAtLeast(0L) / DAY_MILLIS).toInt()
    return when {
        days >= 1_095 -> "۳ سال یا بیشتر بدون استفاده"
        days >= 730 -> "حدود ۲ سال بدون استفاده"
        days >= 365 -> "حدود ۱ سال بدون استفاده"
        days >= 60 -> "بیش از ۲ ماه بدون استفاده"
        else -> "در ۲ ماه اخیر استفاده شده"
    }
}

private fun isOldFile(lastModifiedMillis: Long): Boolean =
    lastModifiedMillis > 0L && System.currentTimeMillis() - lastModifiedMillis >= 180L * DAY_MILLIS

private fun fileAgeLabel(lastModifiedMillis: Long): String? {
    if (lastModifiedMillis <= 0L) return null
    val days = ((System.currentTimeMillis() - lastModifiedMillis).coerceAtLeast(0L) / DAY_MILLIS).toInt()
    return when {
        days >= 1_095 -> "۳ سال بدون تغییر"
        days >= 730 -> "۲ سال بدون تغییر"
        days >= 365 -> "۱ سال بدون تغییر"
        days >= 180 -> "۶ ماه بدون تغییر"
        else -> null
    }
}

private fun formatDate(millis: Long): String =
    if (millis <= 0L) "تاریخ نامشخص"
    else SimpleDateFormat("yyyy/MM/dd", Locale("fa", "IR")).format(Date(millis))

private fun formatTime(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale("fa", "IR")).format(Date(millis))
