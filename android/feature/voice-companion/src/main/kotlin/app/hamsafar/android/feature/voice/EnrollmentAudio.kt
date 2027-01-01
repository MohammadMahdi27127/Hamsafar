package app.hamsafar.android.feature.voice

import kotlin.math.sqrt

/**
 * Pure validation of a captured voice-enrollment sample.
 *
 * Kept separate from the capture pipeline so the thresholds are unit-testable
 * and never depend on Android framework classes. The validator never rejects
 * valid speech: the thresholds only catch empty, truncated, silent or clipped
 * recordings that would produce a meaningless speaker embedding.
 */
object EnrollmentAudio {
    /** Sample rate used by every local engine (Tyni ASR and Sherpa embeddings). */
    const val SAMPLE_RATE = 16_000

    /** Shortest sample that can still carry a usable voice print. */
    const val MIN_DURATION_MS = 1_200L

    /** Longest sample accepted; the capture window is shorter than this. */
    const val MAX_DURATION_MS = 12_000L

    /** Below this RMS the sample carries no usable speech energy. */
    const val MIN_RMS = 0.004f

    /** Above this share of saturated samples the recording is unusable. */
    const val MAX_CLIPPED_RATIO = 0.2f

    /** Minimum number of samples that must be present. */
    val minSamples: Int get() = (SAMPLE_RATE * MIN_DURATION_MS / 1000L).toInt()

    /**
     * Returns null when the sample is usable, otherwise a Persian reason that
     * can be shown to the user unchanged.
     */
    fun validate(samples: FloatArray): String? {
        if (samples.isEmpty()) {
            return "نمونهٔ صوتی خالی است؛ دوباره تلاش کنید."
        }
        if (samples.size < minSamples) {
            return "نمونهٔ صوتی کوتاه‌تر از حد لازم است؛ چند ثانیه پیوسته صحبت کنید."
        }
        if (samples.size > SAMPLE_RATE * MAX_DURATION_MS / 1000L) {
            return "نمونهٔ صوتی بیش از حد بلند است؛ دوباره تلاش کنید."
        }
        var sum = 0.0
        var clipped = 0
        for (sample in samples) {
            if (sample.isNaN() || sample.isInfinite()) {
                return "نمونهٔ صوتی معتبر نیست؛ دوباره تلاش کنید."
            }
            val bounded = sample.coerceIn(-1f, 1f)
            sum += bounded.toDouble() * bounded.toDouble()
            if (bounded >= 0.999f || bounded <= -0.999f) clipped++
        }
        val rms = sqrt(sum / samples.size).toFloat()
        if (rms < MIN_RMS) {
            return "صدایی شنیده نشد؛ لطفاً نزدیک میکروفون و بلندتر صحبت کنید."
        }
        if (clipped.toFloat() / samples.size > MAX_CLIPPED_RATIO) {
            return "صدا بیش از حد بلند و اشباع بود؛ کمی دورتر از میکروفون صحبت کنید."
        }
        return null
    }
}
