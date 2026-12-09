package com.hamsafar.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hamsafar.app.HamsafarApplication
import com.hamsafar.app.data.ai.AiProviderConfig
import com.hamsafar.app.core.ui.AuraLogo
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.feature.calendar.CalendarScreen
import com.hamsafar.app.feature.calendar.CalendarViewModel
import com.hamsafar.app.feature.history.ConversationHistoryDrawerSection
import com.hamsafar.app.feature.history.ConversationHistoryViewModel
import com.hamsafar.app.feature.home.HomeScreen
import com.hamsafar.app.feature.messages.MessagesScreen
import com.hamsafar.app.feature.memory.MemoryScreen
import com.hamsafar.app.feature.memory.MemoryViewModel
import com.hamsafar.app.feature.planner.PlannerScreen
import com.hamsafar.app.feature.planner.PlannerViewModel
import com.hamsafar.app.feature.plugins.PluginsScreen
import com.hamsafar.app.feature.plugins.BaleLoginScreen
import com.hamsafar.app.feature.plugins.BaleChatSelectionViewModel
import com.hamsafar.app.feature.plugins.BaleConnectionViewModel
import com.hamsafar.app.feature.scan.ScanScreen
import com.hamsafar.app.feature.scan.ScanViewModel
import com.hamsafar.app.feature.settings.ReportScreen
import com.hamsafar.app.feature.settings.SettingsScreen
import com.hamsafar.app.feature.settings.ThemeScreen
import com.hamsafar.app.feature.tasks.TasksScreen
import com.hamsafar.app.theme.HamsafarTheme
import com.hamsafar.app.theme.LocalAppColors
import com.hamsafar.app.viewmodel.TaskViewModel
import com.hamsafar.app.viewmodel.ThemeViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import java.time.LocalDate

