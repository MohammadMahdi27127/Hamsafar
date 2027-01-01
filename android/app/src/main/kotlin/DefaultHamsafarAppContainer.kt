package app.hamsafar.android

import android.content.Context
import androidx.room.Room
import app.hamsafar.android.core.common.HamsafarClock
import app.hamsafar.android.core.database.HamsafarDatabase
import app.hamsafar.android.core.database.MIGRATION_1_2_SCANNER
import app.hamsafar.android.core.database.MIGRATION_2_3_CONVERSATIONS
import app.hamsafar.android.core.database.MIGRATION_3_4_ATTACHMENTS
import app.hamsafar.android.core.database.MIGRATION_4_5_QUESTION_ANSWERS
import app.hamsafar.android.core.database.MIGRATION_5_6_BOOKMARKED_CONVERSATIONS
import app.hamsafar.android.core.database.MIGRATION_6_7_CALENDAR_EVENTS
import app.hamsafar.android.core.database.MIGRATION_7_8_SMS
import app.hamsafar.android.core.database.MIGRATION_8_9_SMS
import app.hamsafar.android.core.database.MIGRATION_9_10_SMS
import app.hamsafar.android.core.model.DeviceId
import app.hamsafar.android.core.network.AuthenticatedApiTransport
import app.hamsafar.android.core.network.BackendChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.network.OkHttpHamsafarApiTransport
import app.hamsafar.android.core.network.SessionManager
import app.hamsafar.android.core.network.SharedPreferencesAgentRunStore
import app.hamsafar.android.core.network.SharedPreferencesVoiceConversationStore
import app.hamsafar.android.core.network.UnavailableChatCompletionProvider
import app.hamsafar.android.core.permissions.AndroidPermissionGateway
import app.hamsafar.android.core.permissions.SharedPreferencesPermissionAskLog
import app.hamsafar.android.core.toolruntime.DefaultToolRuntime
import app.hamsafar.android.core.toolruntime.ToolRuntime
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.security.KeystoreSecureTokenStore
import app.hamsafar.android.core.security.SecureTokenStore
import app.hamsafar.android.core.security.SharedPreferencesDeviceIdentityStore
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.chat.AttachmentRepository
import app.hamsafar.android.feature.chat.ConversationRepository
import app.hamsafar.android.feature.voice.VoiceConversationGateway
import app.hamsafar.android.feature.planner.PlannerController
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.feature.calendar.CalendarRepository
import app.hamsafar.android.feature.calendar.LocalCalendarRepository
import app.hamsafar.android.feature.planner.PlannerLocalStore
import app.hamsafar.android.feature.planner.PlannerRepository
import app.hamsafar.android.feature.planner.RoomPlannerLocalStore
import app.hamsafar.android.core.permissions.AndroidDeviceCapabilitySource
import app.hamsafar.android.feature.scanner.AndroidAppLauncher
import app.hamsafar.android.feature.scanner.AndroidAppPermissionsCollector
import app.hamsafar.android.feature.scanner.AndroidDeviceInfoCollector
import app.hamsafar.android.feature.scanner.AndroidInstalledAppsCollector
import app.hamsafar.android.feature.scanner.AndroidMediaFilesCollector
import app.hamsafar.android.feature.scanner.AndroidMemoryCollector
import app.hamsafar.android.feature.scanner.AndroidSecurityCollector
import app.hamsafar.android.feature.scanner.AndroidStorageCollector
import app.hamsafar.android.feature.scanner.AndroidUsageStatsCollector
import app.hamsafar.android.feature.scanner.AppLaunchTools
import app.hamsafar.android.feature.scanner.RoomScannerLocalStore
import app.hamsafar.android.feature.scanner.ScannerCollectors
import app.hamsafar.android.feature.scanner.ScannerController
import app.hamsafar.android.feature.scanner.ScannerDependencies
import app.hamsafar.android.feature.scanner.ScannerLocalStore
import app.hamsafar.android.feature.scanner.ScannerLocalTools
import app.hamsafar.android.feature.sms.ContentResolverSmsInboxSource
import app.hamsafar.android.feature.sms.SmsAccountBoundary
import app.hamsafar.android.feature.sms.SmsDependencies
import app.hamsafar.android.feature.sms.SmsMonitoringController
import app.hamsafar.android.feature.sms.SmsReadTools
import app.hamsafar.android.feature.sms.SmsScheduler
import java.time.Instant

