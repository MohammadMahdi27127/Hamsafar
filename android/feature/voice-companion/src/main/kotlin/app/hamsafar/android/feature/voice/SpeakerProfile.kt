package app.hamsafar.android.feature.voice

import java.nio.ByteBuffer
import kotlin.math.sqrt

/**
 * Pure math and (de)serialization for a local speaker-embedding profile.
 * The embedding itself is produced by a real speaker-embedding model; this
 * object only stores, averages and compares vectors and never contains audio.
 */
object SpeakerProfile {
    /** Minimum cosine similarity accepted as the enrolled speaker. */
    const val DEFAULT_THRESHOLD = 0.62f

    fun normalize(vector: FloatArray): FloatArray {
        var sum = 0.0
        vector.forEach { sum += it * it }
        val norm = sqrt(sum).toFloat()
        if (norm <= 1e-9f) return FloatArray(vector.size)
        return FloatArray(vector.size) { vector[it] / norm }
    }

    fun mean(vectors: List<FloatArray>): FloatArray? {
        if (vectors.isEmpty()) return null
        val size = vectors.first().size
        if (size == 0 || vectors.any { it.size != size }) return null
        val result = FloatArray(size)
        vectors.forEach { vector -> vector.forEachIndexed { index, value -> result[index] += value } }
        return normalize(result)
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return -1f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (index in a.indices) {
            dot += a[index].toDouble() * b[index].toDouble()
            normA += a[index].toDouble() * a[index].toDouble()
            normB += b[index].toDouble() * b[index].toDouble()
        }
        if (normA <= 1e-12 || normB <= 1e-12) return -1f
        return (dot / (sqrt(normA) * sqrt(normB))).toFloat()
    }

    fun serialize(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * 4)
        vector.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun deserialize(bytes: ByteArray): FloatArray? {
        if (bytes.isEmpty() || bytes.size % 4 != 0) return null
        val buffer = ByteBuffer.wrap(bytes)
        return FloatArray(bytes.size / 4) { buffer.float }
    }
}

/** How a wake-word detection should proceed after speaker verification. */
enum class WakeDecision {
    /** Verified speaker: open the session. */
    PROCEED,

    /** Verification ran and failed: reject and keep listening for the wake word. */
    REJECT_AND_REARM,

    /**
     * No enrolled profile (or no model): proceed, but never claim the
     * assistant is voice-authenticated; the user is informed instead.
     */
    PROCEED_WITHOUT_VOICE_AUTH,
}

/**
 * Pure policy mapping a speaker-verification result to the wake-flow action.
 * Kept separate from the controller so the decision is unit-testable.
 */
object WakeFlowPolicy {
    fun decide(result: SpeakerVerificationResult): WakeDecision = when (result) {
        SpeakerVerificationResult.Verified -> WakeDecision.PROCEED
        SpeakerVerificationResult.NotVerified,
        SpeakerVerificationResult.LowConfidence -> WakeDecision.REJECT_AND_REARM
        SpeakerVerificationResult.ModelUnavailable,
        SpeakerVerificationResult.ProfileNotEnrolled -> WakeDecision.PROCEED_WITHOUT_VOICE_AUTH
    }
}
