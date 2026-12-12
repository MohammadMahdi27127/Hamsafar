package app.hamsafar.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import app.hamsafar.android.feature.scanner.AccessUi
import app.hamsafar.android.feature.scanner.AppsUi
import app.hamsafar.android.feature.scanner.DeviceUi
import app.hamsafar.android.feature.scanner.FindingsUi
import app.hamsafar.android.feature.scanner.OverviewUi
import app.hamsafar.android.feature.scanner.PermissionsUi
import app.hamsafar.android.feature.scanner.ScanReportType
import app.hamsafar.android.feature.scanner.ScannerScheduler
import app.hamsafar.android.feature.scanner.ScannerScreen
import app.hamsafar.android.feature.scanner.ScannerSectionState
import app.hamsafar.android.feature.scanner.StorageUi
import java.util.UUID
import kotlinx.coroutines.delay

/**
 * Single-activity host (:app composition root consumer).
 *
 * Phase 7 final integration: route state is owned by
 * [StatefulTopLevelNavigator] (existing boundary, no navigation
 * library). The Scanner destination hosts the feature's
 * `ScannerScreen` (all seven B.12 sections) fed by the
 * Room-backed [app.hamsafar.android.feature.scanner.ScannerController];
 * "run scan" enqueues real WorkManager work bound to the current
 * account key, and section states refresh while the screen is
 * visible as background jobs progress.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as HamsafarApplication).container
        setContent {
            MaterialTheme {
                HamsafarAppHost(container)
            }
        }
    }
}

@Composable
private fun HamsafarAppHost(container: DefaultHamsafarAppContainer) {
    val navigator = remember { StatefulTopLevelNavigator() }
    when (navigator.currentRoute) {
        AppRoutes.SCANNER -> ScannerRouteHost(
            container = container,
            onBack = { navigator.popBackStack() },
        )
        else -> Column(modifier = Modifier.padding(16.dp)) {
            Text("Hamsafar")
            Button(
                onClick = { navigator.navigateTo(AppRoutes.SCANNER) },
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Text("Scanner")
            }
        }
    }
}

@Composable
private fun ScannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val controller = container.scannerController
    var refreshKey by remember { mutableIntStateOf(0) }
    var lastSessionId by remember { mutableStateOf<String?>(null) }

    // Reflect background WorkManager progress while the screen is open.
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            refreshKey++
        }
    }

    val overview by produceState<ScannerSectionState<OverviewUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.overview() }
    val device by produceState<ScannerSectionState<DeviceUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.device() }
    val apps by produceState<ScannerSectionState<AppsUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.apps() }
    val permissions by produceState<ScannerSectionState<PermissionsUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.permissions() }
    val storage by produceState<ScannerSectionState<StorageUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.storage() }
    val findings by produceState<ScannerSectionState<FindingsUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.findings() }
    val access by produceState<ScannerSectionState<AccessUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.access() }

    Column {
        Button(onClick = onBack, modifier = Modifier.padding(8.dp)) {
            Text("Back")
        }
        ScannerScreen(
            overview = overview,
            device = device,
            apps = apps,
            permissions = permissions,
            storage = storage,
            findings = findings,
            access = access,
            onRunScan = { reportType: ScanReportType ->
                val sessionId = UUID.randomUUID().toString()
                lastSessionId = sessionId
                ScannerScheduler.enqueueScan(
                    context = context,
                    ownerKey = container.scannerOwnerKey,
                    sessionId = sessionId,
                    reportType = reportType,
                )
                refreshKey++
            },
            onCancelScan = {
                lastSessionId?.let { sessionId ->
                    WorkManager.getInstance(context.applicationContext)
                        .cancelUniqueWork("scanner-scan-$sessionId")
                }
                refreshKey++
            },
        )
    }
}
