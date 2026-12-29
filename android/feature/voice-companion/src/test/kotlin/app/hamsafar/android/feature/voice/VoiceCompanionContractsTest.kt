package app.hamsafar.android.feature.voice

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCompanionContractsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun voiceCompanionPhase_valuesAndNames() {
        // Verify all phases exist
        assertThat(VoiceCompanionPhase.values()).hasLength(9)
        
        // Check important phases
        assertThat(VoiceCompanionPhase.DISABLED).isNotNull()
        assertThat(VoiceCompanionPhase.READY).isNotNull()
        assertThat(VoiceCompanionPhase.LISTENING).isNotNull()
        assertThat(VoiceCompanionPhase.TRANSCRIBING).isNotNull()
        assertThat(VoiceCompanionPhase.PROCESSING).isNotNull()
        assertThat(VoiceCompanionPhase.SPEAKING).isNotNull()
        assertThat(VoiceCompanionPhase.CONFIRMATION_REQUIRED).isNotNull()
        assertThat(VoiceCompanionPhase.RECOVERY).isNotNull()
        assertThat(VoiceCompanionPhase.ERROR).isNotNull()
    }

    @Test
    fun voiceCompanionState_defaultValues() {
        val defaultState = VoiceCompanionState()
        
        assertThat(defaultState.phase).isEqualTo(VoiceCompanionPhase.DISABLED)
        assertThat(defaultState.enabled).isFalse()
        assertThat(defaultState.transcript).isEmpty()
        assertThat(defaultState.assistantText).isEmpty()
        assertThat(defaultState.error).isNull()
        assertThat(defaultState.sessionId).isEqualTo(0L)
        assertThat(defaultState.confirmationPrompt).isNull()
        assertThat(defaultState.presenceMessage).isNotEmpty()
    }

    @Test
    fun voiceCompanionState_copy() {
        val original = VoiceCompanionState(
            phase = VoiceCompanionPhase.LISTENING,
            enabled = true,
            transcript = "سلام",
            assistantText = "درود",
            error = "خطا",
            sessionId = 123L,
            confirmationPrompt = "آیا مطمئن هستید؟",
            presenceMessage = "پیام"
        )
        
        val copy = original.copy(transcript = "سلام دنیا")
        
        assertThat(copy.phase).isEqualTo(VoiceCompanionPhase.LISTENING)
        assertThat(copy.enabled).isTrue()
        assertThat(copy.transcript).isEqualTo("سلام دنیا")
        assertThat(copy.assistantText).isEqualTo("درود")
        assertThat(copy.error).isEqualTo("خطا")
        assertThat(copy.sessionId).isEqualTo(123L)
        assertThat(copy.confirmationPrompt).isEqualTo("آیا مطمئن هستید؟")
        assertThat(copy.presenceMessage).isEqualTo("پیام")
    }

    @Test
    fun unavailableWakeWordEngine_alwaysNotAvailable() = runTest {
        val engine = UnavailableWakeWordEngine()
        
        assertThat(engine.isAvailable).isFalse()
        assertThat(engine.availabilityMessage).isNotEmpty()
        
        val result = engine.start("نام") { }
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).hasMessageThat()
            .contains("مدل/SDK آفلاین تشخیص بیدارباش فارسی")
        
        // Should not throw
        engine.stop()
    }

    @Test
    fun unavailableSpeakerVerificationEngine_alwaysModelUnavailable() = runTest {
        val engine = UnavailableSpeakerVerificationEngine()
        
        assertThat(engine.isAvailable).isFalse()
        assertThat(engine.availabilityMessage).isNotEmpty()
        
        val result = engine.verify(byteArrayOf(1, 2, 3))
        assertThat(result).isInstanceOf(SpeakerVerificationResult.ModelUnavailable::class.java)
    }

    @Test
    fun speakerVerificationResult_types() {
        // Verify all result types
        assertThat(SpeakerVerificationResult.Verified).isNotNull()
        assertThat(SpeakerVerificationResult.NotVerified).isNotNull()
        assertThat(SpeakerVerificationResult.LowConfidence).isNotNull()
        assertThat(SpeakerVerificationResult.ModelUnavailable).isNotNull()
        assertThat(SpeakerVerificationResult.ProfileNotEnrolled).isNotNull()
    }

    @Test
    fun voiceConversationEvent_types() {
        // Test Delta
        val delta = VoiceConversationEvent.Delta("متن جدید")
        assertThat(delta.text).isEqualTo("متن جدید")
        
        // Test Completed
        assertThat(VoiceConversationEvent.Completed).isNotNull()
        
        // Test Failed
        val failed = VoiceConversationEvent.Failed("خطا")
        assertThat(failed.message).isEqualTo("خطا")
        
        // Test ConfirmationRequired
        val confirmation = VoiceConversationEvent.ConfirmationRequired("خلاصه")
        assertThat(confirmation.summary).isEqualTo("خلاصه")
    }

    @Test
    fun contextExtensions_doNotCrash() {
        // These should not crash even without proper service
        context.startVoiceCompanionService()
        context.stopVoiceCompanionService()
        
        // Just verify they can be called
        assertThat(true).isTrue()
    }

    @Test
    fun isDeviceUnlocked_safeCall() {
        // Just test that the function doesn't crash
        context.isDeviceUnlocked()
        
        // We can't reliably test the actual value in unit tests
        assertThat(true).isTrue()
    }
}