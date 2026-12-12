package app.hamsafar.android.feature.scanner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Scanner Compose UI (Phase 7 completion, B.12): Overview, Device,
 * Apps, Permissions, Storage, Findings and Access Management.
 *
 * Hosted by the existing `:app` TopLevelNavigator route mechanism
 * (the deferred NavHost in MainActivity); section switching inside
 * this screen is local UI state, not a parallel navigation system.
 *
 * No overall security score is shown and no screen claims the device
 * is secure. There are deliberately NO delete-file or uninstall
 * actions (destructive remediation stays unimplemented — those
 * flows require the ScannerActionRequest policy gate, §B.11).
 */
enum class ScannerSection(val title: String) {
    OVERVIEW("Overview"),
    DEVICE("Device"),
    APPS("Apps"),
    PERMISSIONS("Permissions"),
    STORAGE("Storage"),
    FINDINGS("Findings"),
    ACCESS("Access Management"),
}

@Composable
fun ScannerScreen(
    overview: ScannerSectionState<OverviewUi>,
    device: ScannerSectionState<DeviceUi>,
    apps: ScannerSectionState<AppsUi>,
    permissions: ScannerSectionState<PermissionsUi>,
    storage: ScannerSectionState<StorageUi>,
    findings: ScannerSectionState<FindingsUi>,
    access: ScannerSectionState<AccessUi>,
    onRunScan: (ScanReportType) -> Unit = {},
    onCancelScan: () -> Unit = {},
    onOpenUsageSettings: (() -> Unit)? = null,
    onOpenMediaSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val openUsageSettings = onOpenUsageSettings ?: {
        openSettingsIntent(
            context, Intent("android.settings.USAGE_ACCESS_SETTINGS")
        )
    }
    val openMediaSettings = onOpenMediaSettings ?: {
        openSettingsIntent(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.packageName, null)),
        )
    }

    var selected by remember { mutableStateOf(ScannerSection.OVERVIEW) }
    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text("Scanner")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ScannerSection.entries.forEach { section ->
                if (section == selected) {
                    Text(
                        text = section.title,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                } else {
                    Button(onClick = { selected = section }) { Text(section.title) }
                }
            }
        }
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            when (selected) {
                ScannerSection.OVERVIEW -> Column {
                    SectionView(overview) { ui -> OverviewContent(ui) }
                    ScanControls(overview, onRunScan, onCancelScan)
                }
                ScannerSection.DEVICE -> SectionView(device) { ui -> DeviceContent(ui) }
                ScannerSection.APPS -> SectionView(apps) { ui -> AppsContent(ui) }
                ScannerSection.PERMISSIONS -> SectionView(permissions) { ui ->
                    PermissionsContent(ui)
                }
                ScannerSection.STORAGE -> SectionView(storage, openMediaSettings) { ui ->
                    StorageContent(ui)
                }
                ScannerSection.FINDINGS -> SectionView(findings) { ui -> FindingsContent(ui) }
                ScannerSection.ACCESS -> SectionView(access) { ui ->
                    AccessContent(ui, openUsageSettings, openMediaSettings)
                }
            }
        }
    }
}

private fun openSettingsIntent(context: android.content.Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
private fun <T> SectionView(
    state: ScannerSectionState<T>,
    onOpenSettings: () -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    when (state) {
        ScannerSectionState.Loading -> Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
            Text("Loading…", modifier = Modifier.padding(start = 8.dp))
        }
        is ScannerSectionState.Empty -> Text(state.message)
        is ScannerSectionState.PermissionRequired -> Column {
            Text(state.message)
            Button(onClick = onOpenSettings) { Text("Open settings") }
        }
        is ScannerSectionState.Unsupported -> Text(state.message)
        is ScannerSectionState.ErrorState -> Text("Something went wrong: ${state.message}")
        is ScannerSectionState.Content -> {
            if (state.limitations.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(
                        "Partial results — some areas were unavailable: " +
                            state.limitations.joinToString("; "),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            content(state.value)
        }
    }
}

@Composable
private fun OverviewContent(ui: OverviewUi) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Status: ${ui.status.wire}")
        Text("Report type: ${ui.reportType.wire}")
        Text("Findings: ${ui.findingsTotal}")
        ui.findingsBySeverity.forEach { (severity, count) ->
            Text("$severity: $count")
        }
        if (ui.jobs.isNotEmpty()) {
            Text("Jobs:")
            ui.jobs.forEach { job ->
                val progress = job.progressPercent?.let { " ($it%)" }.orEmpty()
                Text("${job.kind.wire} — ${job.status.wire}$progress")
            }
        }
        ui.coverages.forEach { coverage ->
            Text("Coverage ${coverage.area}: ${coverage.status.wire}")
        }
        Text("Pending sync operations: ${ui.pendingSyncCount}")
        Text(
            if (ui.hasDeviceIdentity) {
                "Results sync to your account when online."
            } else {
                "No device identity yet — results are stored on this device only and will sync after registration."
            }
        )
    }
}

