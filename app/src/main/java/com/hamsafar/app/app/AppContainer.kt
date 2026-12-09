package com.hamsafar.app.app

import android.content.Context
import com.hamsafar.app.data.local.HamsafarDatabase
import com.hamsafar.app.data.ai.AiProviderConfig
import com.hamsafar.app.data.ai.ArvanCloudChatCompletionsClient
import com.hamsafar.app.data.google.GoogleCalendarApi
import com.hamsafar.app.data.google.GoogleCalendarRepository
import com.hamsafar.app.data.google.GoogleCalendarSession
import com.hamsafar.app.data.plugins.DataStorePluginConnectionRepository
import com.hamsafar.app.data.preferences.DataStoreThemeRepository
import com.hamsafar.app.data.preferences.hamsafarDataStore
import com.hamsafar.app.data.repository.RoomConversationRepository
import com.hamsafar.app.data.repository.DataStoreAuthSessionRepository
import com.hamsafar.app.data.repository.RoomTaskRepository
import com.hamsafar.app.data.repository.RoomBaleSyncRepository
import com.hamsafar.app.data.repository.RoomUserMemoryRepository
import com.hamsafar.app.data.security.AndroidKeystoreDataCipher
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.data.telemetry.TelemetryRepository
import com.hamsafar.app.data.telemetry.TelemetryTracker
import com.hamsafar.app.domain.engine.AssistantEngine
import com.hamsafar.app.domain.model.AssistantMode
import com.hamsafar.app.domain.engine.ChatCompletionGateway
import com.hamsafar.app.domain.engine.LlmEngine
import com.hamsafar.app.domain.plugins.BaleMessageAnalyzer
import com.hamsafar.app.domain.plugins.BaleSyncRepository
import com.hamsafar.app.domain.plugins.BaleSyncCoordinator
import com.hamsafar.app.domain.plugins.PluginConnectionRepository
import com.hamsafar.app.domain.engine.ConversationSummarizer
import com.hamsafar.app.domain.repository.AuthSessionRepository
import com.hamsafar.app.domain.repository.CalendarRepository
import com.hamsafar.app.domain.repository.CalendarSession
import com.hamsafar.app.domain.repository.ConversationRepository
import com.hamsafar.app.domain.repository.ConversationSummaryRepository
import com.hamsafar.app.domain.repository.TaskRepository
import com.hamsafar.app.domain.repository.ThemeRepository
import com.hamsafar.app.domain.repository.UserMemoryRepository
import com.hamsafar.app.domain.scheduler.TaskReminderScheduler
import com.hamsafar.app.domain.security.AuthSessionPolicy
import com.hamsafar.app.domain.usecase.EvaluateAuthSession
import com.hamsafar.app.domain.usecase.RecordOtpVerification
import com.hamsafar.app.domain.usecase.RecordValidSessionActivity
import com.hamsafar.app.domain.usecase.ClearUserMemory
import com.hamsafar.app.domain.usecase.ConfirmPlannerProposal
import com.hamsafar.app.domain.usecase.DeleteConversationHistory
import com.hamsafar.app.domain.usecase.DeleteMemoryFact
import com.hamsafar.app.domain.usecase.DeleteTask
import com.hamsafar.app.domain.usecase.DeleteUserPreference
import com.hamsafar.app.domain.usecase.LoadCalendarEvents
import com.hamsafar.app.domain.usecase.LoadPendingReminders
import com.hamsafar.app.domain.usecase.ObserveConversationMessages
import com.hamsafar.app.domain.usecase.ObserveConversations
import com.hamsafar.app.domain.usecase.LoadConversationPage
import com.hamsafar.app.domain.usecase.GetConversation
import com.hamsafar.app.domain.usecase.GetLatestConversation
import com.hamsafar.app.domain.usecase.LoadOlderConversationMessages
import com.hamsafar.app.domain.usecase.SetConversationPinned
import com.hamsafar.app.domain.usecase.RenameConversation
import com.hamsafar.app.domain.usecase.DeleteConversation
import com.hamsafar.app.domain.usecase.GenerateConversationSummary
import com.hamsafar.app.domain.usecase.AttachConversationSummary
import com.hamsafar.app.domain.usecase.ObserveMemoryFacts
import com.hamsafar.app.domain.usecase.ObserveSelectedTheme
import com.hamsafar.app.domain.usecase.ObserveTasks
import com.hamsafar.app.domain.usecase.ObservePendingTaskCount
import com.hamsafar.app.domain.usecase.ObserveUserPreferences
import com.hamsafar.app.domain.usecase.ProcessAssistantMessage
import com.hamsafar.app.domain.usecase.SaveChatMessage
import com.hamsafar.app.domain.usecase.SaveConversation
import com.hamsafar.app.domain.usecase.SaveMemoryFact
import com.hamsafar.app.domain.usecase.SaveSelectedTheme
import com.hamsafar.app.domain.usecase.SaveTask
import com.hamsafar.app.domain.usecase.SaveUserPreference
import com.hamsafar.app.domain.usecase.SetGoogleEventId
import com.hamsafar.app.domain.usecase.SetMemoryFactEnabled
import com.hamsafar.app.domain.usecase.SetPreferenceEnabled
import com.hamsafar.app.domain.usecase.SyncTasksWithCalendar
import com.hamsafar.app.domain.usecase.ToggleTask
import com.hamsafar.app.engine.rules.RuleBasedAssistantEngine
import com.hamsafar.app.engine.ai.ArvanAssistantEngine
import com.hamsafar.app.engine.ai.ProcessAssistantLlmEngine
import com.hamsafar.app.engine.ai.ArvanBaleMessageAnalyzer
import com.hamsafar.app.engine.ai.ArvanBaleChatQueryAnalyzer
import com.hamsafar.app.ai.BaleAiAnalysisScheduler
import com.hamsafar.app.engine.summary.ExtractiveConversationSummarizer
import com.hamsafar.app.feature.history.ConversationHistoryViewModel
import com.hamsafar.app.feature.plugins.BaleConnectionViewModel
import com.hamsafar.app.feature.plugins.BaleChatSelectionViewModel
import com.hamsafar.app.feature.plugins.BaleWebProfileManager
import com.hamsafar.app.feature.scan.AndroidScanRepository
import com.hamsafar.app.feature.scan.ScanRepository
import com.hamsafar.app.feature.scan.ScanViewModel
import com.hamsafar.app.notifications.AndroidTaskReminderScheduler
import com.hamsafar.app.feature.calendar.CalendarViewModel
import com.hamsafar.app.feature.memory.MemoryViewModel
import com.hamsafar.app.feature.planner.PlannerViewModel
import com.hamsafar.app.feature.settings.MockSettingsRepository
import com.hamsafar.app.feature.settings.SettingsViewModel
import com.hamsafar.app.feature.settings.SettingsRepository
import com.hamsafar.app.feature.plugins.MockPluginsCatalogRepository
import com.hamsafar.app.feature.plugins.PluginsViewModel
import com.hamsafar.app.feature.plugins.PluginsCatalogRepository
import com.hamsafar.app.feature.messages.BaleImportantMessagesRepository
import com.hamsafar.app.feature.messages.MessagesViewModel
import com.hamsafar.app.feature.messages.ImportantMessagesRepository
import com.hamsafar.app.feature.home.BaleHomeRepository
import com.hamsafar.app.feature.home.HomeViewModel
import com.hamsafar.app.feature.home.HomeRepository
import com.hamsafar.app.viewmodel.TaskViewModel
import com.hamsafar.app.viewmodel.ThemeViewModel