/**
 * Manual-DI composition root (Phase 7 final integration). No DI
 * framework is introduced; :app constructs the concrete graph:
 *
 * - Room database built ONCE with [MIGRATION_1_2_SCANNER] registered
 *   (additive v1→v2; no destructive fallback anywhere).
 * - [RoomScannerLocalStore] per account key — the production store.
 *   The application never uses `InMemoryScannerLocalStore`.
 * - Android framework collectors assembled per [ScannerCollectors].
 * - Backend base URL comes from BuildConfig (local.properties) and is
 *   never hardcoded here. When configured, [OkHttpHamsafarApiTransport]
 *   is wrapped by [AuthenticatedApiTransport], which attaches the Bearer
 *   token and performs the single-flight 401 refresh. The server device
 *   id is supplied by the registered session; without a backend/session
 *   the transport is null and features keep working locally with remote
 *   operations reported as unavailable (nothing is sent unauthenticated).
 * - Token material lives only in the Keystore-backed [SecureTokenStore];
 *   installation/device ids live in [DeviceIdentityStore].
 */
class DefaultHamsafarAppContainer(context: Context) : HamsafarAppContainer {

    private val appContext: Context = context.applicationContext

    override val clock: HamsafarClock = HamsafarClock { System.currentTimeMillis() }

    private val backendBaseUrl: String = BuildConfig.BACKEND_BASE_URL.trim().trimEnd('/')

    private val baseApiTransport: HamsafarApiTransport? =
        if (backendBaseUrl.isBlank()) null else OkHttpHamsafarApiTransport(backendBaseUrl)

    val secureTokenStore: SecureTokenStore = KeystoreSecureTokenStore(appContext)

    val deviceIdentityStore: DeviceIdentityStore =
        SharedPreferencesDeviceIdentityStore(appContext)

    val sessionManager: SessionManager? = baseApiTransport?.let { transport ->
        SessionManager(
            baseTransport = transport,
            tokenStore = secureTokenStore,
            deviceIdentityStore = deviceIdentityStore,
            devAuthEnabled = BuildConfig.BACKEND_DEV_AUTH_ENABLED,
        )
    }

    /** Authenticated transport for feature repositories; null when no backend is configured. */
    val apiTransport: HamsafarApiTransport? = sessionManager?.let { session ->
        AuthenticatedApiTransport(baseApiTransport!!, session)
    }

    /**
     * Public authentication client using the base transport directly.
     * OTP endpoints do not require an access token; use this, not apiTransport.
     */
    val authApiClient: app.hamsafar.android.feature.auth.AuthApiClient? =
        baseApiTransport?.let { app.hamsafar.android.feature.auth.AuthApiClient(it) }

    /** Lazily built once; Room opens the file on first query. */
    val database: HamsafarDatabase by lazy {
        Room.databaseBuilder(appContext, HamsafarDatabase::class.java, DATABASE_NAME)
            .addMigrations(MIGRATION_1_2_SCANNER)
            .addMigrations(MIGRATION_2_3_CONVERSATIONS)
            .addMigrations(MIGRATION_3_4_ATTACHMENTS)
            .addMigrations(MIGRATION_4_5_QUESTION_ANSWERS)
            .addMigrations(MIGRATION_5_6_BOOKMARKED_CONVERSATIONS)
            .addMigrations(MIGRATION_6_7_CALENDAR_EVENTS)
            .addMigrations(MIGRATION_7_8_SMS)
            .addMigrations(MIGRATION_8_9_SMS)
            .addMigrations(MIGRATION_9_10_SMS)
            .build()
    }

