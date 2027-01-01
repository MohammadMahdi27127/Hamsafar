package app.hamsafar.android.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Deterministic tests for the enrollment sample validator. These thresholds
 * decide whether a captured voice sample is usable, so they must reject empty,
 * truncated, silent and clipped recordings while never rejecting valid speech.
 */
class EnrollmentAudioTest {

    private fun speech(durationMs: Long, amplitude: Float = 0.08f): FloatArray {
        val count = (EnrollmentAudio.SAMPLE_RATE * durationMs / 1000L).toInt()
        return FloatArray(count) { index ->
            val phase = index.toDouble() / EnrollmentAudio.SAMPLE_RATE
            (amplitude * kotlin.math.sin(2.0 * Math.PI * 220.0 * phase)).toFloat()
        }
    }

    @Test
    fun emptySampleIsRejected() {
        assertNotNull(EnrollmentAudio.validate(FloatArray(0)))
    }

    @Test
    fun tooShortSampleIsRejected() {
        val short = speech(EnrollmentAudio.MIN_DURATION_MS - 400L)
        assertNotNull(EnrollmentAudio.validate(short))
    }

    @Test
    fun silentSampleIsRejected() {
        val silence = FloatArray(EnrollmentAudio.SAMPLE_RATE * 2)
        assertNotNull(EnrollmentAudio.validate(silence))
    }

    @Test
    fun clippedSampleIsRejected() {
        val clipped = FloatArray(EnrollmentAudio.SAMPLE_RATE * 2) { index ->
            if (index % 2 == 0) 1f else -1f
        }
        assertNotNull(EnrollmentAudio.validate(clipped))
    }

    @Test
    fun nonFiniteSampleIsRejected() {
        val broken = speech(2_000L)
        broken[100] = Float.NaN
        assertNotNull(EnrollmentAudio.validate(broken))
    }

    @Test
    fun validSpeechIsAccepted() {
        assertNull(EnrollmentAudio.validate(speech(3_000L)))
    }

    @Test
    fun quietButRealSpeechIsAccepted() {
        // A soft speaker must not be rejected by an arbitrary loudness gate.
        assertNull(EnrollmentAudio.validate(speech(3_000L, amplitude = 0.02f)))
    }

    @Test
    fun minimumSampleCountMatchesTheDocumentedDuration() {
        assertEquals(
            EnrollmentAudio.SAMPLE_RATE * EnrollmentAudio.MIN_DURATION_MS / 1000L,
            EnrollmentAudio.minSamples.toLong(),
        )
    }
}
