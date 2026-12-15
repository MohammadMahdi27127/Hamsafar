package app.hamsafar.android.feature.scanner

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.LocalAppColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Scanner detail destinations (internal to the scanner feature). */
enum class ScannerDestination {
    APPS, FILES, PERMISSIONS, STORAGE, DEVICE, FINDINGS, ACCESS_MANAGEMENT
}

internal fun fa(text: String): String = ScannerDetailLogic.toFaDigits(text)
internal fun faNum(value: Int): String = fa(value.toString())
internal fun faBytes(bytes: Long?): String =
    ScannerDetailLogic.formatBytes(bytes)?.let { fa(it) } ?: "ناموجود"
internal fun faDate(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0) return "ناموجود"
    val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
    return fa(fmt.format(Date(epochMs)))
}
internal fun permissionGroupFa(key: String): String = when (key) {
    "camera" -> "دوربین"
    "microphone" -> "میکروفون"
    "location" -> "موقعیت مکانی"
    "contacts" -> "مخاطبین"
    "storage_media" -> "فضای ذخیره و رسانه"
    "phone" -> "تلفن"
    "notifications" -> "اعلان‌ها"
    "sensors" -> "حسگرها"
    "sms" -> "پیامک"
    else -> "سایر"
}
internal fun permissionShortFa(permission: String): String =
    ScannerDetailLogic.permissionLabelFa(permission)

/** Detail screen shell: back button at start, centered title (RTL-safe). */
@Composable
internal fun DetailScaffold(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = LocalAppColors.current
    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(title, color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    if (subtitle != null) {
                        Text(subtitle, color = colors.muted, fontSize = 11.sp)
                    }
                }
                Box(
                    modifier = Modifier.align(Alignment.CenterStart)
                        .size(46.dp).clip(HamsafarShape.full)
                        .background(colors.card).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "بازگشت", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
            }
            content()
        }
    }
}

/** Renders the non-content section states; calls [content] only for Content. */
@Composable
internal fun <T> SectionGate(
    state: ScannerSectionState<T>,
    onPermissionAction: (() -> Unit)? = null,
    content: @Composable (T, List<String>) -> Unit,
) {
    val colors = LocalAppColors.current
    when (state) {
        is ScannerSectionState.Loading -> CenteredNote("در حال بارگذاری…")
        is ScannerSectionState.Empty -> CenteredNote(state.messageFa())
        is ScannerSectionState.PermissionRequired -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("دسترسی لازم است", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(8.dp))
            Text(state.messageFa(), color = colors.muted, fontSize = 14.sp)
            if (onPermissionAction != null) {
                Spacer(Modifier.height(16.dp))
                DetailActionButton("باز کردن تنظیمات سیستم", onPermissionAction)
            }
        }
        is ScannerSectionState.Unsupported -> CenteredNote(state.messageFa())
        is ScannerSectionState.ErrorState -> CenteredNote("خطا: ${state.message}")
        is ScannerSectionState.Content -> content(state.value, state.limitations)
    }
}

private fun ScannerSectionState.Empty.messageFa(): String = when {
    message.contains("No scan yet") -> "هنوز اسکنی انجام نشده است. ابتدا از صفحه اصلی اسکن را اجرا کنید."
    message.contains("app inventory") -> "در آخرین اسکن، فهرست برنامه‌ها جمع‌آوری نشده است."
    message.contains("storage") -> "در آخرین اسکن، اطلاعات ذخیره‌سازی جمع‌آوری نشده است."
    message.contains("device information was collected") -> "در آخرین اسکن، اطلاعات دستگاه جمع‌آوری نشده است."
    message.contains("permission audit") -> "در آخرین اسکن، بررسی مجوزها انجام نشده است."
    else -> message
}

private fun ScannerSectionState.PermissionRequired.messageFa(): String = when (area) {
    ScannerUiMapper.USAGE_AREA ->
        "برای نمایش آمار استفاده، دسترسی «آمار استفاده» لازم است. پس از اعطای آن، اسکن را دوباره اجرا کنید."
    ScannerUiMapper.MEDIA_AREA ->
        "برای نمایش فایل‌های کشف‌شده، دسترسی رسانه/فایل لازم است. پس از اعطا، اسکن را دوباره اجرا کنید."
    ScannerUiMapper.APPS_AREA ->
        "برای نمایش فهرست برنامه‌ها دسترسی لازم است."
    else -> message
}

private fun ScannerSectionState.Unsupported.messageFa(): String =
    "این اطلاعات روی این دستگاه/نسخه اندروید در دسترس نیست."

@Composable
internal fun CenteredNote(text: String) {
    val colors = LocalAppColors.current
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = colors.muted, fontSize = 15.sp)
    }
}

@Composable
internal fun LimitationsBanner(limitations: List<String>) {
    val colors = LocalAppColors.current
    if (limitations.isEmpty()) return
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        cornerRadius = 14.dp,
        glowColor = colors.gold,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("محدودیت‌های این اسکن", color = colors.ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            limitations.forEach { limitation ->
                Text("• ${limitationEnToFa(limitation)}", color = colors.muted, fontSize = 12.sp)
            }
        }
    }
}