    override val scannerOwnerKey: String = LOCAL_OWNER_KEY

    override val scannerStoreFactory: (String) -> ScannerLocalStore = { ownerKey ->
        RoomScannerLocalStore(database, ownerKey, clock)
    }

    private fun scannerCollectors(context: Context): ScannerCollectors = ScannerCollectors(
        device = AndroidDeviceInfoCollector(context),
        memory = AndroidMemoryCollector(context),
        storage = AndroidStorageCollector(context),
        apps = AndroidInstalledAppsCollector(context),
        permissions = AndroidAppPermissionsCollector(context),
        usage = AndroidUsageStatsCollector(context),
        mediaFiles = AndroidMediaFilesCollector(context),
        security = AndroidSecurityCollector(context),
    )

    override val scannerDependencies: ScannerDependencies = ScannerDependencies(
        collectorsFactory = ::scannerCollectors,
        storeFactory = scannerStoreFactory,
        transport = apiTransport,
        deviceIdProvider = { deviceIdentityStore.serverDeviceId() },
        clockIso = { Instant.now().toString() },
        clock = clock,
    )

    override val scannerController: ScannerController =
        ScannerController(scannerStoreFactory(scannerOwnerKey))

    // Planner: same production Room database, real Room store. The
    // authenticated transport is wired when a backend/session exists; the
    // provider yields the server-registered device id once available and
    // falls back to a local-only outbox stamp otherwise (never sent without
    // an authenticated session).
    override val plannerStore: PlannerLocalStore = RoomPlannerLocalStore(database, clock)

    private fun plannerDeviceId(): DeviceId =
        DeviceId(deviceIdentityStore.serverDeviceId() ?: LOCAL_DEVICE_STAMP)

    override val plannerRepository: PlannerRepository = PlannerRepository(
        store = plannerStore,
        transport = apiTransport,
        clock = clock,
        deviceId = plannerDeviceId(),
        idFactory = { java.util.UUID.randomUUID().toString() },
        deviceIdProvider = { plannerDeviceId() },
    )

    override val plannerController: PlannerController =
        PlannerController(plannerRepository, plannerStore, clock)

    // Chat goes through the authenticated backend Central Agent only. No AI
    // provider credentials or direct provider endpoint ever enter Android.
    // The run store is shared so sign-out/account-switch can wipe it.
    val agentRunStore: SharedPreferencesAgentRunStore =
        SharedPreferencesAgentRunStore(appContext) { sessionManager?.currentAccountOwnerKey }

    override val chatCompletionProvider: ChatCompletionProvider =
        apiTransport?.let {
            BackendChatCompletionProvider(
                transport = it,
                runStore = agentRunStore,
            )
        } ?: UnavailableChatCompletionProvider

    override val chatRepository: ChatRepository = ChatRepository(chatCompletionProvider)

    /** Durable, account-scoped active conversation identity for Voice Companion. */
    val voiceConversationStore: SharedPreferencesVoiceConversationStore =
        SharedPreferencesVoiceConversationStore(appContext) { sessionManager?.currentAccountOwnerKey }

    override val voiceConversationGateway: VoiceConversationGateway =
        ChatRepositoryVoiceGateway(
            chatRepository,
            conversationStore = voiceConversationStore,
            ownerKeyProvider = { sessionManager?.currentAccountOwnerKey },
        )

    /** Real local voice models. Profile data is encrypted and account-scoped. */
    val voiceProfileStore = app.hamsafar.android.feature.voice.KeystoreVoiceProfileStore(
        appContext,
        ownerKeyProvider = { sessionManager?.currentAccountOwnerKey },
    )
    val voiceSpeakerVerification = SherpaSpeakerVerificationEngine(appContext, voiceProfileStore)
    val voiceWakeWordEngine = SherpaOnnxWakeWordEngine.create(appContext)
    val voiceProfileEnrollment = TyniVoiceProfileEnrollment(appContext, voiceSpeakerVerification)

