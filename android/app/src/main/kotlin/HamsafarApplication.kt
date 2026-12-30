package app.hamsafar.android

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.hamsafar.android.feature.scanner.ScannerWorkerFactory
import app.hamsafar.android.feature.sms.SmsRuntime
import app.hamsafar.android.feature.sms.SmsWorkerFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/**
 * Application entry point and WorkManager configuration provider.
 * The composition root lives in :app: [DefaultHamsafarAppContainer] builds
 * the Room database and the backend transport/session graph. Session
 * bootstrap runs off the main thread at startup; failures leave features
 * fully usable offline. WorkManager is custom-configured via
 * [Configuration.Provider] (default initializer disabled in the manifest)
 * so the scanner and SMS worker factories receive real dependencies.
 */
class HamsafarApplication : Application(), Configuration.Provider {

    val container: DefaultHamsafarAppContainer by lazy { DefaultHamsafarAppContainer(this) }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Make SMS dependencies available to the broadcast receiver Android
        // instantiates itself (SmsIngestReceiver) before any broadcast arrives.
        SmsRuntime.dependencies = container.smsDependencies

        // Trigger SMS recovery for the currently isolated owner profile.
        app.hamsafar.android.feature.sms.SmsScheduler.enqueueRecovery(
            this,
            container.smsDependencies.currentOwnerKey(),
        )
        app.hamsafar.android.feature.sms.SmsScheduler.enqueuePeriodicRecovery(
            this,
            container.smsDependencies.currentOwnerKey(),
        )

        val sessionManager = container.sessionManager
        // Device actions use authenticated database polling. Polling is
        // deliberately scoped to an installed/registered device and only
        // dispatches through the shared LocalToolRuntime.
        applicationScope.launch {
            while (true) {
                val receiver = container.deviceActionReceiver
                if (receiver != null) {
                    runCatching {
                        when (val polled = receiver.poll()) {
                            is app.hamsafar.android.core.common.AppResult.Success ->
                                polled.value.actions.forEach { action -> receiver.receive(action) }
                            is app.hamsafar.android.core.common.AppResult.Failure -> Unit
                        }
                    }
                }
                delay(5_000L)
            }
        }

        if (sessionManager != null) {
            sessionManager.addAccountScopeListener { previousOwnerKey, currentOwnerKey ->
                applicationScope.launch {
                    runCatching {
                        container.onSmsAccountScopeChanged(previousOwnerKey, currentOwnerKey)
                    }
                    runCatching {
                        container.onAgentRunAccountScopeChanged(previousOwnerKey, currentOwnerKey)
                    }
                    // After account scope settles, log outstanding runs at debug level so the
                    // next UI render (History) can surface them. No network call here; each
                    // conversation triggers recovery when opened or when ChatScreen resumes.
                    runCatching {
                        val outstanding = container.outstandingRunConversationIds()
                        if (outstanding.isNotEmpty()) {
                            android.util.Log.d(
                                "HamsafarAgent",
                                "outstanding_runs_at_scope_change count=${outstanding.size}"
                            )
                        }
                    }
                }
            }
            applicationScope.launch {
                runCatching { sessionManager.ensureSession() }
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                DelegatingWorkerFactory(
                    listOf(
                        ScannerWorkerFactory(container.scannerDependencies),
                        SmsWorkerFactory(container.smsDependencies),
                    ),
                ),
            )
            .build()
}

/** Dispatches worker creation to the first delegate that recognises the class. */
private class DelegatingWorkerFactory(
    private val delegates: List<WorkerFactory>,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? {
        for (delegate in delegates) {
            val worker = delegate.createWorker(appContext, workerClassName, workerParameters)
            if (worker != null) return worker
        }
        return null
    }
}
