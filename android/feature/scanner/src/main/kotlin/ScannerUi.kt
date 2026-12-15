package app.hamsafar.android.feature.scanner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Assignment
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
                    Text("اسکن", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 22.sp)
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

            // ── Scan orb inside a dark device screen ───────────────────
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(330.dp).clip(HamsafarShape.xxl)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF0B1440), Color(0xFF1B2C78)))
                    ),
            ) {
                ScanOrbStage(
                    progress   = progress.toFloat() / 100f,
                    isScanning = isScanning,
                    modifier   = Modifier.fillMaxSize().padding(12.dp),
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToolCard(
                    "بررسی امنیتی", countValue(findingsCount), stateSubtitle(findings, "یافته ثبت‌شده"),
                    Icons.Default.Security, Color(0xFF2DD4BF), Modifier.weight(1f),
                    onClick = { detail = ScannerDestination.FINDINGS }
                )
                ToolCard(
                    "فایل‌های بلااستفاده", countValue(storageContent?.discoveredFiles?.size),
                    stateSubtitle(storage, "قابل بررسی در اسکن"),
                    Icons.Default.Folder, Color(0xFF8B7CF6), Modifier.weight(1f),
                    onClick = { detail = ScannerDestination.FILES }
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToolCard(
                    "مدیریت برنامه‌ها", countValue(appsCount),
                    stateSubtitle(apps, "برنامه قابل مشاهده"),
                    Icons.Default.Apps, Color(0xFFFB923C), Modifier.weight(1f), showDot = true,
                    onClick = { detail = ScannerDestination.APPS }
                )
                ToolCard(
                    "فضای ذخیره‌سازی",
                    freePercent?.let { "${faNum(it)}٪" } ?: "—",
                    if (freePercent != null) "${faBytes(internalVolume?.availableBytes)} آزاد"
                    else stateSubtitle(storage, "فضای آزاد در دسترس نیست"),
                    Icons.Default.Storage, colors.gold, Modifier.weight(1f),
                    onClick = { detail = ScannerDestination.STORAGE }
                )
            }

            // ── Thin progress bar ──────────────────────────────────────
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.weight(1f).height(6.dp).clip(HamsafarShape.full)
                        .background(colors.card),
                ) {
                    Box(
                        Modifier.fillMaxWidth((progress.toFloat() / 100f).coerceIn(0f, 1f))
                            .height(6.dp).clip(HamsafarShape.full)
                            .background(Brush.horizontalGradient(listOf(colors.accent1, colors.accent2))),
                    )
                }
                Text("${progress}٪ پر", color = colors.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            // ── Scan button ────────────────────────────────────────────
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                GradientButton(
                    onClick = {
                        if (isScanning) {
                            onCancelScan()
                        } else {
                            onRunScan(ScanReportType.HYGIENE)
                        }
                    },
                    height = 54.dp,
                ) {
                    Text(
                        if (isScanning) "لغو اسکن" else "شروع اسکن",
                        color = colors.buttonText,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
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
                title = "یافته‌های امنیتی",
                subtitle = stateSubtitle(findings, "یافته ثبت‌شده در اسکن"),
                icon = Icons.Default.Assignment,
                color = Color(0xFFF2C94C),
                onClick = { detail = ScannerDestination.FINDINGS },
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
    GlassCard(
        modifier = modifier.height(132.dp).clickable { onClick?.invoke() },
        cornerRadius = 22.dp,
        glowColor = color,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
            Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(title, color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, color = colors.muted, fontSize = 11.sp)
            }
        }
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

// ─── Animated Scan Orb ────────────────────────────────────────────────────────

/**
 * Full 3D-looking scan orb (Section 5.5 / ScanOrbStage).
 * Implements: rotating grid, progress arc, orbiting rings, blinking stars,
 * floating molecules, L-corner brackets, pulsing core.
 */
@Composable
fun ScanOrbStage(
    progress: Float = 0f,
    isScanning: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "orb")

    // Rotation: Y axis (16s full turn)
    val rotY by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart), label = "rotY")
    // Orbit ring 1 (14s)
    val orbit1 by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart), label = "o1")
    // Orbit ring 2 (18s, reverse)
    val orbit2 by transition.animateFloat(360f, 0f, infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart), label = "o2")
    // Scan line (3.6s)
    val scanLine by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart), label = "sl")
    // Core pulse
    val corePulse by transition.animateFloat(0.78f, 1f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "cp")
    // Bracket pulse
    val bracketPulse by transition.animateFloat(0.92f, 1f, infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bp")
    // HUD ring rotation
    val hudRot by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(40000, easing = LinearEasing), RepeatMode.Restart), label = "hud")
    // HUD arc reverse
    val hudArc by transition.animateFloat(360f, 0f, infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart), label = "harc")

    // Progress stage text
    val stageText = when {
        progress < 0.25f -> "در حال بررسی حافظه…"
        progress < 0.5f  -> "جست‌وجوی فایل‌های اضافه…"
        progress < 0.8f  -> "تحلیل برنامه‌ها…"
        progress < 1f    -> "در حال تکمیل…"
        else             -> "اسکن انجام شد"
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier.fillMaxSize().drawWithCache {
                onDrawBehind {
                    drawOrbScene(
                        rotY         = rotY,
                        orbit1       = orbit1,
                        orbit2       = orbit2,
                        scanLine     = scanLine,
                        corePulse    = corePulse,
                        bracketPulse = bracketPulse,
                        hudRot       = hudRot,
                        hudArc       = hudArc,
                        progress     = progress,
                        isScanning   = isScanning,
                    )
                }
            }
        ) {}

        // Percent text below orb
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) {
            Text(
                "${(progress * 100).toInt()}٪",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            AnimatedContent(
                targetState = stageText,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
                label = "stage",
            ) { txt ->
                Text(txt, color = Color(0xFFB8C6FF), fontSize = 13.sp)
            }
        }
    }
}