    /**
     * One app-owned local runtime for Android tools. Scanner, app-launch and
     * local-first SMS read executors are registered here with the shared
     * permission boundary; the Central Agent transport is intentionally not
     * faked when device delivery is unavailable.
     */
    override val localToolRuntime: ToolRuntime = DefaultToolRuntime(
        executors = buildList {
            addAll(
                ScannerLocalTools(
                    context = appContext,
                    collectors = scannerCollectors(appContext),
                    clockIso = { Instant.now().toString() },
                ).executors(),
            )
            addAll(
                AppLaunchTools(
                    launcher = AndroidAppLauncher(appContext),
                    clockIso = { Instant.now().toString() },
                ).executors(),
            )
            addAll(
                SmsReadTools(
                    source = ContentResolverSmsInboxSource(appContext),
                    clockIso = { Instant.now().toString() },
                ).executors(),
            )
        },
        permissions = AndroidPermissionGateway(appContext),
    )

    /** Authenticated polling receiver for backend-originated Android tools. */
    private val deviceActionExecutionStore: DeviceActionExecutionStore =
        SharedPreferencesDeviceActionExecutionStore(appContext) {
            sessionManager?.currentAccountOwnerKey ?: "signed-out"
        }

    private val androidPermissionGateway = AndroidPermissionGateway(appContext)

    /**
     * Phase 4 capability synchronization: local record of capabilities the
     * user has been asked about (kept distinct from "denied") plus the
     * authenticated reporter that publishes the states to the backend.
     */
    val permissionAskLog: SharedPreferencesPermissionAskLog =
        SharedPreferencesPermissionAskLog(appContext)

    private val androidDeviceCapabilitySource =
        AndroidDeviceCapabilitySource(appContext, permissionAskLog)

    val deviceCapabilityReporter: DeviceCapabilityReporter? = apiTransport?.let { transport ->
        DeviceCapabilityReporter(
            transport = transport,
            identityStore = deviceIdentityStore,
            capabilities = androidDeviceCapabilitySource,
        )
    }

    val deviceActionReceiver: DeviceActionReceiver? = apiTransport?.let { transport ->
        DeviceActionReceiver(
            transport = transport,
            identityStore = deviceIdentityStore,
            runtime = localToolRuntime,
            executionStore = deviceActionExecutionStore,
            permissionGateway = androidPermissionGateway,
        )
    }

    // Local-first conversation history over the same production database.
    val conversationRepository: ConversationRepository =
        ConversationRepository(
            database.conversations(),
            clock = { clock.nowEpochMs() },
            questionAnswerDao = database.questionAnswers(),
        )

    /** Backend-mediated Google Calendar client over the authenticated transport. */
    private val unavailableTransport: HamsafarApiTransport = object : HamsafarApiTransport {
        override suspend fun execute(request: ApiRequest): AppResult<app.hamsafar.android.core.network.ApiResponse> =
            AppResult.Failure(AppError("remote_unavailable", "No authenticated backend transport configured. Nothing was sent."))
    }

    val googleCalendarRepository: CalendarRepository = CalendarRepository(
        transport = apiTransport ?: unavailableTransport,
    )

    /** Backend-mediated Gmail client over the authenticated transport. */
    val gmailRepository: app.hamsafar.android.google.GmailRepository =
        app.hamsafar.android.google.GmailRepository(
            transport = apiTransport ?: unavailableTransport,
        )

    /** Shared single source of truth for Google, Gmail, and Calendar status. */
    val googleAccountsController: app.hamsafar.android.google.GoogleAccountsController =
        app.hamsafar.android.google.GoogleAccountsController(
            calendarRepository = googleCalendarRepository,
            gmailRepository = gmailRepository,
        )

