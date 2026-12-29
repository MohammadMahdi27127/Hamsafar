package app.hamsafar.android.feature.voice

enum class VoiceFrameStatus {
    IDLE, ACTIVATING, LISTENING, TRANSCRIBING, PROCESSING, SPEAKING,
    WAITING_CONFIRMATION, EXECUTING, RECOVERING, ERROR,
}

data class VoiceFramePresentation(
    val status: VoiceFrameStatus,
    val transcript: String,
    val response: String,
    val detail: String,
    val audioLevel: Float,
) {
    companion object {
        fun from(state: VoiceCompanionState): VoiceFramePresentation {
            val status = when (state.phase) {
                VoiceCompanionPhase.DISABLED, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY,
                VoiceCompanionPhase.ENDING, VoiceCompanionPhase.CLOSED -> VoiceFrameStatus.IDLE
                VoiceCompanionPhase.ELIGIBILITY_CHECK, VoiceCompanionPhase.WAKE_CANDIDATE,
                VoiceCompanionPhase.SPEAKER_VERIFY, VoiceCompanionPhase.SESSION_STARTING -> VoiceFrameStatus.ACTIVATING
                VoiceCompanionPhase.LISTENING -> VoiceFrameStatus.LISTENING
                VoiceCompanionPhase.TRANSCRIBING -> VoiceFrameStatus.TRANSCRIBING
                VoiceCompanionPhase.AGENT_PROCESSING -> VoiceFrameStatus.PROCESSING
                VoiceCompanionPhase.WAITING_PERMISSION -> VoiceFrameStatus.RECOVERING
                VoiceCompanionPhase.WAITING_CONFIRMATION -> VoiceFrameStatus.WAITING_CONFIRMATION
                VoiceCompanionPhase.EXECUTING -> VoiceFrameStatus.EXECUTING
                VoiceCompanionPhase.SPEAKING -> VoiceFrameStatus.SPEAKING
                VoiceCompanionPhase.RECOVERING -> VoiceFrameStatus.RECOVERING
                VoiceCompanionPhase.ERROR -> VoiceFrameStatus.ERROR
            }
            return VoiceFramePresentation(
                status = status,
                transcript = state.transcript,
                response = state.assistantText,
                detail = state.confirmationPrompt ?: state.error.orEmpty(),
                audioLevel = if (status == VoiceFrameStatus.LISTENING) state.audioLevel.coerceIn(0f, 1f) else 0f,
            )
        }
    }
}
