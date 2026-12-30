package app.hamsafar.android
import app.hamsafar.android.core.common.HamsafarClock
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.toolruntime.ToolRuntime
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.voice.VoiceConversationGateway
import app.hamsafar.android.feature.planner.PlannerController
import app.hamsafar.android.feature.planner.PlannerLocalStore
import app.hamsafar.android.feature.planner.PlannerRepository
import app.hamsafar.android.feature.scanner.ScannerController
import app.hamsafar.android.feature.scanner.ScannerDependencies
import app.hamsafar.android.feature.scanner.ScannerLocalStore

/**
 * Application-level DI boundary (composition root interface).
 * :app owns concrete bindings; features/core never construct their own
 * graph. Manual DI (no framework) — `DefaultHamsafarAppContainer`
 * in :app provides the bindings; WorkManager/Room wiring for the
 * Scanner feature is part of Phase 7 final integration.
 */
interface HamsafarAppContainer {
    val clock: HamsafarClock

    /** Current local account isolation key (single-device local
     *  account until the B-12 auth strategy resolves real sessions). */
    val scannerOwnerKey: String

    /** Per-account Scanner store factory (Room-backed in production). */
    val scannerStoreFactory: (ownerKey: String) -> ScannerLocalStore

    /** Dependencies handed to `ScannerWorkerFactory` for WorkManager. */
    val scannerDependencies: ScannerDependencies

    /** UI controller bound to the current account's store. */
    val scannerController: ScannerController

    /** Production Room-backed Planner store (single local account). */
    val plannerStore: PlannerLocalStore

    /** Planner repository; transport stays null until B-12 lands. */
    val plannerRepository: PlannerRepository

    /** UI controller over [plannerRepository] + [plannerStore]. */
    val plannerController: PlannerController

    /** Provider-neutral chat boundary backed by the authenticated backlog/agent API. */
    val chatCompletionProvider: ChatCompletionProvider

    /** Chat repository over the provider-neutral chat completion boundary. */
    val chatRepository: ChatRepository

    /** Voice input adapter over the same Central Agent flow. */
    val voiceConversationGateway: VoiceConversationGateway

    /** Single locally registered Android tool runtime; no parallel registry is created. */
    val localToolRuntime: ToolRuntime
}