    // Local attachment metadata (URI-only; no byte copies, no upload).
    val attachmentRepository: AttachmentRepository =
        AttachmentRepository(database.attachments())

    // Smart Calendar (local-first, offline): personal events from the
    // same production database; planner tasks are projected read-only
    // via plannerTasks() — no second task system is created.
    val localCalendarRepository: LocalCalendarRepository =
        LocalCalendarRepository(
            eventDao = database.calendarEvents(),
            taskDao = database.plannerTasks(),
            clock = { clock.nowEpochMs() },
        )

    // SMS intelligence (Phase 8): local-only. The store is the same
    // production Room database scoped to the authenticated local session
    // (isolated pre-auth profile when signed out). There is no remote endpoint
    // and raw bodies never leave the device.
    val smsDependencies: SmsDependencies = SmsDependencies(
        database = database,
        ownerKeyProvider = {
            sessionManager?.currentAccountOwnerKey ?: SmsDependencies.PREAUTH_OWNER_KEY
        },
        clockMs = { clock.nowEpochMs() },
        remoteTransport = apiTransport,
    )

    /** Local orchestration behind the SMS monitoring UI. */
    val smsController: SmsMonitoringController =
        SmsMonitoringController(smsDependencies, appContext)

    /**
     * Account-boundary reaction: cancel the previous owner's SMS work, clear
     * its posted SMS notifications, move isolated pre-auth records into the
     * first authenticated account once, and resume recovery for the new owner.
     */
    suspend fun onSmsAccountScopeChanged(previousOwnerKey: String?, currentOwnerKey: String?) {
        val transition = SmsAccountBoundary.plan(previousOwnerKey, currentOwnerKey) ?: return
        transition.cancelOwnerKeys.forEach { SmsScheduler.cancelOwnerWork(appContext, it) }
        smsDependencies.notifier(appContext).dismissAllSmsNotifications()

        if (transition.reconcilePreAuth) {
            smsDependencies.storeFor(transition.currentOwnerKey)
                .reconcilePreAuthData(transition.previousOwnerKey)
        }
        transition.enqueueRecoveryFor?.let { SmsScheduler.enqueueRecovery(appContext, it) }
    }

    /**
     * Account-boundary reaction for outstanding Agent runs. A cold-start
     * rebind (null → account) keeps this account's runs recoverable; a real
     * account switch or sign-out clears the store so one account's pending
     * run is never surfaced to another.
     */
    suspend fun onAgentRunAccountScopeChanged(previousOwnerKey: String?, currentOwnerKey: String?) {
        val switchedOrSignedOut = previousOwnerKey != null && previousOwnerKey != currentOwnerKey
        if (switchedOrSignedOut) {
            // The owner provider already reflects the new scope by the time
            // listeners run. Clear the *previous* namespace explicitly; using
            // clearAll()/clear() here would otherwise erase the new account's
            // state and leave the old account's state behind.
            agentRunStore.clearForOwner(previousOwnerKey)
            voiceConversationStore.clearForOwner(previousOwnerKey)
            googleAccountsController.resetOnSignOut()
        }
    }

    /**
     * Returns the conversation IDs that have a persisted outstanding run ref.
     * The UI (e.g. conversation History) can use this to surface a visual
     * indicator on conversations with an in-progress or pending-confirmation
     * Agent run, so the user can open one and trigger the lifecycle recovery.
     *
     * This never starts a run — it only reads the local store.
     */
    suspend fun outstandingRunConversationIds(): List<String> =
        agentRunStore.listConversationIds()

    companion object {
        const val DATABASE_NAME = "hamsafar.db"

        /** Local isolation key until real account sessions exist (B-12). */
        const val LOCAL_OWNER_KEY = "local-account"

        /** Local-only outbox correlation stamp; NOT a registered device id. */
        const val LOCAL_DEVICE_STAMP = "local-unregistered"
    }
}
