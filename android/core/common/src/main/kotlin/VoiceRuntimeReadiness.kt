package app.hamsafar.android.core.common

/**
 * Truthful readiness of a local voice runtime (ASR, VAD, speaker embedding, TTS).
 *
 * The states are intentionally distinct because they require different user
 * actions: a missing asset is a packaging defect, a missing native library is a
 * build/ABI defect, a model-load failure is a corrupt or incompatible model,
 * and an initialization failure is a runtime resource problem.
 *
 * A runtime is only [Ready] after the real native library and model have been
 * loaded and a real session/extractor has been created. The mere presence of a
 * model asset is never reported as ready.
 */
sealed interface VoiceRuntimeReadiness {
    /** The runtime was never configured in this build. */
    data object NotConfigured : VoiceRuntimeReadiness

    /** A required model asset is missing from the APK and from app storage. */
    data class AssetMissing(val asset: String) : VoiceRuntimeReadiness

    /** The native library could not be loaded (wrong ABI or not packaged). */
    data class NativeLibraryUnavailable(val library: String, val cause: String) : VoiceRuntimeReadiness

    /** The model file exists but the runtime refused to load it. */
    data class ModelLoadFailed(val model: String, val cause: String) : VoiceRuntimeReadiness

    /** The keyword/token configuration is missing, malformed or inconsistent with the model. */
    data class KeywordConfigInvalid(val cause: String) : VoiceRuntimeReadiness

    /** The runtime loaded but session/extractor initialization failed. */
    data class InitializationFailed(val cause: String) : VoiceRuntimeReadiness

    /** The runtime failed after a successful initialization. */
    data class RuntimeError(val cause: String) : VoiceRuntimeReadiness

    /** Real initialization succeeded; the runtime can serve requests. */
    data object Ready : VoiceRuntimeReadiness

    val isReady: Boolean
        get() = this is Ready

    /** True while the runtime has not been checked yet. */
    val isUnknown: Boolean
        get() = this is NotConfigured

    /** Persian, user-facing explanation of the exact state. */
    val message: String
        get() = when (this) {
            NotConfigured ->
                "وضعیت موتور صوتی هنوز بررسی نشده است."
            is AssetMissing ->
                "فایل مدل «$asset» در این نصب موجود نیست."
            is NativeLibraryUnavailable ->
                "کتابخانهٔ native «$library» روی این دستگاه بارگذاری نشد ($cause)."
            is ModelLoadFailed ->
                "مدل «$model» بارگذاری نشد ($cause)."
            is KeywordConfigInvalid ->
                "پیکربندی کلمهٔ بیدارباش نامعتبر است ($cause)."
            is InitializationFailed ->
                "راه‌اندازی موتور صوتی انجام نشد ($cause)."
            is RuntimeError ->
                "موتور صوتی در زمان اجرا با خطا متوقف شد ($cause)."
            Ready ->
                "موتور صوتی آماده است."
        }
}