@Composable
fun HamsafarApp(
    onConnectGoogleCalendar: () -> Unit,
    onDisconnectGoogleCalendar: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onAddAttachment: () -> Unit,
    onVoiceInput: () -> Unit,
    voiceInputText: String?,
    onVoiceInputConsumed: () -> Unit
) {
    val application = LocalContext.current.applicationContext as HamsafarApplication
    val themeViewModel: ThemeViewModel = viewModel(factory = application.container.themeViewModelFactory)
    val taskViewModel: TaskViewModel = viewModel(factory = application.container.taskViewModelFactory)
    val plannerViewModel: PlannerViewModel = viewModel(factory = application.container.plannerViewModelFactory)
    val historyViewModel: ConversationHistoryViewModel =
        viewModel(factory = application.container.conversationHistoryViewModelFactory)
    val scanViewModel: ScanViewModel =
        viewModel(factory = application.container.scanViewModelFactory)
    val baleConnectionViewModel: BaleConnectionViewModel =
        viewModel(factory = application.container.baleConnectionViewModelFactory)
    val baleConnectionState by baleConnectionViewModel.uiState.collectAsState()
    val themeMode by themeViewModel.mode.collectAsState()
    val historyState by historyViewModel.uiState.collectAsState()
    val telemetryEnabledFlow = remember { application.container.telemetryRepository.observeEnabled() }
    val telemetryEnabled by telemetryEnabledFlow.collectAsState(initial = false)

    HamsafarTheme(themeMode) {
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            val nav = rememberNavController()
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            var taskDateDraft by remember { mutableStateOf<LocalDate?>(null) }
            var localBaleSyncRequestId by remember { mutableStateOf<String?>(null) }
            var localBaleRefreshMessage by remember { mutableStateOf<String?>(null) }
            var summarySourceForTarget by remember { mutableStateOf<String?>(null) }
            var preserveHomeChatAfterBaleSync by remember { mutableStateOf(false) }
            val currentRoute = nav.currentBackStackEntryAsState().value?.destination?.route ?: "home"
            val activeBaleSyncRequest by application.container.baleSyncCoordinator.activeRequest.collectAsState()
            androidx.compose.runtime.LaunchedEffect(currentRoute) {
                application.container.telemetryTracker.trackHub(currentRoute)
                if (currentRoute == "plugins") baleConnectionViewModel.refreshStatus()
                if (currentRoute == "home") {
                    if (preserveHomeChatAfterBaleSync) preserveHomeChatAfterBaleSync = false
                    else plannerViewModel.prepareFreshHomeChat()
                }
            }
            androidx.compose.runtime.LaunchedEffect(activeBaleSyncRequest?.id) {
                if (activeBaleSyncRequest != null && currentRoute != "bale_connect") {
                    if (currentRoute == "home") preserveHomeChatAfterBaleSync = true
                    nav.navigate("bale_connect") { launchSingleTop = true }
                }
            }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                application.container.baleSyncCoordinator.completions.collect { completion ->
                    if (completion.requestId == localBaleSyncRequestId) {
                        localBaleRefreshMessage = when {
                            completion.syncedChatCount == 0 -> completion.errorMessage
                                ?: "هیچ گفتگوی مجازی در این نوبت بررسی نشد."
                            completion.analysisSucceeded -> "${completion.syncedChatCount} گفتگو بررسی شد؛ ${completion.insertedMessageCount} پیام تازه دریافت و تحلیل شد."
                            else -> "${completion.syncedChatCount} گفتگو بررسی و ${completion.insertedMessageCount} پیام تازه دریافت شد؛ ${completion.errorMessage.orEmpty()}"
                        }
                        localBaleSyncRequestId = null
                    }
                }
            }
            val c = LocalAppColors.current
            val pendingTaskCount by taskViewModel.pendingTaskCount.collectAsState()

            ModalNavigationDrawer(
                drawerState = drawerState,
                scrimColor = Color.Black.copy(alpha = .62f),
                gesturesEnabled = currentRoute != "bale_connect",
                drawerContent = {

                    ModalDrawerSheet(
                        modifier = Modifier.width(300.dp).clip(RoundedCornerShape(topStart = 30.dp, bottomStart = 30.dp)),
                        drawerContainerColor = c.bg
                    ) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 13.dp, vertical = 18.dp)) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                AuraLogo(markSize = 54.dp, showWordmark = false)
                                Spacer(Modifier.width(11.dp))
                                Column {
                                    Text("هم‌سفر", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Text("دستیار هوشمند شخصی", color = c.muted, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Column(
                                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                DrawerItem("صفحه اصلی", Icons.Outlined.Home, currentRoute == "home" || currentRoute == "conversation") {
                                    scope.launch {
                                        if (currentRoute == "home") plannerViewModel.prepareFreshHomeChat()
                                        nav.navigate("home") { launchSingleTop = true }
                                        drawerState.close()
                                    }
                                }
                                DrawerItem("برنامه‌ریزی", Icons.Outlined.CalendarMonth, currentRoute == "planner") {
                                    nav.navigate("planner") { launchSingleTop = true }
                                    scope.launch { drawerState.close() }
                                }
                                DrawerItem("برنامه‌های من", Icons.Outlined.TaskAlt, currentRoute == "tasks") {
                                    nav.navigate("tasks") { launchSingleTop = true }
                                    scope.launch { drawerState.close() }
                                }
                                DrawerItem("پیام‌های مهم", Icons.Outlined.Chat, currentRoute == "messages") {
                                    nav.navigate("messages") { launchSingleTop = true }
                                    scope.launch { drawerState.close() }
                                }
                                DrawerItem("تقویم", Icons.Outlined.CalendarMonth, currentRoute == "calendar") {
                                    nav.navigate("calendar") { launchSingleTop = true }
                                    scope.launch { drawerState.close() }
                                }
                                DrawerDivider()
                                DrawerItem("افزونه‌ها", Icons.Outlined.Extension, currentRoute == "plugins") {
                                    nav.navigate("plugins") { launchSingleTop = true }
                                    scope.launch { drawerState.close() }
                                }
                                DrawerItem("اسکن", Icons.Outlined.Search, currentRoute == "scan") {
                                    nav.navigate("scan") { launchSingleTop = true }
                                    scope.launch { drawerState.close() }
                                }
                                ConversationHistoryDrawerSection(
                                    viewModel = historyViewModel,
                                    onOpenConversation = { conversationId ->
                                        scope.launch {
                                            runCatching { plannerViewModel.openConversation(conversationId) }
                                            nav.navigate("conversation") { launchSingleTop = true }
                                            drawerState.close()
                                        }
                                    },
                                    onUseInAnotherChat = { sourceConversationId ->
                                        summarySourceForTarget = sourceConversationId
                                        scope.launch { drawerState.close() }
                                    },
                                    onNewConversation = {
                                        scope.launch {
                                            plannerViewModel.startNewConversation()
                                            nav.navigate("conversation") { launchSingleTop = true }
                                            drawerState.close()
                                        }
                                    }
                                )
                            }
                            DrawerDivider()
                            DrawerItem(
                                "تنظیمات",
                                Icons.Outlined.Settings,
                                currentRoute == "settings" || currentRoute == "theme" || currentRoute == "memory"
                            ) {
                                nav.navigate("settings") { launchSingleTop = true }
                                scope.launch { drawerState.close() }
                            }
                            Text(
                                "نسخه ۰٫۹٫۲۳",
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                color = c.muted,
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            ) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().blur(if (drawerState.isOpen) 7.dp else 0.dp)) {
                    NavHost(
                        navController = nav,
                        startDestination = "home",
                        modifier = Modifier.fillMaxSize()
                    ) {
                        composable("home") {
                            val homeViewModel: com.hamsafar.app.feature.home.HomeViewModel =
                                viewModel(factory = application.container.homeViewModelFactory)
                            HomeScreen(
                                homeViewModel = homeViewModel,
                                plannerViewModel = plannerViewModel,
                                onMenu = { scope.launch { drawerState.open() } },
                                onTasks = { nav.navigate("tasks") },
                                upcomingTaskCount = pendingTaskCount,
                                onMessages = { nav.navigate("messages") },
                                onAddAttachment = onAddAttachment,
                                onVoiceInput = onVoiceInput,
                                voiceInputText = voiceInputText.takeIf { currentRoute == "home" },
                                onVoiceInputConsumed = onVoiceInputConsumed
                            )
                        }
                        composable("planner") {
                            val plannerChatViewModel: PlannerViewModel =
                                viewModel(factory = application.container.plannerChatViewModelFactory)
                            PlannerScreen(
                                chatViewModel = plannerChatViewModel,
                                taskViewModel = taskViewModel,
                                onMenu = { scope.launch { drawerState.open() } },
                                onOpenTasks = { nav.navigate("tasks") },
                                onOpenMessages = { nav.navigate("messages") },
                                onAddAttachment = onAddAttachment,
                                onVoiceInput = onVoiceInput,
                                voiceInputText = voiceInputText.takeIf { currentRoute == "planner" },
                                onVoiceInputConsumed = onVoiceInputConsumed,
                                onRequestNotificationPermission = onRequestNotificationPermission
                            )
                        }
                        composable("conversation") {
                            val homeViewModel: com.hamsafar.app.feature.home.HomeViewModel =
                                viewModel(factory = application.container.homeViewModelFactory)
                            HomeScreen(
                                homeViewModel = homeViewModel,
                                plannerViewModel = plannerViewModel,
                                onMenu = { scope.launch { drawerState.open() } },
                                onTasks = { nav.navigate("tasks") },
                                upcomingTaskCount = pendingTaskCount,
                                onMessages = { nav.navigate("messages") },
                                onAddAttachment = onAddAttachment,
                                onVoiceInput = onVoiceInput,
                                voiceInputText = voiceInputText.takeIf { currentRoute == "conversation" },
                                onVoiceInputConsumed = onVoiceInputConsumed
                            )
                        }
                        composable("tasks") {
                            TasksScreen(
                                taskViewModel = taskViewModel,
                                onOpenCalendar = { nav.navigate("calendar") },
                                onMenu = { scope.launch { drawerState.open() } },
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                initialDate = taskDateDraft,
                                onInitialDateConsumed = { taskDateDraft = null }
                            )
                        }
                        composable("calendar") {
                            val calendarViewModel: CalendarViewModel =
                                viewModel(factory = application.container.calendarViewModelFactory)
                            val tasks by taskViewModel.tasks.collectAsState()
                            CalendarScreen(
                                viewModel = calendarViewModel,
                                tasks = tasks,
                                onBack = { if (!nav.popBackStack()) nav.navigate("tasks") },
                                onConnectGoogle = onConnectGoogleCalendar,
                                onDisconnectGoogle = onDisconnectGoogleCalendar,
                                onAddTask = { date -> taskDateDraft = date; nav.navigate("tasks") }
                            )
                        }
                        composable("messages") {
                            val messagesViewModel: com.hamsafar.app.feature.messages.MessagesViewModel =
                                viewModel(factory = application.container.messagesViewModelFactory)
                            MessagesScreen(
                                messagesViewModel = messagesViewModel,
                                taskViewModel = taskViewModel,
                                onMenu = { scope.launch { drawerState.open() } },
                                onCheckBale = {
                                    if (localBaleSyncRequestId == null) {
                                        if (!AiProviderConfig.current.canAnalyzeBaleMessages) {
                                            localBaleRefreshMessage = "تحلیل هوش مصنوعی بله فعال نیست؛ ابتدا تنظیمات ارائه‌دهنده AI را کامل کن."
                                        } else if (application.container.baleSyncCoordinator.activeRequest.value != null) {
                                            localBaleRefreshMessage = "یک بررسی بله در حال اجراست؛ پس از پایان آن دوباره تلاش کن."
                                        } else {
                                            val request = application.container.baleSyncCoordinator.request(
                                                conversationId = null,
                                                originalUserText = "درخواست کاربر برای بررسی تازه همه گفتگوهای بله که قبلاً مجوز دسترسی آن‌ها را داده است؛ پیام‌های تازه را همگام‌سازی و نکات مهم را تحلیل کن.",
                                                targetChatId = null,
                                                targetChatTitle = null,
                                                isAutomatic = false
                                            )
                                            if (request == null) {
                                                localBaleRefreshMessage = "شروع بررسی بله ممکن نشد؛ دوباره تلاش کن."
                                            } else {
                                                localBaleSyncRequestId = request.id
                                                localBaleRefreshMessage = "در حال بازکردن بله و بررسی گفتگوهای مجاز…"
                                            }
                                        }
                                    }
                                },
                                isBaleSyncRunning = localBaleSyncRequestId != null,
                                refreshMessage = localBaleRefreshMessage
                            )
                        }
                        composable("plugins") {
                            val pluginsViewModel: com.hamsafar.app.feature.plugins.PluginsViewModel =
                                viewModel(factory = application.container.pluginsViewModelFactory)
                            PluginsScreen(
                                pluginsViewModel = pluginsViewModel,
                                onMenu = { scope.launch { drawerState.open() } },
                                baleStatus = baleConnectionState.status,
                                baleProfilesSupported = baleConnectionState.profilesSupported,
                                baleProfilesChecked = baleConnectionState.profilesChecked,
                                onConnectBale = { nav.navigate("bale_connect") },
                                onDisconnectBale = baleConnectionViewModel::disconnect,
                                onDeleteLocalData = {
                                    scope.launch {
                                        runCatching { application.container.baleSyncRepository.deleteAllChats() }
                                        baleConnectionViewModel.disconnect()
                                    }
                                }
                            )
                        }
                        composable("bale_connect") {
                            val baleChatSelectionViewModel: BaleChatSelectionViewModel =
                                viewModel(factory = application.container.baleChatSelectionViewModelFactory)
                            BaleLoginScreen(
                                viewModel = baleConnectionViewModel,
                                selectionViewModel = baleChatSelectionViewModel,
                                syncCoordinator = application.container.baleSyncCoordinator,
                                onBack = { nav.popBackStack() },
                                onSyncFinished = { if (nav.currentDestination?.route == "bale_connect") nav.popBackStack() }
                            )
                        }
                        composable("scan") {
                            ScanScreen(
                                viewModel = scanViewModel,
                                onMenu = { scope.launch { drawerState.open() } }
                            )
                        }
                        composable("settings") {
                            val settingsViewModel: com.hamsafar.app.feature.settings.SettingsViewModel =
                                viewModel(factory = application.container.settingsViewModelFactory)
                            SettingsScreen(
                                settingsViewModel = settingsViewModel,
                                onMenu = { scope.launch { drawerState.open() } },
                                onTheme = { nav.navigate("theme") },
                                onMemory = { nav.navigate("memory") },
                                telemetryEnabled = telemetryEnabled,
                                onTelemetryEnabledChange = { enabled ->
                                    scope.launch { application.container.telemetryRepository.setEnabled(enabled) }
                                },
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onConnectGoogleCalendar = onConnectGoogleCalendar,
                                themeMode = themeMode
                            )
                        }
                        composable("memory") {
                            val memoryViewModel: MemoryViewModel =
                                viewModel(factory = application.container.memoryViewModelFactory)
                            MemoryScreen(
                                onBack = { nav.popBackStack() },
                                memoryViewModel = memoryViewModel
                            )
                        }
                        composable("theme") {
                            ThemeScreen(
                                mode = themeMode,
                                onSelect = themeViewModel::select,
                                onBack = { nav.popBackStack() }
                            )
                        }
                        composable("report") { ReportScreen(onBack = { nav.popBackStack() }) }
                    }
                }
            }

            // Let the user choose an existing target conversation or create a new one.
            summarySourceForTarget?.let { sourceId ->
                val availableTargets = historyState.conversations.filterNot { it.id == sourceId }
                AlertDialog(
                    onDismissRequest = { summarySourceForTarget = null },
                    title = { Text("انتخاب گفتگوی مقصد") },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "خلاصه این گفتگو را به کدام مکالمه اضافه کنیم؟",
                                color = c.muted,
                                fontSize = 12.sp
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        val targetId = plannerViewModel.startNewConversation()
                                        historyViewModel.prepareSummary(sourceId, targetId)
                                        summarySourceForTarget = null
                                        nav.navigate("conversation") { launchSingleTop = true }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("ساخت گفتگوی جدید")
                            }
                            Text("یا انتخاب یکی از گفتگوهای قبلی", color = c.muted, fontSize = 11.sp)
                            if (availableTargets.isEmpty()) {
                                Text("گفتگوی دیگری برای انتخاب وجود ندارد.", color = c.muted, fontSize = 11.sp)
                            }
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                items(availableTargets, key = { it.id }) { target ->
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                runCatching { plannerViewModel.openConversation(target.id) }
                                                historyViewModel.prepareSummary(sourceId, target.id)
                                                summarySourceForTarget = null
                                                nav.navigate("conversation") { launchSingleTop = true }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(target.title, maxLines = 1)
                                    }
                                }
                            }
                            if (historyState.hasMore && !historyState.isLoadingMore) {
                                TextButton(
                                    onClick = historyViewModel::loadMore,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("گفتگوهای قدیمی‌تر")
                                }
                            }
                            if (historyState.isLoadingMore) {
                                Text("در حال دریافت گفتگوهای قدیمی‌تر…", color = c.muted, fontSize = 10.sp)
                            }
                            historyState.error?.let {
                                Text(it, color = c.accent2, fontSize = 10.sp)
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { summarySourceForTarget = null }) {
                            Text("انصراف")
                        }
                    }
                )
            }

            // Dialogs are hosted above the drawer so they remain visible after it closes.
            historyState.renameTargetId?.let {
                AlertDialog(
                    onDismissRequest = historyViewModel::cancelRename,
                    title = { Text("تغییر عنوان گفتگو") },
                    text = {
                        OutlinedTextField(
                            value = historyState.renameTitle,
                            onValueChange = historyViewModel::updateRenameTitle,
                            singleLine = true,
                            label = { Text("عنوان جدید") }
                        )
                        historyState.error?.let {
                            Text(it, color = c.accent2, fontSize = 11.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = historyViewModel::saveRename) { Text("ذخیره") }
                    },
                    dismissButton = {
                        TextButton(onClick = historyViewModel::cancelRename) { Text("انصراف") }
                    }
                )
            }

            historyState.deleteTargetId?.let { conversationId ->
                AlertDialog(
                    onDismissRequest = historyViewModel::cancelDelete,
                    title = { Text("حذف گفتگو؟") },
                    text = { Text("پیام‌ها، خلاصه‌ها و پیوندهای وابسته به این گفتگو نیز حذف می‌شوند.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    if (plannerViewModel.activeConversationId.value == conversationId) {
                                        plannerViewModel.startNewConversation()
                                    }
                                    runCatching { historyViewModel.confirmDelete(conversationId) }
                                }
                            }
                        ) { Text("حذف") }
                    },
                    dismissButton = {
                        TextButton(onClick = historyViewModel::cancelDelete) { Text("انصراف") }
                    }
                )
            }

            if (historyState.isPreparingSummary) {
                AlertDialog(
                    onDismissRequest = { },
                    title = { Text("ساخت خلاصه گفتگو") },
                    text = {
                        androidx.compose.foundation.layout.Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            com.hamsafar.app.core.ui.AuraLoadingIndicator(
                                "در حال استخراج نکات مهم به‌صورت محلی…",
                                markSize = 38.dp
                            )
                        }
                    },
                    confirmButton = { }
                )
            }

            historyState.summaryPreview?.let { summary ->
                AlertDialog(
                    onDismissRequest = historyViewModel::dismissSummaryPreview,
                    title = { Text("خلاصه گفتگو") },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(summary.sourceTitle, fontWeight = FontWeight.Bold)
                            Text(
                                "خلاصه محلی استخراجی · ${summary.sourceMessageCount} پیام در گفتگوی مبدأ",
                                color = c.muted,
                                fontSize = 11.sp
                            )
                            GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                                Text(summary.summaryText, color = c.ink, fontSize = 12.sp)
                            }
                            Text(
                                "این خلاصه با قواعد محلی ساخته شده و هنوز از مدل زبانی استفاده نمی‌کند.",
                                color = c.muted,
                                fontSize = 10.sp
                            )
                            historyState.error?.let {
                                Text(it, color = c.accent2, fontSize = 11.sp)
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = historyViewModel::confirmAttachSummary) {
                            Text("اتصال به گفتگوی مقصد")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = historyViewModel::dismissSummaryPreview) {
                            Text("انصراف")
                        }
                    }
                )
            }

            if (
                historyState.error != null &&
                historyState.renameTargetId == null &&
                historyState.deleteTargetId == null &&
                historyState.summaryPreview == null &&
                summarySourceForTarget == null &&
                !historyState.isPreparingSummary
            ) {
                val error = historyState.error!!
                AlertDialog(
                    onDismissRequest = historyViewModel::clearMessages,
                    title = { Text("عملیات انجام نشد") },
                    text = { Text(error) },
                    confirmButton = {
                        TextButton(onClick = historyViewModel::clearMessages) { Text("باشه") }
                    }
                )
            }
        }
    }
}


