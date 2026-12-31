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
import app.hamsafar.android.feature.voice.VoiceCompanionPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private val devicePollMutex = Mutex()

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
        // lifecycle-scoped: it runs while an app activity is visible or while
        // the explicitly enabled Voice Companion foreground service owns an
        // active session. A signed-in but idle/background process does not
        // keep a five-second network loop alive.
        var devicePollJob: Job? = null
        var startedActivityCount = 0
        var appInForeground = false

        fun voiceCompanionEnabled(): Boolean = getSharedPreferences(
            VoiceCompanionPreferences.PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        ).getBoolean("enabled", false)

        fun shouldPollDeviceActions(): Boolean = appInForeground || voiceCompanionEnabled()

        fun stopDevicePolling() {
            devicePollJob?.cancel()
            devicePollJob = null
        }

        fun restartDevicePolling() {
            stopDevicePolling()
            if (!shouldPollDeviceActions()) return
            devicePollJob = applicationScope.launch {
                val ownerAtStart = sessionManager?.currentAccountOwnerKey
                var consecutiveFailures = 0
                while (isActive && shouldPollDeviceActions()) {
                    val receiver = container.deviceActionReceiver
                    val session = sessionManager
                    // Polling is authenticated-device work. Do not hit the
                    // backend while signed out, before registration, after an
                    // account switch, or while another poll is running.
                    val stillSameOwner = session?.currentAccountOwnerKey == ownerAtStart
                    if (receiver != null && session != null && stillSameOwner &&
                        session.sessionState.value == app.hamsafar.android.core.network.SessionState.AUTHENTICATED &&
                        container.deviceIdentityStore.serverDeviceId()?.isNotBlank() == true
                    ) {
                        devicePollMutex.withLock {
                            if (!isActive || !shouldPollDeviceActions() ||
                                session.currentAccountOwnerKey != ownerAtStart
                            ) return@withLock
                            try {
                                when (val polled = receiver.poll()) {
                                    is app.hamsafar.android.core.common.AppResult.Success -> {
                                        consecutiveFailures = 0
                                        polled.value.actions.forEach { action ->
                                            try {
                                                receiver.receive(action)
                                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(6)
                                                // The durable receiver keeps the result retryable. Do not
                                                // terminate the polling loop because one action failed.
                                                android.util.Log.w(
                                                    "HamsafarDevicePoll",
                                                    "device action processing failed; retrying durably",
                                                    failure,
                                                )
                                            }
                                        }
                                    }
                                    is app.hamsafar.android.core.common.AppResult.Failure -> {
                                        consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(6)
                                        android.util.Log.w(
                                            "HamsafarDevicePoll",
                                            "device action poll failed code=${polled.error.code} retryable=${polled.error.retryable}",
                                        )
                                    }
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(6)
                                android.util.Log.w(
                                    "HamsafarDevicePoll",
                                    "device action poll raised an exception; backing off",
                                    failure,
                                )
                            }
                        }
                    }
                    // Network/server failures must not become a silent busy
                    // loop. The receiver's durable result state makes retries
                    // safe, so bounded exponential backoff is appropriate.
                    val delayMs = if (consecutiveFailures == 0) {
                        5_000L
                    } else {
                        (5_000L shl (consecutiveFailures - 1)).coerceAtMost(60_000L)
                    }
                    delay(delayMs)
                }
            }
        }

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: android.app.Activity) {
                startedActivityCount += 1
                appInForeground = true
                if (sessionManager?.sessionState?.value == app.hamsafar.android.core.network.SessionState.AUTHENTICATED) {
                    restartDevicePolling()
                }
            }

            override fun onActivityStopped(activity: android.app.Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                appInForeground = startedActivityCount > 0
                if (!shouldPollDeviceActions()) stopDevicePolling()
            }

            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })

        if (sessionManager != null) {
            sessionManager.addAccountScopeListener { previousOwnerKey, currentOwnerKey ->
                // Fence the long-lived voice gateway synchronously before any
                // account-scoped recovery or polling can start. This cancels
                // stale streams and invalidates their callbacks; the durable
                // namespace cleanup below remains account-specific.
                container.voiceConversationGateway.onAccountScopeChanged(currentOwnerKey)
                // The device-action receiver is process-lifetime state too: an
                // old account's pending permission prompt must never survive
                // into the newly selected account.
                container.deviceActionReceiver?.clearPendingForAccountChange()
                stopDevicePolling()
                if (currentOwnerKey != null) restartDevicePolling()
                applicationScope.launch {
                    runCatching {
                        container.onSmsAccountScopeChanged(previousOwnerKey, currentOwnerKey)
                    }
                    runCatching {
                        container.onAgentRunAccountScopeChanged(previousOwnerKey, currentOwnerKey)
                    }
                    // Phase 4: capability state belongs to the device of the
                    // authenticated account; report it once the scope settles.
                    if (currentOwnerKey != null) {
                        runCatching { container.deviceCapabilityReporter?.report() }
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
                if (sessionManager.sessionState.value == app.hamsafar.android.core.network.SessionState.AUTHENTICATED) {
                    restartDevicePolling()
                    // Cold start with an existing session: register this
                    // device's current capability state before any tool runs.
                    runCatching { container.deviceCapabilityReporter?.report() }
                }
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
