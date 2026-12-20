package app.hamsafar.android

import android.app.Application
import androidx.work.Configuration
import app.hamsafar.android.feature.scanner.ScannerWorkerFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point and WorkManager configuration provider.
 * The composition root lives in :app: [DefaultHamsafarAppContainer] builds
 * the Room database and the backend transport/session graph. Session
 * bootstrap runs off the main thread at startup; failures leave features
 * fully usable offline. WorkManager is custom-configured via
 * [Configuration.Provider] (default initializer disabled in the manifest)
 * so [ScannerWorkerFactory] receives real dependencies.
 */
class HamsafarApplication : Application(), Configuration.Provider {

    val container: DefaultHamsafarAppContainer by lazy { DefaultHamsafarAppContainer(this) }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val sessionManager = container.sessionManager ?: return
        applicationScope.launch {
            runCatching { sessionManager.ensureSession() }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(ScannerWorkerFactory(container.scannerDependencies))
            .build()
}
