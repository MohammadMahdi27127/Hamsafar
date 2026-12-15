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
import app.hamsafar.android.core.model.DeviceId
import app.hamsafar.android.core.network.ArvanChatCompletionProvider
import app.hamsafar.android.core.network.ArvanDirectConfig
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.UnavailableChatCompletionProvider
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.chat.AttachmentRepository
import app.hamsafar.android.feature.chat.ConversationRepository
import app.hamsafar.android.feature.planner.PlannerController
import app.hamsafar.android.feature.calendar.LocalCalendarRepository
import app.hamsafar.android.feature.planner.PlannerLocalStore
import app.hamsafar.android.feature.planner.PlannerRepository
import app.hamsafar.android.feature.planner.RoomPlannerLocalStore
import app.hamsafar.android.feature.scanner.AndroidAppPermissionsCollector
import app.hamsafar.android.feature.scanner.AndroidDeviceInfoCollector
import app.hamsafar.android.feature.scanner.AndroidInstalledAppsCollector
import app.hamsafar.android.feature.scanner.AndroidMediaFilesCollector
import app.hamsafar.android.feature.scanner.AndroidMemoryCollector
import app.hamsafar.android.feature.scanner.AndroidSecurityCollector
import app.hamsafar.android.feature.scanner.AndroidStorageCollector
import app.hamsafar.android.feature.scanner.AndroidUsageStatsCollector
import app.hamsafar.android.feature.scanner.RoomScannerLocalStore
import app.hamsafar.android.feature.scanner.ScannerCollectors
import app.hamsafar.android.feature.scanner.ScannerController
import app.hamsafar.android.feature.scanner.ScannerDependencies
import app.hamsafar.android.feature.scanner.ScannerLocalStore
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
 * - Transport/device identity are deliberately not fabricated: no
 *   backend base URL or device registration exists in the app yet
 *   (B-12/B-06 pending), so sync stays deferred (results remain in
 *   the durable Room outbox) until identity/config land. Scans
 *   themselves are fully operational offline.
 */
class DefaultHamsafarAppContainer(context: Context) : HamsafarAppContainer {

    private val appContext: Context = context.applicationContext

    override val clock: HamsafarClock = HamsafarClock { System.currentTimeMillis() }

    /** Lazily built once; Room opens the file on first query. */
    val database: HamsafarDatabase by lazy {
        Room.databaseBuilder(appContext, HamsafarDatabase::class.java, DATABASE_NAME)
            .addMigrations(MIGRATION_1_2_SCANNER)
            .addMigrations(MIGRATION_2_3_CONVERSATIONS)
            .addMigrations(MIGRATION_3_4_ATTACHMENTS)
            .addMigrations(MIGRATION_4_5_QUESTION_ANSWERS)
            .addMigrations(MIGRATION_5_6_BOOKMARKED_CONVERSATIONS)
            .addMigrations(MIGRATION_6_7_CALENDAR_EVENTS)
            .build()
    }

    override val scannerOwnerKey: String = LOCAL_OWNER_KEY

    override val scannerStoreFactory: (String) -> ScannerLocalStore = { ownerKey ->
        RoomScannerLocalStore(database, ownerKey, clock)
    }

    override val scannerDependencies: ScannerDependencies = ScannerDependencies(
        collectorsFactory = { context ->
            ScannerCollectors(
                device = AndroidDeviceInfoCollector(context),
                memory = AndroidMemoryCollector(context),
                storage = AndroidStorageCollector(context),
                apps = AndroidInstalledAppsCollector(context),
                permissions = AndroidAppPermissionsCollector(context),
                usage = AndroidUsageStatsCollector(context),
                mediaFiles = AndroidMediaFilesCollector(context),
                security = AndroidSecurityCollector(context),
            )
        },
        storeFactory = scannerStoreFactory,
        transport = null,
        deviceIdProvider = { null },
        clockIso = { Instant.now().toString() },
        clock = clock,
    )

    override val scannerController: ScannerController =
        ScannerController(scannerStoreFactory(scannerOwnerKey))

    // Planner (Phase 2 integration): same production Room database, real
    // Room store. Transport is null until B-12 (auth strategy + device
    // registration) lands — per Phase 1 the repository then keeps local
    // task operations fully usable and reports remote_unavailable for
    // sync/proposal operations instead of pretending success. The
    // deviceId below is only a local correlation stamp inside outbox
    // rows (never transmitted while transport is null); it MUST be
    // replaced with the registered device id when B-12 is implemented.
    override val plannerStore: PlannerLocalStore = RoomPlannerLocalStore(database, clock)

    override val plannerRepository: PlannerRepository = PlannerRepository(
        store = plannerStore,
        transport = null,
        clock = clock,
        deviceId = DeviceId(LOCAL_DEVICE_STAMP),
        idFactory = { java.util.UUID.randomUUID().toString() },
    )

    override val plannerController: PlannerController =
        PlannerController(plannerRepository, plannerStore, clock)

    // Temporary direct-Arvan development bridge: constructed ONLY for
    // debug builds with the opt-in BuildConfig flag and non-blank key
    // (release builds always fail this check and stay unconfigured).
    // The key lives solely in BuildConfig of this local debug build;
    // it is extractable from the debug APK and must never be shipped.
    override val chatCompletionProvider: ChatCompletionProvider =
        if (BuildConfig.DEBUG && BuildConfig.DIRECT_AI_ENABLED &&
            BuildConfig.DIRECT_AI_API_KEY.isNotBlank()
        ) {
            ArvanChatCompletionProvider(
                ArvanDirectConfig(
                    baseUrl = BuildConfig.DIRECT_AI_BASE_URL,
                    apiKey = BuildConfig.DIRECT_AI_API_KEY,
                    model = BuildConfig.DIRECT_AI_MODEL,
                ),
            )
        } else {
            UnavailableChatCompletionProvider
        }

    override val chatRepository: ChatRepository = ChatRepository(chatCompletionProvider)

    // Local-first conversation history over the same production database.
    val conversationRepository: ConversationRepository =
        ConversationRepository(
            database.conversations(),
            clock = { clock.nowEpochMs() },
            questionAnswerDao = database.questionAnswers(),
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

    companion object {
        const val DATABASE_NAME = "hamsafar.db"

        /** Local isolation key until real account sessions exist (B-12). */
        const val LOCAL_OWNER_KEY = "local-account"

        /** Local-only outbox correlation stamp; NOT a registered device id. */
        const val LOCAL_DEVICE_STAMP = "local-unregistered"
    }
}