private fun limitationEnToFa(raw: String): String {
    val areaFa = when {
        raw.startsWith("usage") -> "آمار استفاده"
        raw.startsWith("media_files") -> "فایل‌های رسانه‌ای"
        raw.startsWith("app_storage") -> "حجم برنامه‌ها"
        raw.startsWith("apps") -> "برنامه‌ها"
        raw.startsWith("permissions") -> "مجوزها"
        raw.startsWith("storage") -> "فضای ذخیره‌سازی"
        raw.startsWith("memory") -> "حافظه"
        raw.startsWith("device") -> "دستگاه"
        raw.startsWith("security") -> "امنیت"
        else -> raw.substringBefore(':')
    }
    val rest = raw.substringAfter(':', "").trim()
    val statusFa = coverageStatusFa(rest.substringBefore(' ', "").trim())
    val reason = rest.substringAfter('(', "").substringBefore(')').trim()
    val reasonFa = coverageReasonFa(reason)
    return if (reasonFa.isNotBlank()) "$areaFa: $statusFa — $reasonFa" else "$areaFa: $statusFa"
}

/** Persian label for a coverage status wire value (display layer only). */
internal fun coverageStatusFa(status: String): String = when (status) {
    "complete" -> "کامل"
    "limited" -> "محدود"
    "unavailable" -> "در دسترس نیست"
    "unknown" -> "نامشخص"
    "not_applicable" -> "قابل اعمال نیست"
    else -> fa(status)
}

/** Persian label for a coverage/permission reason code (display layer only). */
internal fun coverageReasonFa(reason: String): String = when (reason) {
    "permission_required" -> "نیاز به مجوز"
    "permitted_scope_only" -> "فقط محدوده مجاز بررسی شده است"
    "package_visibility_filtered" -> "فهرست برنامه‌ها توسط سیستم محدود شده است"
    "package_not_visible" -> "برنامه برای سیستم قابل مشاهده نیست"
    "patch_level_unavailable" -> "سطح وصله امنیتی در دسترس نیست"
    "activity_manager_unavailable" -> "اطلاعات حافظه در دسترس نیست"
    "no_readable_volume" -> "حجم قابل خواندن یافت نشد"
    "usage_stats_unavailable" -> "آمار استفاده در دسترس نیست"
    "no_usage_data" -> "داده استفاده‌ای وجود ندارد"
    "query_failed" -> "خواندن فایل‌ها ناموفق بود"
    "indicators_unavailable" -> "شاخص‌های امنیتی در دسترس نیستند"
    "collector_error" -> "خطا در جمع‌آوری داده"
    "unsupported" -> "پشتیبانی نمی‌شود"
    else -> ""
}

/** Persian label for a persisted permission-state wire value. */
internal fun permissionStateFa(state: String): String = when (state) {
    "available" -> "در دسترس"
    "granted" -> "اعطا شده"
    "limited" -> "محدود"
    "permission_required" -> "نیاز به مجوز"
    "unavailable" -> "در دسترس نیست"
    "unknown" -> "نامشخص"
    else -> coverageStatusFa(state)
}

@Composable
internal fun SearchField(query: String, onQueryChange: (String) -> Unit, placeholder: String) {
    val colors = LocalAppColors.current
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder, color = colors.muted, fontSize = 14.sp) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "جست‌وجو", tint = colors.muted) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.card,
            unfocusedContainerColor = colors.card,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** Dropdown filter/sort selector: shows "<label>: <selected>" and opens a menu. */
@Composable
internal fun <T> FilterDropdown(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val colors = LocalAppColors.current
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(colors.card).clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "$label: $selectedLabel",
                color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = "انتخاب",
                tint = colors.muted,
                modifier = Modifier.size(22.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, optionLabel) ->
                val isSelected = value == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            optionLabel,
                            color = if (isSelected) colors.ink else colors.muted,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = colors.accent1,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
internal fun DetailActionButton(text: String, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier.clip(HamsafarShape.full)
            .background(colors.accent1).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(text, color = colors.buttonText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
internal fun KvRow(label: String, value: String) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = colors.muted, fontSize = 13.sp)
        Spacer(Modifier.width(16.dp))
        Text(value, color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun AppIconView(packageName: String, label: String?, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        }.getOrNull()
    }
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(colors.card),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = label, modifier = Modifier.size(size))
        } else {
            Text(
                (label?.firstOrNull()?.uppercase() ?: "?"),
                color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 18.sp,
            )
        }
    }
}

internal fun openAppInfo(context: Context, packageName: String) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    )
    runCatching { context.startActivity(intent) }
        .exceptionOrNull()?.let { if (it is ActivityNotFoundException) Unit }
}

internal fun openUninstall(context: Context, packageName: String) {
    val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
    runCatching { context.startActivity(intent) }
}

/** Live Usage Access check (re-evaluated whenever the tick changes). */
internal fun isUsageAccessGranted(context: Context): Boolean {
    val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
    return runCatching {
        ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
}

/** Live media-read permission check (any granted media permission). */
internal fun isMediaAccessGranted(context: Context): Boolean {
    val candidates = arrayOf(
        android.Manifest.permission.READ_MEDIA_IMAGES,
        android.Manifest.permission.READ_MEDIA_VIDEO,
        android.Manifest.permission.READ_MEDIA_AUDIO,
        android.Manifest.permission.READ_EXTERNAL_STORAGE,
    )
    return candidates.any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
}

/** Tick bumped on ON_RESUME so live permission checks re-run after Settings. */
@Composable
internal fun rememberResumeTick(): Int {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = context as? LifecycleOwner
    DisposableEffect(owner) {
        if (owner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}
