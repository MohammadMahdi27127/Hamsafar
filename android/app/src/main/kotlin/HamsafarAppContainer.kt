package app.hamsafar.android
import app.hamsafar.android.core.common.HamsafarClock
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
}
