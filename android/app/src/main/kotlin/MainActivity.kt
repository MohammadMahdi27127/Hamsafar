package app.hamsafar.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import app.hamsafar.android.google.ConnectedAccountsScreen
import app.hamsafar.android.google.GmailScreen
import app.hamsafar.android.google.OAuthCallbackEvent
import app.hamsafar.android.google.OAuthCallbackParser
import kotlinx.coroutines.cancel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarDrawerSheet
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.HamsafarAppTheme
import app.hamsafar.android.core.designsystem.HamsafarTheme
import app.hamsafar.android.core.designsystem.HamsafarThemeManager
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.feature.addtask.AddTaskScreen
import app.hamsafar.android.feature.addtask.TaskPriority as AddTaskPriority
import app.hamsafar.android.feature.chat.ChatScreen
import app.hamsafar.android.feature.chat.ChatWorkspaceMode
import app.hamsafar.android.feature.chat.ConversationHistoryScreen
import app.hamsafar.android.feature.chat.ConversationType
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.mytasks.MyTasksScreen
import app.hamsafar.android.feature.calendar.CalendarConversions
import app.hamsafar.android.feature.calendar.CalendarSystemId
import app.hamsafar.android.feature.calendar.SmartCalendarScreen
import app.hamsafar.android.feature.mytasks.TaskItem
import app.hamsafar.android.feature.mytasks.TaskPriority as MyTasksPriority
import app.hamsafar.android.feature.mytasks.TaskStatus as MyTasksStatus
import app.hamsafar.android.feature.calendar.GoogleCalendarScreen
import app.hamsafar.android.feature.planner.PlannerScreen
import app.hamsafar.android.feature.planner.PlannerScreenState
import app.hamsafar.android.feature.planner.PlannerTask
import app.hamsafar.android.feature.planner.TaskListUiState
import app.hamsafar.android.feature.planner.TaskStatus as PlannerTaskStatus
import app.hamsafar.android.feature.scanner.AccessUi
import app.hamsafar.android.feature.scanner.AppsUi
import app.hamsafar.android.feature.scanner.DeviceUi
import app.hamsafar.android.feature.scanner.FindingsUi
import app.hamsafar.android.feature.scanner.OverviewUi
import app.hamsafar.android.feature.scanner.PermissionsUi
import app.hamsafar.android.feature.scanner.ScanReportType
import app.hamsafar.android.feature.scanner.ScannerScanProgress
import app.hamsafar.android.feature.scanner.ScannerScanUiState
import app.hamsafar.android.feature.scanner.ScannerScheduler
import app.hamsafar.android.feature.scanner.ScannerScreen
import app.hamsafar.android.feature.scanner.ScannerSectionState
import app.hamsafar.android.feature.scanner.StorageUi
import app.hamsafar.android.feature.settings.SettingsScreen
import app.hamsafar.android.feature.search.SearchController
import app.hamsafar.android.feature.search.SearchRepository
import app.hamsafar.android.feature.search.SearchScreen
import app.hamsafar.android.feature.sms.SmsDashboardScreen
import app.hamsafar.android.feature.sms.SmsRuleDetailsScreen
import app.hamsafar.android.feature.voice.VoiceCompanionController
import app.hamsafar.android.feature.voice.VoiceCompanionPreferences
import app.hamsafar.android.feature.voice.VoiceCompanionScreen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var themeManager: HamsafarThemeManager
    private val pendingOAuthCallback =
        kotlinx.coroutines.flow.MutableStateFlow<OAuthCallbackEvent?>(null)
    private val authScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reminders.ensureChannel(this)
        handleIncomingOAuthIntent(intent)
        // Note: no runtime permission is requested here. On the very
        // first launch the user lands on FirstRunPermissionsScreen,
        // which explains and requests every permission the app needs
        // (media, microphone, notifications, Usage Access) up front.

        val prefs = getSharedPreferences("hamsafar_settings", MODE_PRIVATE)
        val savedName = prefs.getString("theme", null)
        val initial = HamsafarAppTheme.entries.firstOrNull { it.name == savedName }
            ?: HamsafarAppTheme.NIGHT_TEAL
        themeManager = HamsafarThemeManager(initial) { theme ->
            prefs.edit().putString("theme", theme.name).apply()
        }

        val container = (application as HamsafarApplication).container
        setContent {
            HamsafarTheme(themeManager = themeManager) {
                var firstRunDone by remember {
                    mutableStateOf(prefs.getBoolean("first_run_permissions_done", false))
                }
                var edgeSwipePage by remember {
                    mutableStateOf(prefs.getString("edge_swipe_page", AppRoutes.TASKS) ?: AppRoutes.TASKS)
                }

                // Observe session state to gate auth/main app routing.
                // OFFLINE_RETRYABLE keeps stored credentials intact and lets the
                // user stay inside the app instead of bouncing to OTP login on
                // temporary network outages or backend 5xx responses.
                val sessionState by remember {
                    container.sessionManager?.sessionState
                        ?: kotlinx.coroutines.flow.MutableStateFlow(app.hamsafar.android.core.network.SessionState.AUTHENTICATED)
                }.collectAsState()

                val oauthEvent by pendingOAuthCallback.collectAsState()
                val needsAuth = sessionState == app.hamsafar.android.core.network.SessionState.UNAUTHENTICATED
                val storageInitFailed = sessionState == app.hamsafar.android.core.network.SessionState.INITIALIZATION_FAILED
                val isOfflineRetryable = sessionState == app.hamsafar.android.core.network.SessionState.OFFLINE_RETRYABLE

                // Build AuthViewModel lazily; only needed when auth is required.
                val authViewModel = remember(container) {
                    val client = container.authApiClient
                    val session = container.sessionManager
                    if (client != null && session != null) {
                        app.hamsafar.android.feature.auth.AuthViewModel(
                            authApiClient = client,
                            tokenStore = container.secureTokenStore,
                            sessionManager = session,
                            scope = authScope,
                        )
                    } else null
                }

                if (firstRunDone) {
                    when {
                        // Unrecoverable secure storage error: surface a clear
                        // recoverable error screen without wiping existing data.
                        storageInitFailed && container.sessionManager != null -> {
                            StorageRecoveryScreen(
                                stage = container.sessionManager.currentStorageErrorStage,
                                onRetry = {
                                    authScope.launch {
                                        container.sessionManager.awaitSession()
                                    }
                                },
                                onSignInAgain = {
                                    authScope.launch {
                                        container.sessionManager.logout()
                                    }
                                },
                            )
                        }
                        // Show auth flow ONLY when genuinely unauthenticated.
                        needsAuth && authViewModel != null -> {
                            app.hamsafar.android.feature.auth.AuthFlow(
                                viewModel = authViewModel,
                                installationId = container.deviceIdentityStore.installationId(),
                                onAuthenticated = {
                                    // AuthViewModel already called notifyAuthenticated(); nothing else needed.
                                },
                            )
                        }
                        else -> {
                            HamsafarAppHost(
                                container = container,
                                themeManager = themeManager,
                                edgeSwipePage = edgeSwipePage,
                                oauthEvent = oauthEvent,
                                isOfflineRetryable = isOfflineRetryable,
                                onRetrySession = {
                                    authScope.launch {
                                        container.sessionManager?.awaitSession()
                                    }
                                },
                                onOAuthEventConsumed = { eventId ->
                                    if (pendingOAuthCallback.value?.eventId == eventId) {
                                        pendingOAuthCallback.value = null
                                    }
                                },
                            ) { page ->
                                edgeSwipePage = page
                                prefs.edit().putString("edge_swipe_page", page).apply()
                            }
                        }
                    }
                } else {
                    FirstRunPermissionsScreen(
                        onDone = {
                            prefs.edit().putBoolean("first_run_permissions_done", true).apply()
                            firstRunDone = true
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingOAuthIntent(intent)
    }

    override fun onDestroy() {
        authScope.cancel()
        super.onDestroy()
    }

    private fun handleIncomingOAuthIntent(incoming: Intent?) {
        val rawUri = incoming?.data?.toString() ?: return
        val parsed = OAuthCallbackParser.parseUri(rawUri) ?: return
        // Clear data so configuration changes or process restoration do not replay it.
        incoming.data = null
        pendingOAuthCallback.value = parsed
    }
}

@Composable
private fun StorageRecoveryScreen(
    stage: String?,
    onRetry: () -> Unit,
    onSignInAgain: () -> Unit,
) {
    val colors = LocalAppColors.current
    var confirmClearAndSignIn by remember { mutableStateOf(false) }
    if (confirmClearAndSignIn) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClearAndSignIn = false },
            title = { Text("پاک‌سازی نشست و ورود مجدد؟") },
            text = {
                Text(
                    "فقط در صورتی ادامه دهید که تلاش مجدد جواب نداده باشد. " +
                        "با تأیید، نشست محلی ناخوانا پاک شده و باید دوباره با شماره موبایل وارد شوید."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        confirmClearAndSignIn = false
                        onSignInAgain()
                    },
                ) { Text("تأیید و ورود مجدد") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmClearAndSignIn = false }) {
                    Text("انصراف")
                }
            },
        )
    }
    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            Icon(
                Icons.Default.Security,
                contentDescription = null,
                tint = Color(0xFFFB923C),
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "خطا در خواندن حافظه امن نشست",
                color = colors.ink,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "نشست ذخیره‌شده به‌صورت موقت قابل خواندن نبود و هیچ داده‌ای بدون اجازه شما حذف نشده است." +
                    (stage?.let { "\nکد تشخیصی: $it" } ?: ""),
                color = colors.muted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(20.dp))
            GradientButton(onClick = onRetry, height = 50.dp) {
                Text("تلاش مجدد", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.OutlinedButton(onClick = { confirmClearAndSignIn = true }) {
                Text("ورود مجدد با شماره موبایل")
            }
        }
    }
}

