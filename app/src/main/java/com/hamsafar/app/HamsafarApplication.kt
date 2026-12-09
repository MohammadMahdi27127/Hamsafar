package com.hamsafar.app

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.hamsafar.app.app.AppContainer
import com.hamsafar.app.ai.BaleAiAnalysisScheduler
import com.hamsafar.app.diagnostics.LocalDiagnosticsRecorder

class HamsafarApplication : Application() {
    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var diagnostics: LocalDiagnosticsRecorder
        private set
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        diagnostics = LocalDiagnosticsRecorder(this)
        startupScope.launch {
            diagnostics.record("application_created", "lifecycle")
            // WorkManager initialization and disk metadata stay off the main thread.
            BaleAiAnalysisScheduler.schedule(this@HamsafarApplication)
        }
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Record only a sanitized exception class. Never persist stack traces or messages.
            runCatching {
                runBlocking(Dispatchers.IO) {
                    container.telemetryRepository.trackDiagnostic(
                        sessionId = "crash-${System.currentTimeMillis()}",
                        hub = "app",
                        source = "runtime",
                        code = "uncaught_${error.javaClass.simpleName}",
                        severity = "critical"
                    )
                }
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
