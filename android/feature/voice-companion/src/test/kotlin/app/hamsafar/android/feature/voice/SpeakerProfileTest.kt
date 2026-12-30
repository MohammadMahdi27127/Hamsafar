package app.hamsafar.android.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerProfileTest {
    @Test fun meanProducesNormalizedEmbeddingAndRejectsMismatchedSizes() {
        val mean = SpeakerProfile.mean(listOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f)))!!
        assertEquals(1f, mean[0], 0.0001f)
        assertEquals(0f, mean[1], 0.0001f)
        assertNull(SpeakerProfile.mean(listOf(floatArrayOf(1f), floatArrayOf(1f, 0f))))
    }

    @Test fun serializationRoundTripsAndSimilarityIsBounded() {
        val original = floatArrayOf(.5f, -.25f, 1f)
        val restored = SpeakerProfile.deserialize(SpeakerProfile.serialize(original))!!
        assertTrue(original.contentEquals(restored))
        assertEquals(1f, SpeakerProfile.cosineSimilarity(original, original), 0.0001f)
        assertEquals(-1f, SpeakerProfile.cosineSimilarity(original, floatArrayOf()), 0f)
    }

    @Test fun wakeFlowNeverTreatsUnavailableModelAsVerified() {
        assertEquals(WakeDecision.PROCEED, WakeFlowPolicy.decide(SpeakerVerificationResult.Verified))
        assertEquals(WakeDecision.REJECT_AND_REARM, WakeFlowPolicy.decide(SpeakerVerificationResult.NotVerified))
        assertEquals(WakeDecision.PROCEED_WITHOUT_VOICE_AUTH, WakeFlowPolicy.decide(SpeakerVerificationResult.ModelUnavailable))
    }
}