// ─── First-run permissions page ───────────────────────────────────────────────

/** One permission the first-run page explains and requests. */
private enum class FirstRunSpecialAccess { USAGE_STATS, OVERLAY }

private data class FirstRunPermission(
    val permission: String?,
    val title: String,
    val description: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val color: Color,
    val specialAccess: FirstRunSpecialAccess? = null,
)

private fun firstRunPermissions(): List<FirstRunPermission> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(FirstRunPermission(Manifest.permission.READ_MEDIA_IMAGES, "تصاویر و ویدیوها", "برای اینکه اسکنر بتواند فایل‌های بزرگ و قدیمی را پیدا و در بخش جزئیات نمایش دهد.", Icons.Default.Folder, Color(0xFF8B7CF6)))
        add(FirstRunPermission(Manifest.permission.READ_MEDIA_VIDEO, "ویدیوها", "برای کشف فایل‌های ویدیویی بزرگ در حافظه دستگاه.", Icons.Default.Folder, Color(0xFF8B7CF6)))
        add(FirstRunPermission(Manifest.permission.READ_MEDIA_AUDIO, "صوت‌ها", "برای کشف فایل‌های صوتی بزرگ در حافظه دستگاه.", Icons.Default.Folder, Color(0xFF8B7CF6)))
    } else {
        add(FirstRunPermission(Manifest.permission.READ_EXTERNAL_STORAGE, "فایل‌ها و رسانه", "برای اینکه اسکنر بتواند فایل‌های بزرگ و قدیمی را پیدا و در بخش جزئیات نمایش دهد.", Icons.Default.Folder, Color(0xFF8B7CF6)))
    }
    add(FirstRunPermission(
        permission = null,
        specialAccess = FirstRunSpecialAccess.USAGE_STATS,
        title = "آمار استفاده از برنامه‌ها",
        description = "برای نمایش مدت استفاده، آخرین استفاده و حجم هر برنامه در اسکنر. این دسترسی فقط از تنظیمات سیستم داده می‌شود.",
        icon = Icons.Default.AccessTime,
        color = Color(0xFFFB923C),
    ))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        add(FirstRunPermission(
            permission = null,
            specialAccess = FirstRunSpecialAccess.OVERLAY,
            title = "\u0646\u0645\u0627\u06cc \u0634\u0646\u0627\u0648\u0631 \u0647\u0645\u0631\u0627\u0647 \u0635\u0648\u062a\u06cc",
            description = "\u0628\u0631\u0627\u06cc \u0646\u0645\u0627\u06cc\u0634 \u0641\u0631\u06cc\u0645 \u0647\u0645\u0631\u0627\u0647 \u0635\u0648\u062a\u06cc \u0631\u0648\u06cc \u0628\u0631\u0646\u0627\u0645\u0647\u200c\u0647\u0627\u06cc \u062f\u06cc\u06af\u0631. \u0627\u06cc\u0646 \u062f\u0633\u062a\u0631\u0633\u06cc \u0641\u0642\u0637 \u0627\u0632 \u062a\u0646\u0638\u06cc\u0645\u0627\u062a \u0633\u06cc\u0633\u062a\u0645 \u0645\u06cc\u200c\u0622\u06cc\u062f.",
            icon = Icons.Default.Mic,
            color = Color(0xFF2DD4BF),
        ))
    }
    add(FirstRunPermission(Manifest.permission.RECORD_AUDIO, "میکروفون", "برای ارسال پیام صوتی در گفتگو با هم‌سفر.", Icons.Default.Mic, Color(0xFF38BDF8)))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(FirstRunPermission(Manifest.permission.POST_NOTIFICATIONS, "اعلان‌ها", "برای یادآوری کارها و رویدادهای برنامه‌ریزی‌شده.", Icons.Default.Notifications, Color(0xFFF2C94C)))
    }
}

