package app.hamsafar.android.feature.voice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Mock implementation of VoiceConversationGateway for testing.
 */
class MockVoiceConversationGateway : VoiceConversationGateway {
    var lastTranscript: String? = null
    var shouldSucceed = true
    var confirmationRequired = false
    var confirmationSummary: String = "آیا این عمل را تأیید می‌کنید؟"
    var responseSequence: List<VoiceConversationEvent> = emptyList()
    
    override fun streamResponse(transcript: String): Flow<VoiceConversationEvent> = flow {
        lastTranscript = transcript
        
        if (!shouldSucceed) {
            emit(VoiceConversationEvent.Failed("خطای آزمایشی"))
            return@flow
        }
        
        if (confirmationRequired) {
            emit(VoiceConversationEvent.ConfirmationRequired(confirmationSummary))
            return@flow
        }
        
        if (responseSequence.isNotEmpty()) {
            responseSequence.forEach { emit(it) }
        } else {
            // Default successful response
            emit(VoiceConversationEvent.Delta("پاسخ آزمایشی برای: $transcript"))
            emit(VoiceConversationEvent.Completed)
        }
    }

    override suspend fun resolveConfirmation(approve: Boolean): Boolean {
        return approve && confirmationRequired
    }
}

/**
 * Test implementation of WakeWordEngine.
 */
class TestWakeWordEngine : WakeWordEngine {
    var started = false
    var stopped = false
    var wakeNameUsed: String? = null
    var shouldSucceed = true
    
    override val isAvailable = true
    override val availabilityMessage = "موجود برای تست"
    
    override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit> {
        started = true
        wakeNameUsed = wakeName
        
        return if (shouldSucceed) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("خطای تست WakeWord"))
        }
    }
    
    override fun stop() {
        stopped = true
    }
}

/**
 * Test implementation of SpeakerVerificationEngine.
 */
class TestSpeakerVerificationEngine : SpeakerVerificationEngine {
    var verifyCalled = false
    var lastAudio: ByteArray? = null
    var shouldReturn: SpeakerVerificationResult = SpeakerVerificationResult.Verified
    
    override val isAvailable = true
    override val availabilityMessage = "موجود برای تست"
    
    override suspend fun verify(audio: ByteArray): SpeakerVerificationResult {
        verifyCalled = true
        lastAudio = audio
        return shouldReturn
    }
}