// ─── DrawScope helper ─────────────────────────────────────────────────────────

private fun DrawScope.drawOrbScene(
    rotY: Float, orbit1: Float, orbit2: Float, scanLine: Float,
    corePulse: Float, bracketPulse: Float, hudRot: Float, hudArc: Float,
    progress: Float, isScanning: Boolean,
) {
    val cx = size.width / 2
    val cy = size.height / 2
    val r  = size.width * 0.42f    // main radius

    // 1) Background: radial gradient
    drawCircle(
        brush  = Brush.radialGradient(
            listOf(Color(0xFF1E2FA8), Color(0xFF0C1450), Color(0xFF050818)),
            center = Offset(cx, cy), radius = r * 1.1f,
        ),
        center = Offset(cx, cy), radius = r * 1.1f,
    )
    drawCircle(Color(0xFF8296FF).copy(0.4f), radius = r * 1.1f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))

    // 2) 40 blinking stars (using fixed positions)
    for (i in 0 until 40) {
        val a = i * 137.5f * PI.toFloat() / 180f   // golden angle
        val sr = r * 0.9f * (0.3f + (i % 7) * 0.1f)
        val sx = cx + sr * cos(a)
        val sy = cy + sr * sin(a)
        val blinkAlpha = if ((i + (System.currentTimeMillis() / 3200).toInt()) % 5 == 0) 0.3f else 0.7f
        drawCircle(Color.White.copy(blinkAlpha), radius = 1.dp.toPx(), center = Offset(sx, sy))
    }

    // 3) L-bracket corners
    val bA   = bracketPulse
    val bLen = 16.dp.toPx()
    val bOff = r * 1.05f
    for (q in 0..3) {
        val bx = cx + (if (q < 2) bOff else -bOff)
        val by = cy + (if (q % 2 == 0) bOff else -bOff)
        val sx = if (q < 2) -bLen else bLen
        val sy = if (q % 2 == 0) -bLen else bLen
        drawLine(Color(0xFF7AA2FF).copy(bA), Offset(bx, by), Offset(bx + sx, by), 3.dp.toPx(), StrokeCap.Round)
        drawLine(Color(0xFF7AA2FF).copy(bA), Offset(bx, by), Offset(bx, by + sy), 3.dp.toPx(), StrokeCap.Round)
    }

    // 4) HUD ring
    drawCircle(Color(0xFF8296FF).copy(0.3f), center = Offset(cx, cy), radius = r * 0.9f, style = Stroke(1.dp.toPx()))

    // 5) Progress arc
    if (progress > 0f) {
        drawArc(
            brush       = Brush.sweepGradient(listOf(Color(0xFF5B8CFF), Color(0xFFC07CFF)), center = Offset(cx, cy)),
            startAngle  = -90f,
            sweepAngle  = progress * 360f,
            useCenter   = false,
            topLeft     = Offset(cx - r * 0.9f, cy - r * 0.9f),
            size        = Size(r * 1.8f, r * 1.8f),
            style       = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    // 6) Back orbit ring (blue)
    drawOval(
        brush   = Brush.sweepGradient(listOf(Color(0xFF7CC4FF).copy(0.6f), Color.Transparent, Color(0xFF7CC4FF).copy(0.6f)), center = Offset(cx, cy)),
        topLeft = Offset(cx - r * 1.0f, cy - r * 0.3f),
        size    = Size(r * 2.0f, r * 0.6f),
        style   = Stroke(2.dp.toPx()),
    )

    // 7) Sphere
    drawCircle(
        brush  = Brush.radialGradient(
            listOf(Color(0xFFB0D4FF).copy(0.9f), Color(0xFF2855B6), Color(0xFF141E8C)),
            center = Offset(cx - r * 0.15f, cy - r * 0.2f),
            radius = r * 0.56f,
        ),
        center = Offset(cx, cy),
        radius = r * 0.5f,
    )

    // 8) Grid nodes (14 nodes on sphere surface)
    val nodePositions = buildNodePositions(rotY, r * 0.5f, cx, cy)
    nodePositions.sortedBy { it.third }.forEach { (nx, ny, nz) ->
        val nAlpha = if (nz > 0) 1f else 0.35f
        val nSize  = (9f + 4f * nAlpha).dp.toPx()
        drawCircle(
            brush  = Brush.radialGradient(
                listOf(Color(0xFF7CC4FF).copy(nAlpha), Color(0xFFB58CFF).copy(nAlpha), Color.Transparent),
                center = Offset(nx, ny), radius = nSize,
            ),
            center = Offset(nx, ny),
            radius = nSize,
        )
    }

    // 9) Core
    drawCircle(
        brush  = Brush.radialGradient(listOf(Color.White, Color(0xFFFFC2FF), Color(0xFF9A66FF)), center = Offset(cx, cy), radius = 23.dp.toPx()),
        center = Offset(cx, cy),
        radius = 23.dp.toPx() * (0.7f + progress * 0.006f),
        alpha  = corePulse,
    )

    // 10) Front orbits
    drawOval(
        brush   = Brush.sweepGradient(listOf(Color(0xFF38BDF8).copy(0.7f), Color.Transparent, Color(0xFF38BDF8).copy(0.7f)), center = Offset(cx, cy)),
        topLeft = Offset(cx - r * 0.98f, cy - r * 0.4f),
        size    = Size(r * 1.96f, r * 0.8f),
        style   = Stroke(2.5.dp.toPx()),
    )
    drawOval(
        brush   = Brush.sweepGradient(listOf(Color(0xFFA855F7).copy(0.7f), Color.Transparent, Color(0xFFA855F7).copy(0.7f)), center = Offset(cx, cy)),
        topLeft = Offset(cx - r * 0.86f, cy - r * 0.52f),
        size    = Size(r * 1.72f, r * 1.04f),
        style   = Stroke(2.dp.toPx()),
    )

    // 11) Scan line
    if (isScanning) {
        val slY = cy - r + scanLine * r * 2
        drawRect(
            brush   = Brush.verticalGradient(
                listOf(Color.Transparent, Color(0xFF4FC3F7).copy(0.26f), Color(0xFF4FC3F7).copy(0.4f)),
                startY = slY - 30.dp.toPx(),
                endY   = slY,
            ),
            topLeft = Offset(cx - r * 0.5f, slY - 30.dp.toPx()),
            size    = Size(r, 30.dp.toPx()),
        )
    }
}

/** Build 14 node positions on a rotating sphere. */
private fun buildNodePositions(rotYDeg: Float, r: Float, cx: Float, cy: Float): List<Triple<Float, Float, Float>> {
    val rotY = rotYDeg * PI.toFloat() / 180f
    val kX   = 10 * PI.toFloat() / 180f   // tilt X
    val nodes = mutableListOf<Triple<Float, Float, Float>>()

    // Equator (6)
    for (i in 0..5) {
        val lon = (i * 60f + rotYDeg) * PI.toFloat() / 180f
        val x3  = r * cos(lon)
        val y3  = 0f
        val z3  = r * sin(lon)
        nodes.add(project(x3, y3, z3, kX, cx, cy))
    }
    // North (3)
    for (i in 0..2) {
        val lon = (i * 120f + rotYDeg) * PI.toFloat() / 180f
        val lat = 30f * PI.toFloat() / 180f
        val x3  = r * cos(lat) * cos(lon)
        val y3  = -r * sin(lat)
        val z3  = r * cos(lat) * sin(lon)
        nodes.add(project(x3, y3, z3, kX, cx, cy))
    }
    // South (3)
    for (i in 0..2) {
        val lon = (i * 120f + 60f + rotYDeg) * PI.toFloat() / 180f
        val lat = 30f * PI.toFloat() / 180f
        val x3  = r * cos(lat) * cos(lon)
        val y3  = r * sin(lat)
        val z3  = r * cos(lat) * sin(lon)
        nodes.add(project(x3, y3, z3, kX, cx, cy))
    }
    // Poles (2)
    nodes.add(project(0f, -r, 0f, kX, cx, cy))
    nodes.add(project(0f,  r, 0f, kX, cx, cy))

    return nodes
}

private fun project(x: Float, y: Float, z: Float, kX: Float, cx: Float, cy: Float): Triple<Float, Float, Float> {
    // Rotate around X axis by kX
    val y2 = y * cos(kX) - z * sin(kX)
    val z2 = y * sin(kX) + z * cos(kX)
    // Simple perspective
    val fov  = 500f
    val pz   = fov / (fov + z2)
    return Triple(cx + x * pz, cy + y2 * pz, z2)
}