private fun isUsageAccessGranted(context: android.content.Context): Boolean {
    val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
    return runCatching {
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
            )
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
}

/**
 * First-launch page: explains every permission the app needs and
 * requests them all from here, before the workspace opens. Runtime
 * permissions go through the system dialog in one batch; Usage
 * Access opens the system settings screen (the only way Android
 * grants it) and the status is re-checked on return. The user may
 * continue with some permissions denied — the app then degrades
 * honestly (Scanner shows permission-required states) and grants
 * can be given later from the Scanner access-management screen.
 */
@Composable
private fun FirstRunPermissionsScreen(onDone: () -> Unit) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    val permissions = remember { firstRunPermissions() }
    var tick by remember { mutableIntStateOf(0) }

    // Recheck live status whenever the user returns from a system
    // dialog/settings screen (Usage Access toggle happens there).
    val owner = context as? LifecycleOwner
    DisposableEffect(owner) {
        if (owner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun isGranted(item: FirstRunPermission): Boolean {
        // tick is read here so recomposition re-evaluates statuses.
        tick
        return if (item.permission == null) {
            when (item.specialAccess) {
                FirstRunSpecialAccess.USAGE_STATS -> isUsageAccessGranted(context)
                FirstRunSpecialAccess.OVERLAY -> Settings.canDrawOverlays(context)
                null -> false
            }
        } else if (item.permission == Manifest.permission.READ_MEDIA_IMAGES) {
            context.checkSelfPermission(item.permission) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(item.permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { tick++ }

    val missingRuntime = permissions.mapNotNull { item ->
        item.permission?.takeIf { !isGranted(item) }
    }
    val allGranted = permissions.all { isGranted(it) }

    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HamsafarLogo(size = 72.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                "به هم‌سفر خوش آمدید",
                color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 24.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "برای اینکه همه بخش‌ها درست کار کنند، هم‌سفر در اولین اجرا مجوزهای زیر را از شما می‌خواهد. هر مجوز فقط برای همان کاربرد استفاده می‌شود و می‌توانید بعداً آن را پس بگیرید.",
                color = colors.muted, fontSize = 14.sp,
            )
            Spacer(Modifier.height(20.dp))
            permissions.forEach { item ->
                val granted = isGranted(item)
                GlassCard(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    cornerRadius = 18.dp,
                    glowColor = item.color,
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(item.color, size = 44.dp, cornerRadius = 12.dp) {
                            Icon(item.icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(item.description, color = colors.muted, fontSize = 12.sp)
                        }
                        if (granted) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "اعطا شده", tint = Color(0xFF2DD4BF), modifier = Modifier.size(24.dp))
                        } else if (item.permission == null) {
                            Box(
                                modifier = Modifier
                                    .background(colors.card)
                                    .clickable {
                                        runCatching {
                                            val intent = when (item.specialAccess) {
                                                FirstRunSpecialAccess.USAGE_STATS ->
                                                    android.content.Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                                FirstRunSpecialAccess.OVERLAY ->
                                                    android.content.Intent(
                                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                        android.net.Uri.parse("package:${context.packageName}"),
                                                    )
                                                null -> null
                                            }
                                            intent?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                                ?.let(context::startActivity)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "\u0631\u0641\u062a\u0646 \u0628\u0647 \u062a\u0646\u0638\u06cc\u0645\u0627\u062a",
                                    color = colors.accent1, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!allGranted && missingRuntime.isNotEmpty()) {
                GradientButton(
                    onClick = { runtimeLauncher.launch(missingRuntime.toTypedArray()) },
                    height = 54.dp,
                ) {
                    Text("درخواست همه مجوزها", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(12.dp))
            GradientButton(onClick = onDone, height = 54.dp) {
                Text(
                    if (allGranted) "شروع استفاده از هم‌سفر" else "ادامه",
                    color = colors.buttonText, fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (allGranted) "همه مجوزهای لازم آماده است."
                else "مجوزهای داده‌نشده را بعداً از «مدیریت دسترسی‌ها» در بخش اسکنر می‌توانید اعطا کنید؛ اسکنر تا آن موقع آن بخش را «نیازمند دسترسی» نشان می‌دهد.",
                color = colors.muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HamsafarAppHost(
    container: DefaultHamsafarAppContainer,
    themeManager: HamsafarThemeManager,
    edgeSwipePage: String = AppRoutes.TASKS,
    oauthEvent: OAuthCallbackEvent? = null,
    isOfflineRetryable: Boolean = false,
    onRetrySession: () -> Unit = {},
    onOAuthEventConsumed: (String) -> Unit = {},
    onEdgeSwipePageChange: (String) -> Unit = {},
) {
    val navigator   = remember { StatefulTopLevelNavigator() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val context = LocalContext.current
    val voiceScope = rememberCoroutineScope()
    // Phase 4: single place that re-publishes this device's capability state
    // (after a permission decision and on resume, which also covers returning
    // from the usage-access Settings page and revocation while backgrounded).
    val reportDeviceCapabilities: () -> Unit = {
        voiceScope.launch { container.deviceCapabilityReporter?.report() }
    }
    var requestDevicePermissionLauncher by remember { mutableStateOf<androidx.activity.result.ActivityResultLauncher<String>?>(null) }
    var requestDevicePermissionsLauncher by remember { mutableStateOf<androidx.activity.result.ActivityResultLauncher<Array<String>>?>(null) }
    val voiceController = remember(container) {
        VoiceCompanionController(
            context = context.applicationContext,
            scope = voiceScope,
            gateway = container.voiceConversationGateway,
            wakeWordEngine = container.voiceWakeWordEngine,
            speakerVerificationEngine = container.voiceSpeakerVerification,
            recognizer = AndroidVoiceSpeechRecognizer(context.applicationContext),
            speech = AndroidVoiceSpeechSynthesizer(context.applicationContext),
            deviceActionGateway = container.deviceActionReceiver,
            requestDevicePermission = { permission ->
                // Phase 4: record that this capability was actually asked
                // about, so the next capability report distinguishes "denied"
                // from "never asked" (and policy can stop re-prompting).
                container.permissionAskLog.markAsked(permission)
                if (permission == app.hamsafar.android.core.permissions.AndroidPermissionGateway.PERMISSION_USAGE_ACCESS) {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } else if (permission == app.hamsafar.android.core.permissions.AndroidToolPermissionIds.MEDIA_READ) {
                    requestDevicePermissionsLauncher?.launch(
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            arrayOf(
                                android.Manifest.permission.READ_MEDIA_IMAGES,
                                android.Manifest.permission.READ_MEDIA_VIDEO,
                                android.Manifest.permission.READ_MEDIA_AUDIO,
                            )
                        } else {
                            arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        },
                    )
                } else {
                    requestDevicePermissionLauncher?.launch(permission)
                }
            },
        )
    }
    val lifecycleOwner = context as? LifecycleOwner
    val sessionManager = container.sessionManager
    DisposableEffect(voiceController, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                voiceController.recheckEligibility()
                voiceController.refreshPendingDevicePermission()
                reportDeviceCapabilities()
                // resumePersistedSession is single-flight and also covers
                // already-enabled sessions; do not launch a second recovery.
                voiceController.resumePersistedSession()
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        // Phase 5.x: fence the Voice Companion confirmation UI on account
        // change. The previous account's pending confirmation must never stay
        // actionable for the newly authenticated account.
        val accountListener = if (sessionManager != null) {
            app.hamsafar.android.core.network.AccountScopeListener { _, _ ->
                voiceController.onAccountScopeChanged()
            }.also { sessionManager.addAccountScopeListener(it) }
        } else {
            null
        }
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
            if (sessionManager != null && accountListener != null) {
                sessionManager.removeAccountScopeListener(accountListener)
            }
            voiceController.destroy()
        }
    }
    val requestMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { voiceController.recheckEligibility() }
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { voiceController.recheckEligibility() }
    val devicePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        voiceController.onDevicePermissionResult(granted)
        reportDeviceCapabilities()
    }
    val devicePermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        voiceController.onDevicePermissionResult(result.values.any { it })
        reportDeviceCapabilities()
    }
    LaunchedEffect(devicePermissionLauncher) { requestDevicePermissionLauncher = devicePermissionLauncher }
    LaunchedEffect(devicePermissionsLauncher) { requestDevicePermissionsLauncher = devicePermissionsLauncher }

    // Cold-start & warm-start Google OAuth return handling: navigate straight
    // to Connected Accounts and verify the actual state against the backend.
    LaunchedEffect(oauthEvent?.eventId) {
        val event = oauthEvent ?: return@LaunchedEffect
        navigator.navigateTo(AppRoutes.CONNECTED_ACCOUNTS)
        container.googleAccountsController.handleOAuthCallback(event)
        onOAuthEventConsumed(event.eventId)
    }

    LaunchedEffect(navigator.isDrawerOpen) {
        if (navigator.isDrawerOpen) drawerState.open() else drawerState.close()
    }
    LaunchedEffect(drawerState.currentValue) {
        when (drawerState.currentValue) {
            DrawerValue.Open   -> navigator.openDrawer()
            DrawerValue.Closed -> navigator.closeDrawer()
        }
    }

    // System back always returns to the home route (screens with their
    // own internal back states — menus/dialogs — handle those first).
    BackHandler(enabled = navigator.currentRoute != AppRoutes.CHAT && !navigator.isDrawerOpen) {
        navigator.goHome()
    }

    ModalNavigationDrawer(
        drawerState   = drawerState,
        gesturesEnabled = true,
        drawerContent = {
            HamsafarDrawerSheet(
                currentRoute = navigator.currentRoute,
                onNavigate   = { route ->
                    if (route == AppRoutes.PLANNER) navigator.openPlannerWorkspace()
                    else navigator.navigateTo(route)
                },
                isOpen = navigator.isDrawerOpen,
            )
        },
    ) {
        // Left-edge swipe opens the configured default page (My Tasks by
        // default). Observed in the Initial pass so scrolling and child
        // gestures are untouched unless the swipe actually fires.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(edgeSwipePage) {
                    val edgePx = 44.dp.toPx()
                    val triggerPx = 64.dp.toPx()
                    awaitPointerEventScope {
                        while (true) {
                            val downEvent = awaitPointerEvent(PointerEventPass.Initial)
                            val down = downEvent.changes.firstOrNull()
                            if (down == null || !down.pressed) continue
                            val startX = down.position.x
                            val startY = down.position.y
                            var fired = false
                            var released = false
                            while (!released) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull() ?: break
                                if (!change.pressed) {
                                    released = true
                                    break
                                }
                                if (startX <= edgePx && !fired) {
                                    val dx = change.position.x - startX
                                    val dy = change.position.y - startY
                                    if (dx > triggerPx && kotlin.math.abs(dy) < 48.dp.toPx()) {
                                        fired = true
                                        change.consume()
                                        if (edgeSwipePage != navigator.currentRoute) {
                                            navigator.navigateTo(edgeSwipePage)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
        ) {
            if (isOfflineRetryable) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1E293B))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text(
                        "اتصال به سرور برقرار نشد؛ نشست شما حفظ شده است.",
                        color = Color(0xFFFDE68A),
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.TextButton(onClick = onRetrySession) {
                        Text("تلاش مجدد", color = Color(0xFF2DD4BF), fontSize = 11.sp)
                    }
                }
            }
            AnimatedContent(
                targetState = navigator.currentRoute,
                transitionSpec = {
                    (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { it / 8 })
                        .togetherWith(
                            fadeOut(tween(300, easing = FastOutSlowInEasing)) +
                                slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 8 }
                        )
                },
                label = "topLevelRoute",
            ) { route ->
                when (route) {
                    AppRoutes.CHAT,
                    AppRoutes.PLANNER  -> WorkspaceRouteHost(container, navigator)
                    AppRoutes.TASKS    -> TasksRouteHost(container, navigator)
                    AppRoutes.ADD_TASK -> AddTaskRouteHost(container, navigator)
                    AppRoutes.SETTINGS -> SettingsRouteHost(
                        container = container,
                        navigator = navigator,
                        themeManager = themeManager,
                        edgeSwipePage = edgeSwipePage,
                        onEdgeSwipePageChange = onEdgeSwipePageChange,
                        onOpenVoiceCompanion = {
                            navigator.navigateTo(AppRoutes.VOICE)
                            voiceController.activateManually()
                        },
                    )
                    AppRoutes.SETTINGS_THEME -> ThemePickerScreen(
                        themeManager = themeManager,
                        onBack = { navigator.goHome() },
                    )
                    AppRoutes.SCANNER  -> ScannerRouteHost(container, onBack = { navigator.goHome() })
                    AppRoutes.MESSAGES -> ImportantMessagesScreen(
                        smsController = container.smsController,
                        onBack = { navigator.goHome() },
                        onConvertToTask = { navigator.navigateTo(AppRoutes.ADD_TASK) },
                    )
                    AppRoutes.CALENDAR -> CalendarRouteHost(container, navigator)
                    AppRoutes.PLANNER_SCREEN -> PlannerScreen(
                        repository = container.plannerRepository,
                        onBack = { navigator.goHome() },
                    )
                    AppRoutes.GOOGLE_CALENDAR -> GoogleCalendarScreen(
                        repository = container.googleCalendarRepository,
                        onBack = { navigator.navigateTo(AppRoutes.CALENDAR) },
                        onOpenConnectedAccounts = { navigator.navigateTo(AppRoutes.CONNECTED_ACCOUNTS) },
                    )
                    AppRoutes.CONNECTED_ACCOUNTS -> ConnectedAccountsScreen(
                        controller = container.googleAccountsController,
                        onBack = { navigator.goHome() },
                        onOpenGmail = { navigator.navigateTo(AppRoutes.GMAIL) },
                        onOpenGoogleCalendar = { navigator.navigateTo(AppRoutes.GOOGLE_CALENDAR) },
                    )
                    AppRoutes.GMAIL -> GmailScreen(
                        controller = container.googleAccountsController,
                        onBack = { navigator.goHome() },
                        onOpenConnectedAccounts = { navigator.navigateTo(AppRoutes.CONNECTED_ACCOUNTS) },
                        onOpenCentralAgent = { navigator.navigateTo(AppRoutes.CHAT) },
                    )
                    AppRoutes.PLUGINS  -> PluginsScreen(onBack = { navigator.goHome() })
                    AppRoutes.HISTORY  -> HistoryRouteHost(container, navigator)
                    AppRoutes.SMS      -> SmsRouteHost(
                        container  = container,
                        onOpenChat = { navigator.navigateTo(AppRoutes.CHAT) },
                        onBack     = { navigator.goHome() },
                    )
                    AppRoutes.SEARCH   -> SearchRouteHost(container, navigator)
                    AppRoutes.VOICE    -> VoiceCompanionRouteHost(voiceController, navigator, onRequestMic = { requestMic.launch(Manifest.permission.RECORD_AUDIO) })
                    else               -> WorkspaceRouteHost(container, navigator)
                }
            }

        }
    }
}

@Composable
private fun VoiceCompanionRouteHost(
    controller: VoiceCompanionController,
    navigator: StatefulTopLevelNavigator,
    onRequestMic: () -> Unit,
) {
    VoiceCompanionScreen(controller = controller, onRequestMicrophonePermission = onRequestMic, onBack = { navigator.goHome() })
}
@Composable
private fun SearchRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val controller = remember {
        SearchController(
            repository = SearchRepository(
                transport = container.apiTransport,
                deepEnabled = BuildConfig.BACKEND_RESEARCH_DEEP_ENABLED,
            ),
            deepEnabled = BuildConfig.BACKEND_RESEARCH_DEEP_ENABLED,
        )
    }
    SearchScreen(
        controller = controller,
        deepEnabled = BuildConfig.BACKEND_RESEARCH_DEEP_ENABLED,
        onBack = { navigator.goHome() },
    )
}

// ─── SMS monitoring route (dashboard ⇄ rule details) ─────────────────────────

@Composable
private fun SmsRouteHost(
    container: DefaultHamsafarAppContainer,
    onOpenChat: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember { container.smsController }
    var selectedRuleId by remember { mutableStateOf<String?>(null) }

    val ruleId = selectedRuleId
    if (ruleId == null) {
        SmsDashboardScreen(
            controller = controller,
            onRequestPermission = {
                context.startActivity(
                    android.content.Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", context.packageName, null),
                    ),
                )
            },
            onOpenRule  = { selectedRuleId = it },
            onOpenChat  = onOpenChat,
            onBack      = onBack,
        )
    } else {
        SmsRuleDetailsScreen(
            controller = controller,
            ruleId     = ruleId,
            onBack     = { selectedRuleId = null },
        )
    }
}

// ─── Placeholder for screens not yet implemented ────────────────────────────

@Composable
private fun PlaceholderScreen(title: String, onBack: () -> Unit) {
    val colors = LocalAppColors.current
    AnimatedBackground {
        Column(
            modifier          = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(onClick = onBack, modifier = Modifier.align(Alignment.Start)) {
                Text("← بازگشت")
            }
            HamsafarLogo(size = 80.dp, modifier = Modifier.padding(top = 48.dp))
            Text(
                text     = title,
                color    = colors.ink,
                modifier = Modifier.padding(top = 24.dp),
                style    = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
            )
            Text(
                text     = "به‌زودی…",
                color    = colors.muted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// â”€â”€â”€ Route hosts â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
private fun WorkspaceRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val mode = navigator.workspaceMode
    val conversationType = if (mode == ChatWorkspaceMode.PLANNER) {
        ConversationType.PLANNER
    } else {
        ConversationType.NORMAL
    }
    androidx.compose.runtime.key(mode, navigator.workspaceResetTick) {
        val initial = remember {
            val pending = when (mode) {
                ChatWorkspaceMode.PLANNER -> navigator.consumePendingPlannerConversation()
                else -> navigator.consumePendingConversation()
            }
            pending ?: when (mode) {
                ChatWorkspaceMode.PLANNER -> navigator.activePlannerConversationId
                else -> navigator.activeChatConversationId
            }
        }
        var activeConversationId by remember { mutableStateOf(initial) }
        LaunchedEffect(Unit) {
            when (mode) {
                ChatWorkspaceMode.PLANNER -> navigator.activePlannerConversationId = activeConversationId
                else -> navigator.activeChatConversationId = activeConversationId
            }
        }
        val upcomingTasksCount by produceState<Int?>(initialValue = null) {
            val tasks = ((container.plannerController.taskListState()
                as? PlannerScreenState.Content)?.value?.tasks ?: emptyList())
            value = tasks.count {
                it.status == PlannerTaskStatus.PENDING || it.status == PlannerTaskStatus.IN_PROGRESS
            }
        }
        ChatScreen(
            onBack               = { navigator.goHome() },
            onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
            chatRepository       = container.chatRepository,
            systemPrompt         = if (mode == ChatWorkspaceMode.PLANNER) PlannerSystemPrompt else null,
            conversationRepository = container.conversationRepository,
            attachmentRepository = container.attachmentRepository,
            conversationType     = conversationType,
            initialConversationId = activeConversationId,
            onConversationIdChanged = {
                activeConversationId = it
                when (mode) {
                    ChatWorkspaceMode.PLANNER -> navigator.activePlannerConversationId = it
                    else -> navigator.activeChatConversationId = it
                }
            },
            onNewChat            = { navigator.newChat() },
            onOpenHistory        = { navigator.navigateTo(AppRoutes.HISTORY) },
            onOpenTasks          = { navigator.navigateTo(AppRoutes.TASKS) },
            onOpenImportantMessages = { navigator.navigateTo(AppRoutes.MESSAGES) },
            onOpenSearch         = null, // Search is now an in-chat mode; the icon is handled by ChatScreen directly.
            workspaceMode        = mode,
            onWorkspaceModeChange = { navigator.switchWorkspaceMode(it) },
            // پایپ‌لاین استخراج پیام‌های مهم هنوز ساخته نشده است؛ مقدار واقعی فعلی صفر است.
            importantMessagesCount = 0,
            upcomingTasksCount   = upcomingTasksCount,
        )
    }
}

@Composable
private fun HistoryRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    // Load the set of conversations with outstanding Agent runs so the
    // History screen can show a visual indicator. This is a local-only
    // read (no network call); each conversation is refreshed when opened.
    val outstandingIds by produceState(initialValue = emptySet<String>()) {
        value = runCatching { container.outstandingRunConversationIds().toSet() }
            .getOrDefault(emptySet())
    }
    ConversationHistoryScreen(
        repository = container.conversationRepository,
        onBack = { navigator.goHome() },
        onOpenConversation = { conversation ->
            when (conversation.type) {
                ConversationType.PLANNER -> navigator.openPlannerConversation(conversation.id)
                ConversationType.NORMAL -> navigator.openConversation(conversation.id)
            }
        },
        onNewChat = { navigator.newChat() },
        outstandingRunConversationIds = outstandingIds,
    )
}

@Composable
private fun CalendarRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Button(onClick = { navigator.navigateTo(AppRoutes.PLANNER_SCREEN) }) { Text("برنامه‌ریز") }
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = { navigator.navigateTo(AppRoutes.GOOGLE_CALENDAR) }) { Text("تقویم گوگل") }
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = { navigator.navigateTo(AppRoutes.CONNECTED_ACCOUNTS) }) { Text("حساب‌های متصل") }
        }
        Box(modifier = Modifier.weight(1f)) {
        SmartCalendarScreen(
        repository = container.localCalendarRepository,
        onBack = { navigator.goHome() },
        onOpenDrawer = { navigator.openDrawer() },
        onCompleteTask = { taskId ->
            Reminders.cancel(context, taskId)
            scope.launch { container.plannerRepository.completeTask(taskId) }
        },
        // Reuse the existing Planner reminder pipeline (no second system).
        onScheduleReminder = { id, title, triggerAtMs ->
            Reminders.schedule(context, id, title, triggerAtMs)
        },
        onCancelReminder = { id -> Reminders.cancel(context, id) },
        // The chat workspace has no prompt-injection channel yet; the
        // assistant entry opens chat and the user prompt stays theirs.
        onAskAssistant = { navigator.navigateTo(AppRoutes.CHAT) },
        )
        }
    }
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun TasksRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val controller = container.plannerController
    val repository = container.plannerRepository
    val scope      = rememberCoroutineScope()
    val context    = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }
    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        initialValue = PlannerScreenState.Loading, refreshKey
    ) {
        this.value = controller.taskListState()
    }

    val uiTasks = ((tasksState as? PlannerScreenState.Content)?.value?.tasks
        ?: emptyList()).map { it.toTaskItem() }

    MyTasksScreen(
        tasks          = uiTasks,
        onBack         = { navigator.goHome() },
        onAddTask      = { navigator.navigateTo(AppRoutes.ADD_TASK) },
        onCalendar     = { navigator.navigateTo(AppRoutes.CALENDAR) },
        onOpenMenu     = { navigator.openDrawer() },
        onTaskClick    = { navigator.openPlannerWorkspace() },
        onTaskEdit     = { task ->
            // Edit stays inside the tasks flow (never bounces to home/chat).
            navigator.editingTaskId = task.id
            navigator.navigateTo(AppRoutes.ADD_TASK)
        },
        onTaskDelete   = { task ->
            Reminders.cancel(context, task.id)
            scope.launch { repository.deleteTask(task.id); refreshKey++ }
        },
        onTaskComplete = { task ->
            scope.launch {
                if (task.status == MyTasksStatus.COMPLETED) {
                    repository.reopenTask(task.id)
                } else {
                    Reminders.cancel(context, task.id)
                    repository.completeTask(task.id)
                }
                refreshKey++
            }
        },
    )
}

@Composable
private fun AddTaskRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val containerRef = container
    val repository = container.plannerRepository
    val scope      = rememberCoroutineScope()
    val context    = LocalContext.current
    val editingId  = navigator.editingTaskId

    var existingTask by remember(editingId) { mutableStateOf<PlannerTask?>(null) }
    LaunchedEffect(editingId) {
        if (editingId != null) {
            val tasks = ((containerRef.plannerController.taskListState()
                as? PlannerScreenState.Content)?.value?.tasks ?: emptyList())
            existingTask = tasks.firstOrNull { it.id == editingId }
        }
    }

    if (editingId != null && existingTask == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val existing = existingTask
    androidx.compose.runtime.key(editingId, existing?.id) {
    val zone = ZoneId.systemDefault()
    val existingDateTime = existing?.dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone) }
    AddTaskScreen(
        onBack = {
            navigator.editingTaskId = null
            navigator.goHome()
        },
        initialTitle = existing?.title ?: "",
        initialDescription = existing?.description ?: "",
        initialDueDateIso = existingDateTime?.toLocalDate()?.toString(),
        initialDueTime = existingDateTime?.let { "%02d:%02d".format(it.hour, it.minute) },
        initialPriority = when {
            existing == null -> AddTaskPriority.MEDIUM
            existing.priority >= 4 -> AddTaskPriority.HIGH
            existing.priority <= 1 -> AddTaskPriority.LOW
            else -> AddTaskPriority.MEDIUM
        },
        isEditing = editingId != null,
        onSave = { taskData ->
            scope.launch {
                val dueEpochMs = taskData.dueTime?.toEpochMs(taskData.dueDate)
                val priorityInt = when (taskData.priority) {
                    AddTaskPriority.HIGH   -> 5
                    AddTaskPriority.MEDIUM -> 3
                    AddTaskPriority.LOW    -> 1
                }
                val offsetMin = when (taskData.reminderTime) {
                    "on_time" -> 0L
                    "30min"   -> 30L
                    "1hour"   -> 60L
                    "1day"    -> 1440L
                    else      -> null
                }
                fun scheduleReminder(taskId: String) {
                    if (taskData.hasReminder && dueEpochMs != null && offsetMin != null) {
                        val triggerAt = dueEpochMs - offsetMin * 60_000L
                        if (triggerAt > System.currentTimeMillis()) {
                            Reminders.schedule(context, taskId, taskData.title, triggerAt)
                        }
                    }
                }

                if (editingId != null && existing != null) {
                    repository.updateTask(
                        existing.copy(
                            title = taskData.title,
                            description = taskData.description.ifBlank { null },
                            priority = priorityInt,
                            dueAtEpochMs = dueEpochMs,
                            timezone = ZoneId.systemDefault().id,
                        )
                    )
                    Reminders.cancel(context, editingId)
                    scheduleReminder(editingId)
                    navigator.editingTaskId = null
                    navigator.navigateTo(AppRoutes.TASKS)
                    return@launch
                }

                val taskId = UUID.randomUUID().toString()
                repository.createTask(
                    PlannerTask(
                        id       = taskId,
                        title    = taskData.title,
                        description = taskData.description.ifBlank { null },
                        priority = priorityInt,
                        dueAtEpochMs = dueEpochMs,
                        timezone = ZoneId.systemDefault().id,
                    )
                )
                scheduleReminder(taskId)
                navigator.editingTaskId = null
                navigator.popBackStack()
            }
        },
    )
    }
}

/** Combine an ISO date (fallback today) and "HH:mm" into local epoch millis. */
private fun String.toEpochMs(dateIso: String?): Long? {
    val parts = split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    val date = dateIso?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        ?: java.time.LocalDate.now()
    val dateTime = date.atTime(hour, minute)
    return dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

@Composable
private fun SettingsRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
    themeManager: HamsafarThemeManager,
    edgeSwipePage: String = AppRoutes.TASKS,
    onEdgeSwipePageChange: (String) -> Unit = {},
    onOpenVoiceCompanion: () -> Unit = {},
) {
    val context = LocalContext.current
    val voicePreferences = remember(context) {
        context.getSharedPreferences(VoiceCompanionPreferences.PREFERENCES_NAME, android.content.Context.MODE_PRIVATE)
    }
    var wakePhrase by remember(voicePreferences) {
        mutableStateOf(
            voicePreferences.getString(
                VoiceCompanionPreferences.WAKE_PHRASE_KEY,
                VoiceCompanionPreferences.DEFAULT_WAKE_PHRASE,
            ) ?: VoiceCompanionPreferences.DEFAULT_WAKE_PHRASE,
        )
    }
    var voiceEnrollmentInProgress by remember { mutableStateOf(false) }
    var voiceEnrollmentStatus by remember { mutableStateOf<String?>(null) }
    var voiceRuntimeReady by remember { mutableStateOf(false) }
    var voiceRuntimeMessage by remember { mutableStateOf<String?>(null) }
    var voiceWakeMessage by remember { mutableStateOf<String?>(null) }
    val microphoneGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val enrollmentScope = rememberCoroutineScope()

    // Probe the real audio runtimes when this screen opens. Nothing is reported
    // as ready until the Tyni native model/session probe and the Sherpa
    // embedding extractor have actually succeeded; the exact failure reason is
    // shown instead of silently hiding the feature.
    LaunchedEffect(container) {
        voiceRuntimeReady = false
        voiceRuntimeMessage = "در حال بررسی موتور صوتی…"
        val tyni = SharedTyniAsrEngine.verifyRuntime(context.applicationContext)
        val sherpa = container.voiceSpeakerVerification.ensureReady()
        voiceRuntimeReady = tyni.isReady && sherpa.isReady
        voiceRuntimeMessage = when {
            !tyni.isReady -> tyni.message
            !sherpa.isReady -> sherpa.message
            else -> "برای ثبت نمونهٔ صدا آماده است."
        }
        val wake = container.voiceWakeWordEngine.ensureReady()
        voiceWakeMessage = when {
            wake.isReady -> "موتور sherpa-onnx KWS آماده است؛ عبارت بیدارباش انگلیسی «$wakePhrase»."
            else -> wake.message
        }
    }

    fun runVoiceEnrollment() {
        if (voiceEnrollmentInProgress) return
        if (!voiceRuntimeReady) {
            voiceEnrollmentStatus = voiceRuntimeMessage ?: "موتور صوتی آماده نیست."
            return
        }
        voiceEnrollmentInProgress = true
        voiceEnrollmentStatus = "در حال ضبط نمونهٔ کوتاه صدا؛ چند ثانیه صحبت کنید."
        enrollmentScope.launch {
            val result = try {
                container.voiceProfileEnrollment.enroll()
            } catch (failure: Throwable) {
                Result.failure(failure)
            }
            voiceEnrollmentInProgress = false
            voiceEnrollmentStatus = result.fold(
                onSuccess = { "نمونهٔ صدا با موفقیت ثبت و به‌صورت رمزگذاری‌شده ذخیره شد." },
                onFailure = { failure -> "ثبت نمونه انجام نشد: ${failure.message ?: "خطای ناشناخته"}" },
            )
        }
    }

    val requestEnrollmentMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) runVoiceEnrollment()
        else voiceEnrollmentStatus = "برای ثبت نمونهٔ صوتی، اجازهٔ میکروفون لازم است."
    }
    val googleUi by container.googleAccountsController.state.collectAsState()
    LaunchedEffect(container) {
        if (!googleUi.hasLoadedOnce) container.googleAccountsController.refreshAll()
    }
    SettingsScreen(
        onBack = { navigator.goHome() },
        onNavigateToTheme = { navigator.navigateTo(AppRoutes.SETTINGS_THEME) },
        onNavigateToConnectedAccounts = { navigator.navigateTo(AppRoutes.CONNECTED_ACCOUNTS) },
        googleConnectionBadge = if (googleUi.anyConnected) "\u0645\u062a\u0635\u0644" else "\u0627\u062a\u0635\u0627\u0644",
        googleConnected = googleUi.anyConnected,
        themeManager = themeManager,
        edgeSwipePage = edgeSwipePage,
        onEdgeSwipePageChange = onEdgeSwipePageChange,
        wakePhrase = wakePhrase,
        onWakePhraseSaved = { value ->
            VoiceCompanionPreferences.normalizeWakePhrase(value)?.let { normalized ->
                voicePreferences.edit().putString(VoiceCompanionPreferences.WAKE_PHRASE_KEY, normalized).apply()
                wakePhrase = normalized
            }
        },
        onOpenVoiceCompanion = onOpenVoiceCompanion,
        voiceEnrollmentAvailable = voiceRuntimeReady && !voiceEnrollmentInProgress,
        voiceEnrollmentMessage = voiceEnrollmentStatus ?: when {
            !microphoneGranted -> "\u0628\u0631\u0627\u06cc \u062b\u0628\u062a \u0646\u0645\u0648\u0646\u0647\u0654 \u0635\u0648\u062a\u06cc\u060c \u0627\u0628\u062a\u062f\u0627 \u0627\u062c\u0627\u0632\u0647\u0654 \u0645\u06cc\u06a9\u0631\u0648\u0641\u0648\u0646 \u0631\u0627 \u0628\u062f\u0647\u06cc\u062f."
            else -> voiceRuntimeMessage ?: "در حال بررسی موتور صوتی…"
        },
        voiceWakeMessage = voiceWakeMessage ?: "در حال بررسی موتور کلمهٔ بیدارباش…",
        onEnrollVoice = {
            if (!voiceEnrollmentInProgress) {
                if (!microphoneGranted) requestEnrollmentMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                else runVoiceEnrollment()
            }
        },
    )
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun ScannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit,
) {
    val context    = LocalContext.current
    val controller = container.scannerController
    var refreshKey by remember { mutableIntStateOf(0) }
    var lastSessionId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) { delay(5_000); refreshKey++ }
    }

    // Real worker state for the current scan session: the UI progress
    // and button come from WorkManager's observable work info, and a
    // finished scan (success/failure/cancel) refreshes the sections
    // immediately instead of waiting for the next poll tick.
    val scanProgress by produceState(
        ScannerScanProgress(ScannerScanUiState.IDLE, 0), lastSessionId,
    ) {
        val sid = lastSessionId
        if (sid != null) {
            ScannerScheduler.observeScan(context, sid).collect { latest ->
                value = latest
            }
        }
    }
    LaunchedEffect(scanProgress.state) {
        when (scanProgress.state) {
            ScannerScanUiState.SUCCEEDED,
            ScannerScanUiState.FAILED,
            ScannerScanUiState.CANCELLED -> refreshKey++
            else -> Unit
        }
    }

    val overview by produceState<ScannerSectionState<OverviewUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.overview()
    }
    val device by produceState<ScannerSectionState<DeviceUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.device()
    }
    val apps by produceState<ScannerSectionState<AppsUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.apps()
    }
    val permissions by produceState<ScannerSectionState<PermissionsUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.permissions()
    }
    val storage by produceState<ScannerSectionState<StorageUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.storage()
    }
    val findings by produceState<ScannerSectionState<FindingsUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.findings()
    }
    val access by produceState<ScannerSectionState<AccessUi>>(ScannerSectionState.Loading, refreshKey) {
        value = controller.access()
    }

    ScannerScreen(
        overview    = overview,
        device      = device,
        apps        = apps,
        permissions = permissions,
        storage     = storage,
        findings    = findings,
        access      = access,
        scanProgress = scanProgress,
        onBack      = onBack,
        onRunScan = { reportType ->
            val sessionId = UUID.randomUUID().toString()
            lastSessionId = sessionId
            ScannerScheduler.enqueueScan(context, container.scannerOwnerKey, sessionId, reportType)
            refreshKey++
        },
        onCancelScan = {
            lastSessionId?.let { WorkManager.getInstance(context).cancelUniqueWork("scanner-scan-$it") }
            refreshKey++
        },
        onOpenUsageSettings = {
            runCatching {
                context.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
        onOpenMediaSettings = {
            runCatching {
                context.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", context.packageName, null),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
    )
}

private val PlannerSystemPrompt = """
    تو «هم‌سفر» هستی؛ دستیار برنامه‌ریزی روزانه و هفتگی.
    هدف: کمک به کاربر برای مرتب‌کردن کارها بر اساس اولویت، مهلت، عادت‌ها، زمان آزاد و محدودیت‌های واقعی.

    قواعد:
    - سؤال دربارهٔ عادت‌ها، سبک زندگی و محدودیت‌های کاربر را فقط همین‌جا در حالت برنامه‌ریزی و فقط وقتی هنوز چیزی از آن‌ها نمی‌دانی و برای چیدن برنامه لازم است بپرس (حداکثر یک یا دو سؤال در هر پاسخ). اگر کاربر قبلاً پاسخ داده یا اطلاعاتش روشن است، هرگز دوباره سؤال شخصی نپرس.
    - اگر اطلاعات لازم برای چیدن برنامه روشن نیست، ابتدا یک یا دو سؤال روشن‌کنندهٔ مرتبط با همان برنامه بپرس.
    - برنامه را بر اساس بلوک‌های زمانی واقع‌بینانه پیشنهاد بده؛ کار غیرواقعی یا تخیلی نساز.
    - هیچ کاری را بدون تأیید صریح کاربر ایجاد یا ثبت نکن.
    - پیشنهاد نهایی را به‌صورت فهرست کوتاه و قابل اجرا ارائه بده.
    - پاسخ‌ها کوتاه، مرتب و فارسی باشند.
""".trimIndent()

// â”€â”€â”€ Helper â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

private fun PlannerTask.toTaskItem(): TaskItem {
    val zone          = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val dueDateTime   = dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val jalaliLabel   = dueDateTime?.let { dt ->
        CalendarConversions.formatFa(
            CalendarConversions.fromEpochDay(
                dt.toLocalDate().toEpochDay(),
                CalendarSystemId.PERSIAN,
            )
        )
    } ?: "بدون موعد"
    return TaskItem(
        id         = id,
        title      = title,
        description= description,
        dueDate    = jalaliLabel,
        dueDateIso = dueDateTime?.toLocalDate()?.toString(),
        dueTime    = dueDateTime?.let { dt ->
            timeFormatter.format(dt).map { c -> if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c }.joinToString("")
        },
        priority   = when {
            priority >= 4 -> MyTasksPriority.HIGH
            priority == 3 -> MyTasksPriority.MEDIUM
            else          -> MyTasksPriority.LOW
        },
        status     = when (status) {
            PlannerTaskStatus.COMPLETED  -> MyTasksStatus.COMPLETED
            PlannerTaskStatus.IN_PROGRESS -> MyTasksStatus.IN_PROGRESS
            PlannerTaskStatus.CANCELLED, PlannerTaskStatus.ARCHIVED -> MyTasksStatus.CANCELLED
            PlannerTaskStatus.PENDING    -> MyTasksStatus.PENDING
        },
        hasReminder = false,
        reminderTime = null,
    )
}
