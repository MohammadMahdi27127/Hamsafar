// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

import android.app.Application

/**
 * Application entry point (Appendix D, composition root lives in :app).
 * Foundation only: no DI graph, WorkManager, or feature wiring is started
 * here — Hilt/module bindings land once versions + namespace are finalised.
 */
class HamsafarApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Deferred: build the composition root (AppContainer) here.
    }
}