/** Single composition root. Sensitive local text and session metadata are encrypted before persistence. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: HamsafarDatabase = HamsafarDatabase.getInstance(appContext)
    val dataCipher: LocalDataCipher = AndroidKeystoreDataCipher()
    val telemetryRepository = TelemetryRepository(
        appContext,
        database.telemetryDao(),
        appContext.hamsafarDataStore,
        AndroidKeystoreDataCipher(alias = "hamsafar.telemetry.token.aes.v1")
    )
    val telemetryTracker = TelemetryTracker(telemetryRepository)

    // Auth metadata is encrypted locally now; the OTP verifier/UI is intentionally a later milestone.
    val authSessionRepository: AuthSessionRepository =
        DataStoreAuthSessionRepository(
            appContext.hamsafarDataStore,
            AndroidKeystoreDataCipher(alias = "hamsafar.auth.session.aes.v1")
        )
    val authSessionPolicy = AuthSessionPolicy()
    val evaluateAuthSession = EvaluateAuthSession(authSessionRepository, authSessionPolicy)
    val recordOtpVerification = RecordOtpVerification(authSessionRepository)
    val recordValidSessionActivity =
        RecordValidSessionActivity(authSessionRepository, evaluateAuthSession)

    val taskRepository: TaskRepository = RoomTaskRepository(database, dataCipher)
    private val roomConversationRepository =
        RoomConversationRepository(database.conversationDao(), dataCipher)
    val conversationRepository: ConversationRepository = roomConversationRepository
    val conversationSummaryRepository: ConversationSummaryRepository = roomConversationRepository
    val userMemoryRepository: UserMemoryRepository =
        RoomUserMemoryRepository(database.memoryDao(), dataCipher)
    val baleSyncRepository: BaleSyncRepository = RoomBaleSyncRepository(database.baleSyncDao(), dataCipher)
    val baleSyncCoordinator = BaleSyncCoordinator()

    // Connector state contains no credentials or message content; metadata is encrypted at rest.
    val pluginConnectionRepository: PluginConnectionRepository = DataStorePluginConnectionRepository(
        appContext.hamsafarDataStore,
        AndroidKeystoreDataCipher(alias = "hamsafar.plugin.connection.aes.v1")
    )

    val observeTasks = ObserveTasks(taskRepository)
    val observePendingTaskCount = ObservePendingTaskCount(taskRepository)
    val saveTask = SaveTask(taskRepository)
    val confirmPlannerProposal = ConfirmPlannerProposal(saveTask)
    val toggleTask = ToggleTask(saveTask)
    val deleteTask = DeleteTask(taskRepository)
    val setGoogleEventId = SetGoogleEventId(taskRepository)
    val loadPendingReminders = LoadPendingReminders(taskRepository)

    val reminderScheduler: TaskReminderScheduler = AndroidTaskReminderScheduler(appContext)

    val calendarSession: CalendarSession = GoogleCalendarSession()
    val calendarRepository: CalendarRepository = GoogleCalendarRepository(GoogleCalendarApi())
    val loadCalendarEvents = LoadCalendarEvents(calendarRepository)
    val syncTasksWithCalendar = SyncTasksWithCalendar(calendarRepository, setGoogleEventId)

    /** Provider-neutral gateway. The current Arvan adapter can later be replaced by a private proxy or local model. */
    val aiProviderConfig: AiProviderConfig = AiProviderConfig.current
    val chatCompletionGateway: ChatCompletionGateway = ArvanCloudChatCompletionsClient(aiProviderConfig)
    val baleMessageAnalyzer: BaleMessageAnalyzer = ArvanBaleMessageAnalyzer(chatCompletionGateway)
    /** Reads one explicitly authorized chat's temporary Room queue to answer a targeted question. */
    val baleChatQueryAnalyzer: ArvanBaleChatQueryAnalyzer = ArvanBaleChatQueryAnalyzer(chatCompletionGateway)

    /** Keep deterministic local behavior until the developer explicitly enables a valid AIaaS debug config. */
    val assistantEngine: AssistantEngine = if (aiProviderConfig.isConfigured) {
        ArvanAssistantEngine(chatCompletionGateway)
    } else {
        RuleBasedAssistantEngine()
    }
    val conversationSummarizer: ConversationSummarizer = ExtractiveConversationSummarizer()
    val generateConversationSummary = GenerateConversationSummary(
        conversationRepository,
        conversationSummaryRepository,
        conversationSummarizer
    )
    val attachConversationSummary = AttachConversationSummary(conversationSummaryRepository)
    val processAssistantMessage = ProcessAssistantMessage(
        engine = assistantEngine,
        conversations = conversationRepository,
        userMemory = userMemoryRepository,
        conversationSummaries = conversationSummaryRepository,
        baleSyncRepository = baleSyncRepository,
        pluginConnectionRepository = pluginConnectionRepository,
        taskRepository = taskRepository,
        calendarSession = calendarSession,
        aiProviderConfigured = aiProviderConfig.isConfigured,
        baleCloudAnalysisEnabled = aiProviderConfig.canAnalyzeBaleMessages
    )
    // Provider-neutral streaming boundary; current Arvan completion is progressively rendered.
    val llmEngine: LlmEngine = ProcessAssistantLlmEngine(processAssistantMessage)

    val themeRepository: ThemeRepository = DataStoreThemeRepository(appContext)
    val observeSelectedTheme = ObserveSelectedTheme(themeRepository)
    val saveSelectedTheme = SaveSelectedTheme(themeRepository)

    val observeConversations = ObserveConversations(conversationRepository)
    val loadConversationPage = LoadConversationPage(conversationRepository)
    val getConversation = GetConversation(conversationRepository)
    val getLatestConversation = GetLatestConversation(conversationRepository)
    val loadOlderConversationMessages = LoadOlderConversationMessages(conversationRepository)
    val setConversationPinned = SetConversationPinned(conversationRepository)
    val renameConversation = RenameConversation(conversationRepository)
    val deleteConversation = DeleteConversation(conversationRepository)
    val observeConversationMessages = ObserveConversationMessages(conversationRepository)
    val saveConversation = SaveConversation(conversationRepository)
    val saveChatMessage = SaveChatMessage(conversationRepository)

    val observeUserPreferences = ObserveUserPreferences(userMemoryRepository)
    val observeMemoryFacts = ObserveMemoryFacts(userMemoryRepository)
    val saveUserPreference = SaveUserPreference(userMemoryRepository)
    val saveMemoryFact = SaveMemoryFact(userMemoryRepository)
    val setMemoryFactEnabled = SetMemoryFactEnabled(userMemoryRepository)
    val setPreferenceEnabled = SetPreferenceEnabled(userMemoryRepository)
    val deleteMemoryFact = DeleteMemoryFact(userMemoryRepository)
    val deleteUserPreference = DeleteUserPreference(userMemoryRepository)
    val clearUserMemory = ClearUserMemory(userMemoryRepository)
    val deleteConversationHistory = DeleteConversationHistory(conversationRepository)

    val taskViewModelFactory: ViewModelFactory<TaskViewModel> = ViewModelFactory {
        TaskViewModel(
            observeTasks = observeTasks,
            observePendingTaskCount = observePendingTaskCount,
            saveTask = saveTask,
            toggleTask = toggleTask,
            deleteTask = deleteTask,
            setGoogleEventIdUseCase = setGoogleEventId,
            confirmPlannerProposal = confirmPlannerProposal,
            reminderScheduler = reminderScheduler
        )
    }

    val plannerViewModelFactory: ViewModelFactory<PlannerViewModel> = ViewModelFactory {
        PlannerViewModel(
            processAssistantMessage = processAssistantMessage,
            observeMessages = observeConversationMessages,
            getConversation = getConversation,
            getLatestConversation = getLatestConversation,
            loadOlderMessagesPage = loadOlderConversationMessages,
            saveConversation = saveConversation,
            saveChatMessage = saveChatMessage,
            baleSyncCoordinator = baleSyncCoordinator,
            chatInteractions = roomConversationRepository,
            llmEngine = llmEngine
        )
    }

    /** Dedicated planner conversation namespace; it never reuses the general assistant chat. */
    val plannerChatViewModelFactory: ViewModelFactory<PlannerViewModel> = ViewModelFactory {
        PlannerViewModel(
            processAssistantMessage = processAssistantMessage,
            observeMessages = observeConversationMessages,
            getConversation = getConversation,
            getLatestConversation = getLatestConversation,
            loadOlderMessagesPage = loadOlderConversationMessages,
            saveConversation = saveConversation,
            saveChatMessage = saveChatMessage,
            baleSyncCoordinator = baleSyncCoordinator,
            chatInteractions = roomConversationRepository,
            llmEngine = llmEngine,
            assistantMode = AssistantMode.PLANNER,
            conversationIdPrefix = "planner_"
        )
    }

    val memoryViewModelFactory: ViewModelFactory<MemoryViewModel> = ViewModelFactory {
        MemoryViewModel(
            observePreferences = observeUserPreferences,
            observeFacts = observeMemoryFacts,
            savePreference = saveUserPreference,
            saveFact = saveMemoryFact,
            setFactEnabled = setMemoryFactEnabled,
            setPreferenceEnabled = setPreferenceEnabled,
            deleteFact = deleteMemoryFact,
            deletePreference = deleteUserPreference,
            clearAll = clearUserMemory,
                deleteConversationHistory = deleteConversationHistory
        )
    }

    val conversationHistoryViewModelFactory: ViewModelFactory<ConversationHistoryViewModel> = ViewModelFactory {
        ConversationHistoryViewModel(
            observeConversations = observeConversations,
            loadPage = loadConversationPage,
            setPinned = setConversationPinned,
            renameConversation = renameConversation,
            deleteConversation = deleteConversation,
            generateSummary = generateConversationSummary,
            attachSummary = attachConversationSummary
        )
    }


    // Connector pilot: only local status metadata is encrypted here. Web auth cookies stay in
    // the Bale-only AndroidX WebView profile and are never exported to app storage.
    val baleWebProfileManager = BaleWebProfileManager()
    val baleChatSelectionViewModelFactory = ViewModelFactory {
        BaleChatSelectionViewModel(
            repository = baleSyncRepository,
            telemetryTracker = telemetryTracker,
            onNewMessagesSaved = {
                // Batch refreshes schedule one analyzer after all WebView captures complete;
                // standalone chat opens still enqueue analysis immediately.
                if (baleSyncCoordinator.activeRequest.value == null) {
                    BaleAiAnalysisScheduler.scheduleNow(appContext)
                }
            }
        )
    }
    val baleConnectionViewModelFactory: ViewModelFactory<BaleConnectionViewModel> = ViewModelFactory {
        BaleConnectionViewModel(pluginConnectionRepository, baleWebProfileManager)
    }

    /** The user's foreground use of Hamsafar refreshes the local seven-day Bale session window. */
    suspend fun recordBaleAppActivity(nowMillis: Long = System.currentTimeMillis()) {
        val current = pluginConnectionRepository.get("bale") ?: return
        if (com.hamsafar.app.domain.plugins.PluginSessionPolicy.isExpired(
                current.lastActivityAtMillis,
                nowMillis
            )
        ) {
            baleWebProfileManager.clearProfile()
            pluginConnectionRepository.clear("bale")
        } else {
            pluginConnectionRepository.save(current.copy(lastActivityAtMillis = nowMillis))
        }
    }

    val scanRepository: ScanRepository = AndroidScanRepository(appContext)
    val scanViewModelFactory: ViewModelFactory<ScanViewModel> = ViewModelFactory {
        ScanViewModel(scanRepository)
    }

    val calendarViewModelFactory: ViewModelFactory<CalendarViewModel> = ViewModelFactory {
        CalendarViewModel(
            loadCalendarEvents = loadCalendarEvents,
            syncTasksWithCalendar = syncTasksWithCalendar,
            calendarSession = calendarSession
        )
    }

    val themeViewModelFactory: ViewModelFactory<ThemeViewModel> = ViewModelFactory {
        ThemeViewModel(
            observeSelectedTheme = observeSelectedTheme,
            saveSelectedTheme = saveSelectedTheme
        )
    }

    // Home and Important Messages now observe selected Bale insights; settings and the plugin
    // catalogue retain their mock-backed interfaces until those modules are implemented.
    val homeRepository: HomeRepository = BaleHomeRepository(baleSyncRepository)
    val homeViewModelFactory: ViewModelFactory<HomeViewModel> = ViewModelFactory {
        HomeViewModel(homeRepository)
    }

    val messagesRepository: ImportantMessagesRepository = BaleImportantMessagesRepository(baleSyncRepository)
    val messagesViewModelFactory: ViewModelFactory<MessagesViewModel> = ViewModelFactory {
        MessagesViewModel(messagesRepository)
    }

    val pluginsCatalogRepository: PluginsCatalogRepository = MockPluginsCatalogRepository()
    val pluginsViewModelFactory: ViewModelFactory<PluginsViewModel> = ViewModelFactory {
        PluginsViewModel(pluginsCatalogRepository)
    }

    val settingsRepository: SettingsRepository = MockSettingsRepository()
    val settingsViewModelFactory: ViewModelFactory<SettingsViewModel> = ViewModelFactory {
        SettingsViewModel(settingsRepository)
    }

}