@Composable
private fun DrawerDivider() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp).height(1.dp)
            .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .18f), Color.Transparent)))
    )
}

@Composable
private fun DrawerItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val c = LocalAppColors.current
    val accent = when (label) {
        "صفحه اصلی" -> Color(0xFF2DD4BF)
        "برنامه‌ریزی" -> Color(0xFF8B7CF6)
        "برنامه‌های من" -> Color(0xFF35CDB5)
        "پیام‌های مهم" -> Color(0xFF48A7E8)
        "تقویم" -> Color(0xFFF2C94C)
        "افزونه‌ها" -> Color(0xFFE879A7)
        "اسکن" -> Color(0xFF61C6E8)
        "تنظیمات" -> Color(0xFFB7A2F8)
        else -> c.accent1
    }
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
            .background(
                if (selected) Brush.linearGradient(listOf(c.accent2.copy(alpha = .30f), c.accent1.copy(alpha = .19f)))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = .055f), Color.White.copy(alpha = .015f)))
            )
            .border(
                1.dp,
                if (selected) Color.White.copy(alpha = .20f) else Color.White.copy(alpha = .045f),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        com.hamsafar.app.core.ui.IconTile(
            icon = icon,
            first = if (selected) c.highlight1 else accent.copy(alpha = .86f),
            second = if (selected) c.accent2 else accent.copy(alpha = .55f),
            size = 39.dp,
            contentDescription = label
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            modifier = Modifier.weight(1f),
            color = if (selected) c.ink else c.ink.copy(alpha = .88f),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
        if (selected) {
            Box(
                Modifier.width(3.dp).height(25.dp).clip(RoundedCornerShape(4.dp))
                    .background(Brush.verticalGradient(listOf(c.accent1, c.accent2)))
            )
        }
    }
}
