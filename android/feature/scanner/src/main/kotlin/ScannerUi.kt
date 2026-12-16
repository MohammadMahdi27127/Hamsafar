package app.hamsafar.android.feature.scanner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ─── Scanner screen ──────────────────────────────────────────────────────────

@Composable
fun ScannerScreen(
    overview: ScannerSectionState<OverviewUi> = ScannerSectionState.Loading,
    device: ScannerSectionState<DeviceUi> = ScannerSectionState.Loading,
    apps: ScannerSectionState<AppsUi> = ScannerSectionState.Loading,
    permissions: ScannerSectionState<PermissionsUi> = ScannerSectionState.Loading,
    storage: ScannerSectionState<StorageUi> = ScannerSectionState.Loading,
    findings: ScannerSectionState<FindingsUi> = ScannerSectionState.Loading,
    access: ScannerSectionState<AccessUi> = ScannerSectionState.Loading,
    scanProgress: ScannerScanProgress = ScannerScanProgress(ScannerScanUiState.IDLE, 0),
    onRunScan: (ScanReportType) -> Unit = {},
    onCancelScan: () -> Unit = {},
    onBack: () -> Unit = {},
    onOpenUsageSettings: (() -> Unit)? = null,
    onOpenMediaSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    // Progress/state come from the actual WorkManager job (observed
    // by the host): ENQUEUED/RUNNING are scanning, percent is the
    // worker-reported value and is 100 only after SUCCEEDED. There
    // is deliberately no local timer here.
    val isScanning = scanProgress.state == ScannerScanUiState.ENQUEUED ||
        scanProgress.state == ScannerScanUiState.RUNNING
    val progress = scanProgress.percent

    // ── Internal detail navigation (section B.12). Filter/sort/scroll
    // state lives here so returning from a sub-detail (app/file/finding)
    // restores the list exactly as it was left. ────────────────────────
    var detail by remember { mutableStateOf<ScannerDestination?>(null) }
    var selectedAppPackage by remember { mutableStateOf<String?>(null) }
    var selectedFileId by remember { mutableStateOf<Long?>(null) }
    var selectedFindingId by remember { mutableStateOf<String?>(null) }

    var appsQuery by remember { mutableStateOf("") }
    var appsSort by remember { mutableStateOf(ScannerDetailLogic.AppSort.NAME) }
    var appsFilter by remember { mutableStateOf(ScannerDetailLogic.AppFilter.ALL) }
    val appsListState = androidx.compose.foundation.lazy.rememberLazyListState()

    var filesQuery by remember { mutableStateOf("") }
    var filesSort by remember { mutableStateOf(ScannerDetailLogic.FileSort.SIZE_DESC) }
    var filesFilter by remember { mutableStateOf(ScannerDetailLogic.FileFilter.ALL) }
    val filesListState = androidx.compose.foundation.lazy.rememberLazyListState()

    var permQuery by remember { mutableStateOf("") }
    var permGroup by remember { mutableStateOf<String?>(null) }
    var permStatus by remember { mutableStateOf(ScannerDetailLogic.PermissionStatusFilter.ALL) }
    val permsListState = androidx.compose.foundation.lazy.rememberLazyListState()

    var findingSeverity by remember { mutableStateOf<FindingSeverity?>(null) }
    val findingsListState = androidx.compose.foundation.lazy.rememberLazyListState()

    val selectedApp = selectedAppPackage
    val selectedFile = selectedFileId
    val selectedFinding = selectedFindingId
    when {
        selectedApp != null -> {
            AppDetailScreen(state = apps, packageName = selectedApp, onBack = { selectedAppPackage = null })
            return
        }
        selectedFile != null -> {
            FileDetailScreen(state = storage, mediaStoreId = selectedFile, onBack = { selectedFileId = null })
            return
        }
        selectedFinding != null -> {
            FindingDetailScreen(
                state = findings, findingId = selectedFinding,
                onBack = { selectedFindingId = null },
                onFileClick = { selectedFileId = it },
            )
            return
        }
        detail != null -> {
            when (detail) {
                ScannerDestination.APPS -> AppsDetailScreen(
                    state = apps, query = appsQuery, onQueryChange = { appsQuery = it },
                    sort = appsSort, onSortChange = { appsSort = it },
                    filter = appsFilter, onFilterChange = { appsFilter = it },
                    listState = appsListState, onBack = { detail = null },
                    onAppClick = { selectedAppPackage = it },
                )
                ScannerDestination.FILES -> FilesDetailScreen(
                    state = storage, query = filesQuery, onQueryChange = { filesQuery = it },
                    sort = filesSort, onSortChange = { filesSort = it },
                    filter = filesFilter, onFilterChange = { filesFilter = it },
                    listState = filesListState, onBack = { detail = null },
                    onFileClick = { selectedFileId = it },
                    onOpenMediaSettings = onOpenMediaSettings,
                )
                ScannerDestination.PERMISSIONS -> PermissionsDetailScreen(
                    state = permissions, appsState = apps,
                    query = permQuery, onQueryChange = { permQuery = it },
                    groupKey = permGroup, onGroupChange = { permGroup = it },
                    status = permStatus, onStatusChange = { permStatus = it },
                    listState = permsListState, onBack = { detail = null },
                    onAppClick = { selectedAppPackage = it },
                )
                ScannerDestination.STORAGE -> StorageDetailScreen(
                    state = storage, onBack = { detail = null },
                    onFilesClick = { detail = ScannerDestination.FILES },
                    onOpenMediaSettings = onOpenMediaSettings,
                )
                ScannerDestination.DEVICE -> DeviceDetailScreen(state = device, onBack = { detail = null })
                ScannerDestination.FINDINGS -> FindingsDetailScreen(
                    state = findings, severityFilter = findingSeverity,
                    onSeverityChange = { findingSeverity = it },
                    listState = findingsListState, onBack = { detail = null },
                    onFindingClick = { selectedFindingId = it },
                )
                ScannerDestination.ACCESS_MANAGEMENT -> AccessDetailScreen(
                    state = access, onBack = { detail = null },
                    onOpenUsageSettings = onOpenUsageSettings,
                    onOpenMediaSettings = onOpenMediaSettings,
                )
                null -> Unit
            }
            return
        }
    }

    // ── Overview values derived from the same scan-session records the
    // detail screens read (no decorative numbers). ────────────────────
    val findingsCount = (findings as? ScannerSectionState.Content)?.value?.items?.size
    val appsCount = (apps as? ScannerSectionState.Content)?.value?.count
    val permissionsCount = (permissions as? ScannerSectionState.Content)?.value?.perApp?.size
    val storageContent = (storage as? ScannerSectionState.Content)?.value
    val internalVolume = storageContent?.volumes?.firstOrNull { it.locationKey == "internal" }
        ?: storageContent?.volumes?.firstOrNull()
    val freePercent = internalVolume?.let { volume ->
        val total = volume.totalBytes
        val available = volume.availableBytes
        if (total != null && available != null && total > 0) {
            ((available * 100) / total).toInt()
        } else null
    }
    fun countValue(count: Int?): String = count?.let { faNum(it) } ?: "—"
    // Apps holding at least one granted dangerous permission (real
    // per-app audit data) — drives the red dot on the apps card.
    val needsReviewCount = (apps as? ScannerSectionState.Content)?.value
        ?.permissionsByPackage?.values?.count { it.grantedDangerousCount > 0 }
    // RAM snapshot from the same scan record (null when not collected).
    val memory = (device as? ScannerSectionState.Content)?.value?.memory
    val ramTotalBytes = memory?.totalBytes
    val ramAvailableBytes = memory?.availableBytes
    val ramUsedPercent = if (ramTotalBytes != null && ramAvailableBytes != null && ramTotalBytes > 0) {
        (((ramTotalBytes - ramAvailableBytes) * 100) / ramTotalBytes).toInt().coerceIn(0, 100)
    } else null
    // Orb display state: the percent is always the real worker percent
    // while running; a finished previous scan (IDLE with content) is
    // shown complete. Phase text only rewords that real percent/state.
    val reduceMotion = rememberSystemReduceMotion()
    val orbPercent = when (scanProgress.state) {
        ScannerScanUiState.ENQUEUED,
        ScannerScanUiState.RUNNING,
        ScannerScanUiState.FAILED,
        ScannerScanUiState.CANCELLED -> progress
        ScannerScanUiState.SUCCEEDED -> 100
        ScannerScanUiState.IDLE -> if (overview is ScannerSectionState.Content) 100 else 0
    }
    val orbCompleted = !isScanning && orbPercent == 100 &&
        scanProgress.state != ScannerScanUiState.FAILED &&
        scanProgress.state != ScannerScanUiState.CANCELLED
    val orbPhaseText = when {
        scanProgress.state == ScannerScanUiState.FAILED -> "اسکن ناموفق بود"
        scanProgress.state == ScannerScanUiState.CANCELLED -> "اسکن لغو شد"
        isScanning && progress < 25 -> "در حال بررسی حافظه…"
        isScanning && progress < 50 -> "جست‌وجوی فایل‌های اضافه…"
        isScanning && progress < 80 -> "تحلیل برنامه‌ها…"
        isScanning -> "در حال تکمیل…"
        orbCompleted -> "اسکن انجام شد"
        else -> "برای شروع اسکن آماده است"
    }
    // Subtitle reflects the section's REAL state: a failed/denied
    // read must never masquerade as endlessly "loading".
    fun stateSubtitle(state: ScannerSectionState<*>, label: String): String = when (state) {
        is ScannerSectionState.Content -> label
        is ScannerSectionState.Empty -> "بدون اسکن"
        is ScannerSectionState.PermissionRequired -> "نیازمند دسترسی سیستم"
        is ScannerSectionState.Unsupported -> "در این دستگاه در دسترس نیست"
        is ScannerSectionState.ErrorState -> "خطا در خواندن داده‌های اسکن"
        ScannerSectionState.Loading -> "در حال بارگذاری"
    }

    AnimatedBackground(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            // ── Top bar (centered title, back at start) ─────────────────
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("اسکن", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                    Text("وضعیت حافظه، فایل‌ها و امنیت دستگاه", color = colors.muted, fontSize = 12.sp)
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

            // ── Hardware scan stage (dark framed card, 32dp corners) ──
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(300.dp)
                    .shadow(
                        elevation = 28.dp,
                        shape = RoundedCornerShape(32.dp),
                        ambientColor = Color(0xFF2DD4BF).copy(alpha = 0.20f),
                        spotColor = Color(0xFF2DD4BF).copy(alpha = 0.20f),
                    )
                    .clip(RoundedCornerShape(32.dp))
                    .background(Color(0xFF04100F)),
            ) {
                HardwareScanVisualizer(
                    progress = orbPercent / 100f,
                    phaseText = orbPhaseText,
                    isScanning = isScanning,
                    completed = orbCompleted,
                    reduceMotion = reduceMotion,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // ── Device tools ───────────────────────────────────────────
            Text(
                "ابزارهای دستگاه",
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Start,
            )

            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToolCard(
                    "پاکسازی‌کننده", countValue(findingsCount), stateSubtitle(findings, "یافته نیازمند بررسی"),
                    Icons.Default.Security, Color(0xFF2DD4BF), Modifier.weight(1f).fillMaxHeight(),
                    onClick = { detail = ScannerDestination.FINDINGS }
                )
                ToolCard(
                    "فایل‌های بلااستفاده", countValue(storageContent?.discoveredFiles?.size),
                    stateSubtitle(storage, "فایل بررسی‌شده"),
                    Icons.Default.Folder, Color(0xFF8B7CF6), Modifier.weight(1f).fillMaxHeight(),
                    onClick = { detail = ScannerDestination.FILES }
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToolCard(
                    "مدیریت برنامه‌ها", countValue(appsCount),
                    needsReviewCount?.let { "${faNum(it)} مورد نیازمند بررسی" }
                        ?: stateSubtitle(apps, "برنامه قابل مشاهده"),
                    Icons.Default.Apps, Color(0xFFFB923C), Modifier.weight(1f).fillMaxHeight(),
                    showDot = (needsReviewCount ?: 0) > 0,
                    onClick = { detail = ScannerDestination.APPS }
                )
                ToolCard(
                    "فضای ذخیره‌سازی",
                    freePercent?.let { "${faNum(it)}٪" } ?: "—",
                    if (freePercent != null) "${faBytes(internalVolume?.availableBytes)} آزاد"
                    else stateSubtitle(storage, "فضای آزاد در دسترس نیست"),
                    Icons.Default.Storage, colors.gold, Modifier.weight(1f).fillMaxHeight(),
                    onClick = { detail = ScannerDestination.STORAGE }
                )
            }

            // ── RAM wide card (real memory snapshot) ───────────────────
            Spacer(Modifier.height(12.dp))
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                cornerRadius = 22.dp,
                glowColor = Color(0xFF60A5FA),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Color(0xFF60A5FA), size = 40.dp, cornerRadius = 12.dp) {
                            Icon(Icons.Default.Memory, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("حافظه RAM", color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                if (ramTotalBytes != null && ramAvailableBytes != null) {
                                    "${faBytes(ramAvailableBytes)} آزاد از ${faBytes(ramTotalBytes)}"
                                } else {
                                    stateSubtitle(device, "حافظه در دسترس نیست")
                                },
                                color = colors.muted, fontSize = 11.sp,
                            )
                        }
                        Text(
                            ramUsedPercent?.let { "${faNum(it)}٪ پر" } ?: "—",
                            color = Color(0xFF60A5FA), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        Modifier.fillMaxWidth().height(8.dp).clip(HamsafarShape.full)
                            .background(colors.card),
                    ) {
                        val fraction = (ramUsedPercent?.toFloat() ?: 0f) / 100f
                        if (fraction > 0f) {
                            Box(
                                Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp)
                                    .clip(HamsafarShape.full)
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color(0xFF60A5FA), Color(0xFF8B7CF6))
                                        )
                                    ),
                            )
                        }
                    }
                }
            }

            // ── Scan button (purple→pink gradient, 3.4s light spark) ───
            Spacer(Modifier.height(18.dp))
            ScanStartButton(
                text = if (isScanning) "لغو اسکن" else "شروع اسکن",
                reduceMotion = reduceMotion,
                onClick = {
                    if (isScanning) {
                        onCancelScan()
                    } else {
                        onRunScan(ScanReportType.HYGIENE)
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            // ── Scan details entry points (all state-backed) ───────────
            when (scanProgress.state) {
                ScannerScanUiState.FAILED -> Text(
                    "اسکن انجام نشد. دوباره تلاش کنید.",
                    color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                ScannerScanUiState.CANCELLED -> Text(
                    "اسکن لغو شد.",
                    color = colors.muted, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                else -> Unit
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "جزئیات اسکن",
                color = colors.ink,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Start,
            )
            DetailRow(
                title = "دستگاه و حافظه",
                subtitle = stateSubtitle(
                    device,
                    if ((device as? ScannerSectionState.Content)?.value?.device?.model != null) {
                        "مشخصات و RAM آخرین اسکن"
                    } else {
                        "حافظه آخرین اسکن"
                    },
                ),
                icon = Icons.Default.Memory,
                color = Color(0xFF38BDF8),
                onClick = { detail = ScannerDestination.DEVICE },
            )
            DetailRow(
                title = "مجوزهای برنامه‌ها",
                subtitle = stateSubtitle(permissions, "برنامه بررسی‌شده از نظر مجوز"),
                icon = Icons.Default.Security,
                color = Color(0xFF8B7CF6),
                onClick = { detail = ScannerDestination.PERMISSIONS },
            )
            DetailRow(
                title = "مدیریت دسترسی‌ها",
                subtitle = "دسترسی آمار استفاده و دسترسی رسانه",
                icon = Icons.Default.CheckCircle,
                color = Color(0xFF2DD4BF),
                onClick = { detail = ScannerDestination.ACCESS_MANAGEMENT },
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

// ─── Tool card ────────────────────────────────────────────────────────────────

@Composable
private fun ToolCard(
    title: String,
    value: String,
    subtitle: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    modifier: Modifier,
    showDot: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalAppColors.current
    // Height is intrinsic (the parent Row uses IntrinsicSize.Max +
    // fillMaxHeight): the card grows with its wrapped title/subtitle
    // instead of clipping them at a fixed height.
    GlassCard(
        modifier = modifier.clickable { onClick?.invoke() },
        cornerRadius = 22.dp,
        glowColor = color,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                IconTile(color, size = 40.dp, cornerRadius = 12.dp) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                if (showDot) {
                    Box(
                        Modifier.align(Alignment.TopEnd).size(9.dp)
                            .clip(HamsafarShape.full).background(Color(0xFFFB7185)),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                title, color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle, color = colors.muted, fontSize = 12.sp,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ─── Start-scan button (gradient + periodic light spark) ─────────────────────

@Composable
private fun ScanStartButton(
    text: String,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "scanStartSpark")
    val spark by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(3400, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "spark",
    )
    Box(
        modifier = modifier.height(52.dp).clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))
                )
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (!reduceMotion) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val sx = -size.width * 0.25f + spark * size.width * 1.5f
                withTransform({ rotate(-18f, center) }) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.28f),
                                Color.Transparent,
                            ),
                            startX = sx - size.width * 0.12f,
                            endX = sx + size.width * 0.12f,
                        ),
                        topLeft = Offset(sx - size.width * 0.12f, -size.height * 0.25f),
                        size = androidx.compose.ui.geometry.Size(
                            size.width * 0.24f,
                            size.height * 1.5f,
                        ),
                    )
                }
            }
        }
        Text(
            text,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
        )
    }
}

// ─── Detail entry row ─────────────────────────────────────────────────────────

@Composable
private fun DetailRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable(onClick = onClick),
        cornerRadius = 18.dp,
        glowColor = color,
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(color, size = 40.dp, cornerRadius = 12.dp) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = colors.muted, fontSize = 12.sp)
            }
        }
    }
}
