package app.hamsafar.android

import android.app.Application
import androidx.work.Configuration
import app.hamsafar.android.feature.scanner.ScannerWorkerFactory

/**
 * Application entry point and WorkManager configuration provider
 * (Phase 7 final integration). The composition root lives in :app:
 * [DefaultHamsafarAppContainer] builds the Room database (with the
 * Scanner v1→v2 migration registered) and the Room-backed Scanner
 * store/worker dependencies. WorkManager is custom-configured via
 * [Configuration.Provider] (default initializer disabled in the
 * manifest) so [ScannerWorkerFactory] receives real dependencies.
 */
class HamsafarApplication : Application(), Configuration.Provider {

    val container: DefaultHamsafarAppContainer by lazy { DefaultHamsafarAppContainer(this) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(ScannerWorkerFactory(container.scannerDependencies))
            .build()
}
