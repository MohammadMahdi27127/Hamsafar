package app.hamsafar.android.feature.voice

/** Shared, non-sensitive Voice Companion preferences used by the app and Settings UI. */
object VoiceCompanionPreferences {
    const val PREFERENCES_NAME = "hamsafar_voice_companion"
    const val WAKE_PHRASE_KEY = "wake_phrase"
    /** Default English wake phrase, tokenized in the bundled KWS keyword catalog. */
    const val DEFAULT_WAKE_PHRASE = "Computer"

    /**
     * Returns a safe, user-facing wake phrase or null when the input is not
     * usable. This only stores configuration; it does not claim enrollment or
     * speaker verification has happened.
     */
    fun normalizeWakePhrase(raw: String): String? {
        val normalized = raw.trim().replace(Regex("\\s+"), " ")
        return normalized.takeIf { it.length in 2..40 }
    }
}