/**
 * Scan start/cancel controls at screen level (not inside the Content
 * state): they must be reachable in EVERY overview state — above all
 * the Empty first-run state ("No scan yet"), where no OverviewContent
 * exists to host them. Cancel is shown only while a Content overview
 * reports a RUNNING session. Both actions delegate to the existing
 * enqueue/cancel flows wired by the host (WorkManager).
 */
@Composable
private fun ScanControls(
    overview: ScannerSectionState<OverviewUi>,
    onRunScan: (ScanReportType) -> Unit,
    onCancelScan: () -> Unit,
) {
    if (overview is ScannerSectionState.Loading) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onRunScan(ScanReportType.INVENTORY) }) { Text("Run inventory scan") }
            Button(onClick = { onRunScan(ScanReportType.PERMISSIONS) }) { Text("Run permissions scan") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onRunScan(ScanReportType.STORAGE) }) { Text("Run storage scan") }
            Button(onClick = { onRunScan(ScanReportType.HYGIENE) }) { Text("Run hygiene scan") }
        }
        val isRunning = (overview as? ScannerSectionState.Content)?.value?.status == ScanStatus.RUNNING
        if (isRunning) {
            Button(onClick = onCancelScan) { Text("Cancel running scan") }
        }
    }
}

@Composable
private fun DeviceContent(ui: DeviceUi) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ui.device?.let { device ->
            Text("Model: ${device.model ?: "unknown"}")
            Text("Manufacturer: ${device.manufacturer ?: "unknown"}")
            Text("Android: ${device.androidVersion ?: "unknown"}")
            Text("API level: ${device.apiLevel?.toString() ?: "unknown"}")
            Text("Security patch: ${device.patchLevel ?: "unknown"}")
        } ?: Text("Device details were not collected.")
        ui.memory?.let { memory ->
            Text("Total memory: ${formatBytes(memory.totalBytes)}")
            Text("Available memory: ${formatBytes(memory.availableBytes)}")
            Text("Low-memory condition: ${memory.lowMemory?.toString() ?: "unknown"}")
        }
    }
}

@Composable
private fun AppsContent(ui: AppsUi) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Visible apps: ${ui.count}")
        ui.note?.let { Text(it) }
        ui.apps.forEach { app ->
            Text("${app.label ?: app.packageName} (${app.versionName ?: "version unknown"})")
        }
    }
}

@Composable
private fun PermissionsContent(ui: PermissionsUi) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ui.maxDangerousGranted?.let {
            Text("Highest granted dangerous permissions in one visible app: $it")
        }
        if (ui.states.isEmpty()) {
            Text("No permission states recorded.")
        }
        ui.states.forEach { state ->
            val reason = state.reason?.let { " ($it)" }.orEmpty()
            Text("${state.area}: ${state.state}$reason")
        }
    }
}

@Composable
private fun StorageContent(ui: StorageUi) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ui.volumes.forEach { volume ->
            val total = volume.totalBytes
            val available = volume.availableBytes
            Text("${volume.locationKey}: ${formatBytes(available)} free of ${formatBytes(total)}")
            if (total != null && total > 0 && available != null) {
                LinearProgressIndicator(
                    progress = { (available.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Text("Large files found (shared media scope): ${ui.largeFileCount}")
        Text("Old files found (shared media scope): ${ui.oldFileCount}")
    }
}

@Composable
private fun FindingsContent(ui: FindingsUi) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ui.items.isEmpty()) {
            Text("No findings were recorded in the last scan.")
        }
        ui.items.forEach { finding ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("${finding.severity.wire} · ${finding.category} · ${finding.title}")
                    finding.description?.let { Text(it) }
                    finding.evidence?.let { Text("Evidence: $it") }
                    finding.confidence?.let { Text("Confidence: $it") }
                    finding.recommendation?.get("action")?.let {
                        Text("Suggested next step: $it")
                    }
                    Text("Status: ${finding.status}")
                }
            }
        }
    }
}

@Composable
private fun AccessContent(
    ui: AccessUi,
    onOpenUsageSettings: () -> Unit,
    onOpenMediaSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AccessRow(
            title = "Usage access",
            state = ui.usageState,
            explanation = "Used only when you request usage statistics. Hamsafar never reads usage history without it.",
            onOpenSettings = onOpenUsageSettings,
        )
        AccessRow(
            title = "Media files (shared storage scope)",
            state = ui.mediaState,
            explanation = "Used to find large or old files in shared media. File names and paths stay on this device.",
            onOpenSettings = onOpenMediaSettings,
        )
    }
}

@Composable
private fun AccessRow(
    title: String,
    state: ScannerPermissionState?,
    explanation: String,
    onOpenSettings: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title)
            Text(explanation)
            Text("Status: ${state?.state ?: "not checked yet — run any scan first"}")
            state?.reason?.let { Text("Detail: $it") }
            if (state?.state == "permission_required" || state == null) {
                Button(onClick = onOpenSettings) { Text("Open settings") }
            }
        }
    }
}

private fun formatBytes(bytes: Long?): String {
    if (bytes == null) return "unknown"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit += 1
    }
    return if (unit == 0) "$bytes B" else "%.1f %s".format(value, units[unit])
}
