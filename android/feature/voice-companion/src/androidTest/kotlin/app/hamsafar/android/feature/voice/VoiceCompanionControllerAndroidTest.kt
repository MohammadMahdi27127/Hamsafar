package app.hamsafar.android.feature.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceCompanionControllerAndroidTest {
    private lateinit var controller: VoiceCompanionController
    private lateinit var recognizer: FakeRecognizer
    private lateinit var speech: FakeSpeech
    private lateinit var gateway: FakeGateway
    private lateinit var machine: VoiceCompanionStateMachine
    private lateinit var eligibility: AlwaysEligible
    private lateinit var service: FakeService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        recognizer = FakeRecognizer()
        speech = FakeSpeech()
        gateway = FakeGateway()
        machine = VoiceCompanionStateMachine()
        eligibility = AlwaysEligible()
        service = FakeService()
        controller = VoiceCompanionController(
            context = context,
            scope = CoroutineScope(Dispatchers.Unconfined),
            gateway = gateway,
            wakeWordEngine = AvailableWakeEngine(),
            speakerVerificationEngine = AvailableSpeakerEngine(),
            recognizer = recognizer,
            speech = speech,
            service = service,
            eligibility = eligibility,
            machine = machine,
            speechStartTimeoutMs = 50L,
        )
    }

    @After
    fun tearDown() = controller.destroy()

    @Test
    fun controllerPublishesOnlyMachineState_andMultipleSessionsFenceCallbacks() = runBlocking {
        controller.enable()
        assertEquals(VoiceCompanionPhase.ARMED, controller.state.value.phase)
        assertTrue(controller.state.value.enabled)

        controller.startExplicitTurn()
        val firstSession = controller.state.value.sessionId
        assertEquals(VoiceCompanionPhase.LISTENING, controller.state.value.phase)
        recognizer.emitPartial("سلام دنیا")
        assertEquals("سلام دنیا", controller.state.value.transcript)
        recognizer.emitFinal("امروز هوا خوبه")
        assertEquals(VoiceCompanionPhase.AGENT_PROCESSING, controller.state.value.phase)
        gateway.emit(VoiceConversationEvent.Delta("سلام دنیا"))
        assertEquals("سلام دنیا", controller.state.value.assistantText)

        controller.stop()
        assertEquals(VoiceCompanionPhase.STANDBY, controller.state.value.phase)
        assertFalse(machine.accepts(firstSession))

        controller.startExplicitTurn()
        val secondSession = controller.state.value.sessionId
        assertTrue(secondSession > firstSession)
        gateway.emit(VoiceConversationEvent.Delta("پیام کهنه"))
        assertEquals("", controller.state.value.assistantText)
    }

    @Test
    fun manualActivationWorksWhenWakeAndSpeakerModelsAreUnavailable() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manualService = FakeService()
        val manualRecognizer = FakeRecognizer()
        val manualController = VoiceCompanionController(
            context = context,
            scope = CoroutineScope(Dispatchers.Unconfined),
            gateway = FakeGateway(),
            recognizer = manualRecognizer,
            speech = FakeSpeech(),
            service = manualService,
            eligibility = AlwaysEligible(),
        )

        try {
            manualController.activateManually()
            try {
                withTimeout(2_000L) {
                    manualController.state.first { it.phase == VoiceCompanionPhase.LISTENING }
                }
            } catch (failure: Throwable) {
                throw AssertionError("manual activation stopped at ${manualController.state.value}", failure)
            }
            assertEquals(VoiceCompanionPhase.LISTENING, manualController.state.value.phase)
            assertTrue(manualService.active)
            assertTrue(manualRecognizer.active)
        } finally {
            manualController.destroy()
        }
    }

    @Test
    fun cancellationDuringAgentProcessingInvalidatesPendingEvents() = runBlocking {
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("سلام")
        val session = controller.state.value.sessionId
        controller.stop()
        gateway.emit(VoiceConversationEvent.Delta("این پیام نباید برسد"))
        assertFalse(machine.accepts(session))
        assertEquals(VoiceCompanionPhase.STANDBY, controller.state.value.phase)
        assertEquals("", controller.state.value.assistantText)
    }

    @Test
    fun synchronousSpeechCompletionReturnsControllerToStandby() = runBlocking {
        speech.completeSynchronously = true
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("سلام")
        gateway.emit(VoiceConversationEvent.Delta("سلام دنیا"))
        gateway.emit(VoiceConversationEvent.Completed)

        assertEquals(VoiceCompanionPhase.STANDBY, controller.state.value.phase)
        assertEquals("سلام دنیا", controller.state.value.assistantText)
    }

    @Test
    fun missingSpeechStartedCallbackFailsTheTurnInsteadOfHanging() = runBlocking {
        speech.neverStarts = true
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("سلام")
        gateway.emit(VoiceConversationEvent.Delta("سلام دنیا"))
        gateway.emit(VoiceConversationEvent.Completed)

        withTimeout(1_000L) {
            controller.state.first { it.phase == VoiceCompanionPhase.ERROR }
        }
        assertEquals("پخش پاسخ صوتی روی این دستگاه آغاز نشد.", controller.state.value.error)
    }

    @Test
    fun accountScopeChangeClearsActionablePendingConfirmation() = runBlocking {
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("پیام‌های جدیدم را بررسی کن")
        gateway.emit(
            VoiceConversationEvent.ConfirmationRequired(
                summary = "guarded@1 (android): {\"text\":\"secret\"}",
                pending = boundConfirmation(),
            ),
        )
        assertEquals(VoiceCompanionPhase.WAITING_CONFIRMATION, controller.state.value.phase)
        assertTrue(controller.state.value.pendingConfirmation?.isBound == true)

        // The authenticated account changed: the previous account's
        // confirmation must no longer be visible or actionable.
        controller.onAccountScopeChanged()

        val state = controller.state.value
        assertTrue(state.phase != VoiceCompanionPhase.WAITING_CONFIRMATION)
        assertEquals(null, state.pendingConfirmation)
        assertEquals(null, state.confirmationPrompt)
    }

    @Test
    fun failedApprovalKeepsTheExactConfirmationRetryable() = runBlocking {
        gateway.submitResult = VoiceConfirmationSubmission.NOT_DELIVERED
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("پیام‌های جدیدم را بررسی کن")
        gateway.emit(
            VoiceConversationEvent.ConfirmationRequired(
                summary = "guarded@1 (android): {\"text\":\"secret\"}",
                pending = boundConfirmation(),
            ),
        )
        val pendingBefore = controller.state.value.pendingConfirmation

        controller.confirmPendingAction()

        val state = controller.state.value
        assertEquals(VoiceCompanionPhase.WAITING_CONFIRMATION, state.phase)
        assertEquals(pendingBefore, state.pendingConfirmation)
        assertTrue(state.pendingConfirmation?.isBound == true)
        assertTrue(!state.error.isNullOrBlank())
        assertFalse(gateway.confirmCalls > 1)
    }

    @Test
    fun expiredApprovalIsReconciledAndClearedWhenNothingPending() = runBlocking {
        gateway.submitResult = VoiceConfirmationSubmission.CONFLICT
        gateway.recoverResult = VoiceRecoveryResult.None
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("پیام‌های جدیدم را بررسی کن")
        gateway.emit(
            VoiceConversationEvent.ConfirmationRequired(
                summary = "guarded@1 (android): {\"text\":\"secret\"}",
                pending = boundConfirmation(),
            ),
        )
        assertTrue(controller.state.value.pendingConfirmation?.isBound == true)

        controller.confirmPendingAction()

        val state = controller.state.value
        // The stale confirmation is no longer actionable and the user gets a
        // truthful Persian explanation; nothing was approved or executed.
        assertTrue(state.phase != VoiceCompanionPhase.WAITING_CONFIRMATION)
        assertEquals(null, state.pendingConfirmation)
        assertEquals(null, state.confirmationPrompt)
        assertTrue(state.presenceMessage.isNotBlank())
    }

    @Test
    fun expiredApprovalRestoresFreshBackendConfirmation() = runBlocking {
        gateway.submitResult = VoiceConfirmationSubmission.CONFLICT
        gateway.recoverResult = VoiceRecoveryResult.Confirmation(
            boundConfirmation().copy(token = "token-2"),
        )
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("پیام‌های جدیدم را بررسی کن")
        gateway.emit(
            VoiceConversationEvent.ConfirmationRequired(
                summary = "guarded@1 (android): {\"text\":\"secret\"}",
                pending = boundConfirmation(),
            ),
        )

        controller.confirmPendingAction()

        val state = controller.state.value
        assertEquals(VoiceCompanionPhase.WAITING_CONFIRMATION, state.phase)
        assertEquals("token-2", state.pendingConfirmation?.token)
        assertEquals("invocation-1", state.pendingConfirmation?.invocationId)
        assertTrue(!state.error.isNullOrBlank())
    }

    @Test
    fun unreachableRecoveryAfterConflictKeepsTheConfirmationActionable() = runBlocking {
        gateway.submitResult = VoiceConfirmationSubmission.CONFLICT
        gateway.recoverResult = VoiceRecoveryResult.Failure("offline", unreachable = true)
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("پیام‌های جدیدم را بررسی کن")
        gateway.emit(
            VoiceConversationEvent.ConfirmationRequired(
                summary = "guarded@1 (android): {\"text\":\"secret\"}",
                pending = boundConfirmation(),
            ),
        )
        val pendingBefore = controller.state.value.pendingConfirmation

        controller.confirmPendingAction()

        val state = controller.state.value
        assertEquals(VoiceCompanionPhase.WAITING_CONFIRMATION, state.phase)
        assertEquals(pendingBefore, state.pendingConfirmation)
        assertTrue(!state.error.isNullOrBlank())
    }

    @Test
    fun alreadyResolvedDecisionReconcilesToTheAuthoritativeReply() = runBlocking {
        gateway.submitResult = VoiceConfirmationSubmission.CONFLICT
        gateway.recoverResult = VoiceRecoveryResult.Reply("نتیجهٔ نهایی از سوی سرور")
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("پیام‌های جدیدم را بررسی کن")
        gateway.emit(
            VoiceConversationEvent.ConfirmationRequired(
                summary = "guarded@1 (android): {\"text\":\"secret\"}",
                pending = boundConfirmation(),
            ),
        )

        controller.confirmPendingAction()

        val state = controller.state.value
        assertEquals(null, state.pendingConfirmation)
        assertEquals(null, state.confirmationPrompt)
        assertEquals("نتیجهٔ نهایی از سوی سرور", state.assistantText)
    }

    @Test
    fun processRecreationRestoresOnlyTheAuthoritativePendingConfirmation() = runBlocking {
        gateway.recoverResult = VoiceRecoveryResult.Confirmation(boundConfirmation())
        controller.enable()
        // Fresh controller state after process recreation: ARMED/STANDBY.
        controller.recoverActiveRun()

        val state = controller.state.value
        assertEquals(VoiceCompanionPhase.WAITING_CONFIRMATION, state.phase)
        assertEquals("invocation-1", state.pendingConfirmation?.invocationId)
        assertTrue(state.pendingConfirmation?.isBound == true)
    }

    @Test
    fun serviceStartFailureIsSurfacedInStateAndAcknowledgeResets() = runBlocking {
        service.startFailure = IllegalStateException("سرویس Voice Companion شروع نشد.")
        controller.activateManually()

        val failed = controller.state.value
        assertEquals(VoiceCompanionPhase.ERROR, failed.phase)
        assertTrue(!failed.error.isNullOrBlank())

        controller.acknowledgeError()
        assertEquals(VoiceCompanionPhase.DISABLED, controller.state.value.phase)
        assertEquals(null, controller.state.value.error)
    }

    @Test
    fun retryAfterErrorReactivatesTheSameSessionFlow() = runBlocking {
        service.startFailure = IllegalStateException("boom")
        controller.activateManually()
        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)

        service.startFailure = null
        controller.retryAfterError()

        assertEquals(VoiceCompanionPhase.LISTENING, controller.state.value.phase)
        assertTrue(service.active)
        assertTrue(service.captureActive)
    }

    @Test
    fun frameFailureAfterServiceStartIsSurfacedAndStopsTheService() = runBlocking {
        service.frameFailure = IllegalStateException("نمای شناور در دسترس نیست.")
        controller.activateManually()

        val failed = controller.state.value
        assertEquals(VoiceCompanionPhase.ERROR, failed.phase)
        assertTrue(!failed.error.isNullOrBlank())
        // A failed frame must not leave an orphaned foreground service.
        assertEquals(false, service.active)
    }

    @Test
    fun speakingCanBeBargedInByStartingAnotherTurn() = runBlocking {
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("سلام")
        gateway.emit(VoiceConversationEvent.Delta("سلام دوباره"))
        gateway.emit(VoiceConversationEvent.Completed)
        assertEquals(VoiceCompanionPhase.SPEAKING, controller.state.value.phase)

        // The microphone button must interrupt the spoken answer and start a
        // new listening turn instead of silently doing nothing.
        controller.startExplicitTurn()

        assertEquals(VoiceCompanionPhase.LISTENING, controller.state.value.phase)
        assertTrue(service.captureActive)
    }

    private fun boundConfirmation() = VoicePendingConfirmation(
        runId = "run-1",
        conversationId = "conversation-1",
        invocationId = "invocation-1",
        confirmationId = "confirmation-1",
        boundInputHash = "hash-1",
        token = "token-1",
        summary = "guarded@1 (android): {\"text\":\"secret\"}",
        status = "awaiting_confirmation",
        confirmationStatus = "pending",
    )

    @Test
    fun cancellationDuringSpeechInvalidatesCompletionCallback() = runBlocking {
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitFinal("سلام")
        gateway.emit(VoiceConversationEvent.Delta("سلام دنیا"))
        gateway.emit(VoiceConversationEvent.Completed)
        assertEquals(VoiceCompanionPhase.SPEAKING, controller.state.value.phase)

        val speakingSession = controller.state.value.sessionId
        controller.stop()
        speech.finish()

        assertFalse(machine.accepts(speakingSession))
        assertEquals(VoiceCompanionPhase.STANDBY, controller.state.value.phase)
    }

    @Test
    fun revokingMicrophonePermissionStopsCaptureAndFailsClosed() {
        controller.enable()
        controller.startExplicitTurn()
        assertEquals(VoiceCompanionPhase.LISTENING, controller.state.value.phase)

        eligibility.microphonePermission = false
        controller.recheckEligibility()

        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)
        assertFalse(recognizer.active)
        assertFalse(service.active)
        assertEquals("اجازه میکروفون لغو شده است.", controller.state.value.error)
    }

    @Test
    fun stoppingBeforeEnableKeepsControllerDisabled() {
        controller.stop()
        assertEquals(VoiceCompanionPhase.DISABLED, controller.state.value.phase)
        assertFalse(controller.state.value.enabled)
    }

    @Test
    fun disableAndDestroyAreIdempotentAndCannotRearmClosedMachine() {
        controller.enable()
        controller.disable()
        controller.disable()
        controller.destroy()
        assertEquals(VoiceCompanionPhase.CLOSED, controller.state.value.phase)
        assertFalse(controller.state.value.enabled)
        controller.startExplicitTurn()
        assertEquals(VoiceCompanionPhase.CLOSED, controller.state.value.phase)
    }


    @Test
    fun permissionAndDeviceChecksFailBeforeServiceStartup() {
        eligibility.microphonePermission = false
        controller.enable()
        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)
        assertFalse(service.active)

        controller.disable()
        eligibility.microphonePermission = true
        eligibility.overlayPermission = false
        controller.enable()
        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)
        assertFalse(service.active)
    }

    @Test
    fun serviceStartupAndAudioFocusFailuresNeverPublishListening() {
        controller.enable()
        service.startFailure = IllegalStateException("startup denied")
        controller.startExplicitTurn()
        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)
        assertFalse(recognizer.active)

        service.startFailure = null
        controller.enable()
        service.captureFailure = IllegalStateException("focus denied")
        controller.startExplicitTurn()
        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)
        assertFalse(recognizer.active)
        assertFalse(service.active)
    }

    @Test
    fun actualAudioLevelFlowsThroughControllerAndCancellationClearsIt() {
        controller.enable()
        controller.startExplicitTurn()
        recognizer.emitLevel(0.82f)
        assertEquals(0.82f, controller.state.value.audioLevel, 0.001f)
        controller.stop()
        assertEquals(0f, controller.state.value.audioLevel, 0f)
        assertFalse(service.captureActive)
    }

    @Test
    fun serviceStopActionAndInterruptionReachControllerCleanup() {
        controller.enable()
        controller.startExplicitTurn()
        service.onServiceUnavailable("audio interrupted")
        assertEquals(VoiceCompanionPhase.ERROR, controller.state.value.phase)
        assertFalse(recognizer.active)
        assertFalse(service.captureActive)
        assertFalse(service.active)
    }

    private class AlwaysEligible : VoiceCompanionEligibility {
        var microphonePermission = true
        var notificationPermission = true
        var overlayPermission = true
        var unlocked = true
        override fun hasMicrophonePermission() = microphonePermission
        override fun hasNotificationPermission() = notificationPermission
        override fun hasOverlayPermission() = overlayPermission
        override fun isDeviceUnlocked() = unlocked
    }

    private class AvailableWakeEngine : WakeWordEngine {
        override val isAvailable = true
        override val availabilityMessage = "available"
        override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit) = Result.success(Unit)
        override fun stop() = Unit
    }

    private class AvailableSpeakerEngine : SpeakerVerificationEngine {
        override val isAvailable = true
        override val availabilityMessage = "available"
        override suspend fun verify(audio: ByteArray) = SpeakerVerificationResult.Verified
    }

    private class FakeRecognizer : VoiceSpeechRecognizer {
        var active = false
        override var onListening: () -> Unit = {}
        override var onAudioLevel: (Float) -> Unit = {}
        override var onPartialResult: (String) -> Unit = {}
        override var onFinalResult: (String) -> Unit = {}
        override var onError: (String) -> Unit = {}
        override fun start(): Boolean { active = true; onListening(); return true }
        override fun cancel() { active = false }
        override fun release() = Unit
        fun emitPartial(value: String) = onPartialResult(value)
        fun emitLevel(value: Float) = onAudioLevel(value)
        fun emitFinal(value: String) = onFinalResult(value)
    }

    private class FakeSpeech : VoiceSpeechSynthesizer {
        override var onStarted: () -> Unit = {}
        override var onDone: () -> Unit = {}
        override var onError: () -> Unit = {}
        var completeSynchronously = false
        var neverStarts = false
        override fun speak(text: String): Boolean {
            if (neverStarts) return true
            onStarted()
            if (completeSynchronously) onDone()
            return true
        }
        fun finish() = onDone()
        override fun stop() = Unit
        override fun release() = Unit
    }

    private class FakeService : VoiceCompanionServiceController {
        var active = false
        var captureActive = false
        var startFailure: Throwable? = null
        var captureFailure: Throwable? = null
        var frameFailure: Throwable? = null
        override var onStopRequested: () -> Unit = {}
        override var onServiceUnavailable: (String) -> Unit = {}
        override var onFrameCancelRequested: () -> Unit = {}
        override var onFrameDismissRequested: () -> Unit = {}
        override suspend fun start(): Result<Unit> {
            startFailure?.let { return Result.failure(it) }
            active = true
            return Result.success(Unit)
        }
        override fun showFrame(state: VoiceCompanionState): Result<Unit> =
            frameFailure?.let { Result.failure(it) } ?: Result.success(Unit)
        override fun updateFrameState(state: VoiceCompanionState) = Unit
        override fun dismissFrame() = Unit
        override fun beginAudioCapture(): Result<Unit> {
            captureFailure?.let { return Result.failure(it) }
            captureActive = true
            return Result.success(Unit)
        }
        override fun endAudioCapture() { captureActive = false }
        override fun stop() { active = false; captureActive = false }
    }

    private class FakeGateway : VoiceConversationGateway {
        private val events = MutableSharedFlow<VoiceConversationEvent>(extraBufferCapacity = 16)
        var submitResult: VoiceConfirmationSubmission = VoiceConfirmationSubmission.ACCEPTED
        var recoverResult: VoiceRecoveryResult = VoiceRecoveryResult.None
        var confirmCalls: Int = 0
        override fun streamResponse(transcript: String) = events
        override suspend fun submitConfirmation(approve: Boolean): VoiceConfirmationSubmission {
            confirmCalls += 1
            return submitResult
        }
        override suspend fun resolveConfirmation(approve: Boolean): Boolean =
            submitConfirmation(approve) == VoiceConfirmationSubmission.ACCEPTED
        override suspend fun recoverActiveRun(): VoiceRecoveryResult = recoverResult
        fun emit(event: VoiceConversationEvent) { events.tryEmit(event) }
    }
}
