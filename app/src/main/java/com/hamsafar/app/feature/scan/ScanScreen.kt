package com.hamsafar.app.feature.scan

import android.animation.ValueAnimator
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.ScreenHeading
import com.hamsafar.app.core.ui.SoftChip
import com.hamsafar.app.core.ui.StaggeredEntrance
import com.hamsafar.app.theme.LocalAppColors
import com.hamsafar.app.feature.calendar.CalendarEngine
import java.util.Date
import java.util.Locale

internal enum class ScanDetail { STORAGE, SECURITY, RAM }

@Composable
fun ScanScreen(
    viewModel: ScanViewModel,
    onMenu: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var selectedDetail by remember { mutableStateOf<ScanDetail?>(null) }
    val context = LocalContext.current

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.scanFolder(uri)
    }

    BackHandler(enabled = selectedDetail != null) {
        selectedDetail = null
    }

    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        if (selectedDetail == null) {
            ScanOverview(
                state = state,
                onMenu = onMenu,
                onStartScan = viewModel::scanDevice,
                onOpenStorage = { selectedDetail = ScanDetail.STORAGE },
                onOpenSecurity = { selectedDetail = ScanDetail.SECURITY },
                onOpenRam = { selectedDetail = ScanDetail.RAM }
            )
        } else {
            ScanDetailScreen(
                detail = selectedDetail!!,
                state = state,
                onBack = { selectedDetail = null },
                onChooseFolder = { folderPicker.launch(null) },
                onGrantUsageAccess = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                },
                onOpenAppSettings = { packageName ->
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = android.net.Uri.parse("package:$packageName")
                            }
                        )
                    }
                },
                onDeleteFile = viewModel::requestDeleteFile
            )
        }
    }

    state.pendingDeleteFile?.let { file ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDeleteFile,
            title = { Text("حذف فایل؟") },
            text = { Text("فایل «${file.name}» از پوشه‌ای که انتخاب کرده‌ای حذف شود؟ این کار ممکن است قابل بازگشت نباشد.") },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDeleteFile) { Text("حذف فایل") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDeleteFile) { Text("انصراف") }
            }
        )
    }
}


