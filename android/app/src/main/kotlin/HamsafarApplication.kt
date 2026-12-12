package app.hamsafar.android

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
