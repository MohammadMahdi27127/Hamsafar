package app.hamsafar.android.core.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The readiness type is the single source of truth for "can this voice runtime
 * actually work". Only a real successful initialization may report ready.
 */
class VoiceRuntimeReadinessTest {

    @Test
    fun onlyReadyReportsReady() {
        assertTrue(VoiceRuntimeReadiness.Ready.isReady)
        assertFalse(VoiceRuntimeReadiness.NotConfigured.isReady)
        assertFalse(VoiceRuntimeReadiness.AssetMissing("fa.tzf").isReady)
        assertFalse(VoiceRuntimeReadiness.NativeLibraryUnavailable("tinyasr_jni", "UnsatisfiedLinkError").isReady)
        assertFalse(VoiceRuntimeReadiness.ModelLoadFailed("fa.tzf", "corrupt").isReady)
        assertFalse(VoiceRuntimeReadiness.KeywordConfigInvalid("bad token").isReady)
        assertFalse(VoiceRuntimeReadiness.InitializationFailed("no session").isReady)
        assertFalse(VoiceRuntimeReadiness.RuntimeError("microphone lost").isReady)
    }

    @Test
    fun onlyNotConfiguredIsUnknown() {
        assertTrue(VoiceRuntimeReadiness.NotConfigured.isUnknown)
        assertFalse(VoiceRuntimeReadiness.Ready.isUnknown)
        assertFalse(VoiceRuntimeReadiness.AssetMissing("fa.tzf").isUnknown)
    }

    @Test
    fun everyStateCarriesANonBlankPersianExplanation() {
        val states = listOf(
            VoiceRuntimeReadiness.NotConfigured,
            VoiceRuntimeReadiness.AssetMissing("fa.tzf"),
            VoiceRuntimeReadiness.NativeLibraryUnavailable("tinyasr_jni", "UnsatisfiedLinkError"),
            VoiceRuntimeReadiness.ModelLoadFailed("fa.tzf", "corrupt"),
            VoiceRuntimeReadiness.KeywordConfigInvalid("bad token"),
            VoiceRuntimeReadiness.InitializationFailed("no session"),
            VoiceRuntimeReadiness.RuntimeError("microphone lost"),
            VoiceRuntimeReadiness.Ready,
        )
        states.forEach { state ->
            assertTrue("blank message for $state", state.message.isNotBlank())
        }
    }

    @Test
    fun failureMessagesNameTheMissingArtifact() {
        assertTrue(VoiceRuntimeReadiness.AssetMissing("fa.tzf").message.contains("fa.tzf"))
        assertTrue(VoiceRuntimeReadiness.NativeLibraryUnavailable("tinyasr_jni", "x").message.contains("tinyasr_jni"))
        assertTrue(VoiceRuntimeReadiness.ModelLoadFailed("fa.tzf", "corrupt").message.contains("corrupt"))
        assertTrue(VoiceRuntimeReadiness.KeywordConfigInvalid("bad token").message.contains("bad token"))
    }
}