@Composable
private fun ScanOverview(
    state: ScanUiState,
    onMenu: () -> Unit,
    onStartScan: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenRam: () -> Unit
) {
    val c = LocalAppColors.current
    val report = state.report
    val progressTarget = when {
        state.isScanning -> 72
        report != null -> 100
        else -> 0
    }
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val progress by animateIntAsState(
        targetValue = progressTarget,
        animationSpec = tween(if (motion) 700 else 1),
        label = "scan-progress"
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StaggeredEntrance(0, Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(Icons.Outlined.Menu, "باز کردن منو", onMenu, tint = c.accent1)
                Spacer(Modifier.width(8.dp))
                ScreenHeading("اسکن", "وضعیت حافظه، فایل‌ها و امنیت دستگاه", Modifier.weight(1f))
            }
        }

        StaggeredEntrance(1, Modifier.fillMaxWidth()) {
            ScanOrb(progress = progress, scanning = state.isScanning)
        }

        StaggeredEntrance(2, Modifier.fillMaxWidth()) {
            Text("ابزارهای دستگاه", color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        StaggeredEntrance(3, Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ScanSummaryCard(
                modifier = Modifier.weight(1f),
                title = "پاکسازی‌کننده",
                value = if (report == null) "آماده" else "بررسی شد",
                subtitle = "بررسی فضای قابل پاک‌سازی",
                icon = Icons.Outlined.CleaningServices,
                color = Color(0xFF2DD4BF),
                onClick = onOpenStorage
            )
            ScanSummaryCard(
                modifier = Modifier.weight(1f),
                title = "فایل‌های بلااستفاده",
                value = if (state.scannedFiles.isEmpty()) "—" else CalendarEngine.digits(state.scannedFiles.size),
                subtitle = if (state.scannedFiles.isEmpty()) "پس از انتخاب پوشه" else "فایل بررسی‌شده",
                icon = Icons.Outlined.FolderOpen,
                color = Color(0xFF8B7CF6),
                onClick = onOpenStorage,
                attention = state.scannedFiles.any { it.isExecutableOrApk }
            )
        }
        }
        StaggeredEntrance(4, Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ScanSummaryCard(
                modifier = Modifier.weight(1f),
                title = "فضای ذخیره‌سازی",
                value = report?.let { "${CalendarEngine.digits(it.storage.usedPercent)}٪" } ?: "—",
                subtitle = report?.let { "${formatBytes(it.storage.availableBytes)} آزاد" } ?: "پس از اسکن",
                icon = Icons.Outlined.Storage,
                color = Color(0xFFF2C94C),
                onClick = onOpenStorage
            )
            ScanSummaryCard(
                modifier = Modifier.weight(1f),
                title = "مدیریت برنامه‌ها",
                value = report?.let { CalendarEngine.digits(it.apps.size) } ?: "—",
                subtitle = report?.let { "${CalendarEngine.digits(it.securityFindings.size)} مورد نیازمند بررسی" } ?: "پس از اسکن",
                icon = Icons.Outlined.Apps,
                color = Color(0xFF48A7E8),
                onClick = onOpenSecurity,
                attention = report?.securityFindings?.isNotEmpty() == true
            )
        }
        }

        StaggeredEntrance(5, Modifier.fillMaxWidth()) {
        ScanSummaryCard(
            modifier = Modifier.fillMaxWidth(),
            title = "حافظه RAM",
            value = report?.let { "${CalendarEngine.digits(100 - it.ram.availablePercent)}٪ پر" } ?: "—",
            subtitle = report?.let { "${formatBytes(it.ram.availableBytes)} آزاد از ${formatBytes(it.ram.totalBytes)}" } ?: "پس از اسکن",
            icon = Icons.Outlined.Memory,
            color = Color(0xFF3979CB),
            onClick = onOpenRam,
            horizontal = true
        )
        }

        if (report != null && !report.usageAccessGranted) {
            GlassCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                Text("برای نمایش حجم و زمان آخرین استفاده از هر برنامه، دسترسی «آمار استفاده» لازم است.", color = c.muted, fontSize = 11.sp)
                TextButton(onClick = onOpenStorage, modifier = Modifier.align(Alignment.End)) {
                    Text("مشاهده جزئیات و فعال‌سازی")
                }
            }
        }

        state.error?.let { Text(it, color = c.danger, fontSize = 11.sp) }
        state.notice?.let { Text(it, color = c.accent1, fontSize = 11.sp) }

        StaggeredEntrance(6, Modifier.fillMaxWidth()) {
        GradientButton(
            text = if (state.isScanning) "در حال اسکن…" else "شروع اسکن",
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isScanning,
            onClick = onStartScan
        )
        }
        Text(
            "در نسخه فعلی، بررسی فایل‌ها فقط در پوشه‌ای انجام می‌شود که خودت انتخاب می‌کنی. دسترسی گسترده به حافظه هنوز پیاده‌سازی نشده است.",
            color = c.muted,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun ScanSummaryCard(
    modifier: Modifier,
    title: String,
    value: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    onClick: () -> Unit,
    horizontal: Boolean = false,
    attention: Boolean = false
) {
    val c = LocalAppColors.current
    GlassCard(modifier = modifier.heightIn(min = if (horizontal) 92.dp else 142.dp), padding = 12.dp, onClick = onClick) {
        if (horizontal) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconTile(icon, size = 43.dp, first = color, second = color.copy(alpha = .65f), contentDescription = title)
                    if (attention) Box(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(10.dp).clip(CircleShape).background(Color(0xFFEF4444)))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(value, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(subtitle, color = c.muted, fontSize = 10.sp)
                }
                Text("‹", color = c.accent1, fontSize = 25.sp)
            }
        } else {
            Box {
                IconTile(icon, size = 42.dp, first = color, second = color.copy(alpha = .65f), contentDescription = title)
                if (attention) Box(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(10.dp).clip(CircleShape).background(Color(0xFFEF4444)))
            }
            Spacer(Modifier.height(9.dp))
            Text(title, color = c.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(value, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = c.muted, fontSize = 9.sp, maxLines = 2)
        }
    }
}


internal fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return CalendarEngine.digits(String.format(Locale.US, if (index >= 2) "%.1f %s" else "%.0f %s", value, units[index]))
}
