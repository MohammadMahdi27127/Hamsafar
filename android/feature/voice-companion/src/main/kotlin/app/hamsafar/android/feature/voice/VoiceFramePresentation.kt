package app.hamsafar.android.feature.voice

enum class VoiceFrameStatus {
    IDLE, ACTIVATING, LISTENING, TRANSCRIBING, PROCESSING, SPEAKING,
    WAITING_CONFIRMATION, EXECUTING, RECOVERING, ERROR,
}

/**
 * Presentation-only mapping from the authoritative session state to what the
 * floating frame shows. It adds no state of its own and never invents text:
 * transcript, response, detail and audio level all come from the session.
 */
data class VoiceFramePresentation(
    val status: VoiceFrameStatus,
    val transcript: String,
    val response: String,
    val detail: String,
    val audioLevel: Float,
    val canSpeak: Boolean,
    val canCancel: Boolean,
    val canConfirm: Boolean,
    val canRequestPermission: Boolean,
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
            // Confirmation controls appear only for an actual pending confirmation
            // bound to the session; never for a bare phase.
            val canConfirm = (status == VoiceFrameStatus.WAITING_CONFIRMATION &&
                state.confirmationPrompt != null && state.pendingConfirmation?.isBound == true) ||
                (state.pendingDeviceAction?.kind == VoiceDeviceActionKind.CONFIRMATION &&
                    state.pendingDeviceAction.summary.isNotBlank())
            val canRequestPermission = state.pendingDeviceAction?.kind == VoiceDeviceActionKind.PERMISSION
            val canSpeak = status == VoiceFrameStatus.IDLE || status == VoiceFrameStatus.ERROR
            val canCancel = status != VoiceFrameStatus.IDLE
            return VoiceFramePresentation(
                status = status,
                transcript = state.transcript,
                response = state.assistantText,
                detail = state.confirmationPrompt
                    ?: state.pendingDeviceAction?.summary
                    ?: state.error
                    ?: if (status == VoiceFrameStatus.IDLE) state.presenceMessage else "",
                audioLevel = if (status == VoiceFrameStatus.LISTENING) state.audioLevel.coerceIn(0f, 1f) else 0f,
                canSpeak = canSpeak,
                canCancel = canCancel,
                canConfirm = canConfirm,
                canRequestPermission = canRequestPermission,
            )
        }
    }
}
