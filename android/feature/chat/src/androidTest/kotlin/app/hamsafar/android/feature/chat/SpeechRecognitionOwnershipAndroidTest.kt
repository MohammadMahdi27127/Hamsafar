package app.hamsafar.android.feature.chat

import android.Manifest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Shared-engine session ownership (Stage 3): multiple recognition surfaces
 * share one engine; a second simultaneous request gets BUSY; cancelling one
 * session never affects another; a later session works again.
 *
 * Uses a deterministic fake engine to exercise the controller's ownership
 * logic; the real engine/APK behaviour is covered by the app-module Tyni
 * runtime tests.
 */
@RunWith(AndroidJUnit4::class)
class SpeechRecognitionOwnershipAndroidTest {

    private lateinit var context: Context

    @Before
    fun grantMicrophone() {
        context = ApplicationProvider.getApplicationContext()
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.RECORD_AUDIO,
        )
    }

    private class FakeEngine : SpeechToTextEngine {
        val starts = AtomicInteger(0)
        val cancels = AtomicInteger(0)
        val stops = AtomicInteger(0)
        val releases = AtomicInteger(0)
        val busy = AtomicBoolean(false)
        var lastCallbacks: AsrRecognitionCallbacks? = null

        override val status: SpeechEngineStatus = SpeechEngineStatus.Ready

        override fun start(localeTag: String, callbacks: AsrRecognitionCallbacks): Boolean {
            if (!busy.compareAndSet(false, true)) return false
            starts.incrementAndGet()
            lastCallbacks = callbacks
            callbacks.onListening()
            return true
        }

        override fun stop() {
            stops.incrementAndGet()
            val callbacks = lastCallbacks ?: return
            busy.set(false)
            callbacks.onFinal("پیام تست")
        }

        override fun cancel() {
            cancels.incrementAndGet()
            busy.set(false)
        }

        override fun release() {
            releases.incrementAndGet()
            busy.set(false)
        }
    }

    @Test
    fun secondSimultaneousSessionGetsBusyWhileFirstKeepsOwnership() {
        val engine = FakeEngine()
        val first = SpeechRecognitionController(context, engine)
        val second = SpeechRecognitionController(context, engine)
        val firstErrors = mutableListOf<SpeechRecognitionError>()
        val secondErrors = mutableListOf<SpeechRecognitionError>()
        try {
            first.onError = { firstErrors += it }
            second.onError = { secondErrors += it }

            first.start()
            second.start()

            assertEquals(1, engine.starts.get())
            assertTrue(secondErrors.contains(SpeechRecognitionError.BUSY))
            assertTrue(firstErrors.isEmpty())

            // Cancelling the surface that never acquired a session must not
            // stop the owner's capture.
            val cancelsBefore = engine.cancels.get()
            second.cancel()
            assertEquals(cancelsBefore, engine.cancels.get())
            assertEquals(0, engine.stops.get())
        } finally {
            first.release()
            second.release()
        }
    }

    @Test
    fun cancellationReleasesOnlyTheCallersSessionAndLaterSessionsWork() {
        val engine = FakeEngine()
        val first = SpeechRecognitionController(context, engine)
        try {
            first.start()
            assertTrue(engine.busy.get())
            first.stop()
            // stop() asks the engine to finish; the engine reports a final
            // result and becomes free again.
            assertFalse(engine.busy.get())
            assertEquals(1, engine.stops.get())

            // A new session on the same shared engine works afterwards.
            first.start()
            assertEquals(2, engine.starts.get())
        } finally {
            first.release()
        }
    }

    @Test
    fun cancelSuppressesFinalResultAndNeverSubmitsText() {
        val engine = FakeEngine()
        val controller = SpeechRecognitionController(context, engine)
        val finals = mutableListOf<String>()
        try {
            controller.onFinalResult = { finals += it }
            controller.start()
            controller.cancel()
            // A late final callback from the old session must be ignored.
            engine.lastCallbacks?.onFinal("پیام دیررس")
            assertTrue(finals.isEmpty())
            assertEquals(1, engine.cancels.get())
            assertFalse(engine.busy.get())
        } finally {
            controller.release()
        }
    }

    @Test
    fun partialCallbacksNeverProduceFinalSubmission() {
        val engine = FakeEngine()
        val controller = SpeechRecognitionController(context, engine)
        val partials = mutableListOf<String>()
        val finals = mutableListOf<String>()
        try {
            controller.onPartialResult = { partials += it }
            controller.onFinalResult = { finals += it }
            controller.start()
            engine.lastCallbacks?.onPartial("سلام")
            engine.lastCallbacks?.onPartial("سلام دنیا")
            assertTrue(finals.isEmpty())
            assertEquals(listOf("سلام", "سلام دنیا"), partials)
        } finally {
            controller.cancel()
            controller.release()
        }
    }

    @Test
    fun finalTranscriptIsDeliveredExactlyOnce() {
        val engine = FakeEngine()
        val controller = SpeechRecognitionController(context, engine)
        val finals = mutableListOf<String>()
        val done = CountDownLatch(1)
        try {
            controller.onFinalResult = { finals += it; done.countDown() }
            controller.start()
            controller.stop()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("پیام تست"), finals)
        } finally {
            controller.release()
        }
    }
}
