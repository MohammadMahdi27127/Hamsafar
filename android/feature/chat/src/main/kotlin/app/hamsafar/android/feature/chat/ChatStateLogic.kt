package app.hamsafar.android.feature.chat

/**
 * Action shown in the composer's single action slot. Empty text shows
 * voice mode; typed text shows send; a running request shows stop.
 */
internal enum class ChatComposerAction { VOICE, SEND, STOP }

/**
 * Coalesces streamed token deltas so the UI state is updated at most once
 * per [FLUSH_INTERVAL_MS] (~33 ms) instead of once per token. Pure JVM.
 */
internal class ChatStreamBuffer {
    private val pending = StringBuilder()

    fun append(delta: String) {
        if (delta.isNotEmpty()) pending.append(delta)
    }

    /** Returns all buffered text and clears the buffer, or null when empty. */
    fun drain(): String? {
        if (pending.isEmpty()) return null
        val chunk = pending.toString()
        pending.clear()
        return chunk
    }

    companion object {
        const val FLUSH_INTERVAL_MS = 33L
    }
}

/**
 * Pure ChatScreenState transitions used by the Compose shell. Kept free
 * of Android/Compose types so send-state behavior (including duplicate
 * submission prevention) is unit-testable on the JVM.
 */
internal object ChatStateLogic {

    fun canSend(state: ChatScreenState, text: String = state.inputText): Boolean =
        text.isNotBlank() && !state.isSending

    fun composerAction(isSending: Boolean, text: String): ChatComposerAction = when {
        isSending -> ChatComposerAction.STOP
        text.isNotBlank() -> ChatComposerAction.SEND
        else -> ChatComposerAction.VOICE
    }

    /** Time-of-day greeting for the empty state, derived from the local hour. */
    fun greetingForHour(hour: Int): String = when (hour) {
        in 5..11 -> "صبح بخیر"
        in 12..15 -> "ظهر بخیر"
        in 16..18 -> "عصر بخیر"
        else -> "شب بخیر"
    }

    fun appendUser(
        state: ChatScreenState,
        id: String,
        timestamp: Long,
    ): ChatScreenState = appendUserText(
        state = state,
        id = id,
        timestamp = timestamp,
        text = state.inputText,
        attachments = state.attachments,
        clearComposerAttachments = true,
    )

    /** Appends a preset user text (e.g. a structured-question answer). */
    fun appendUserText(
        state: ChatScreenState,
        id: String,
        timestamp: Long,
        text: String,
        attachments: List<ChatAttachment> = emptyList(),
        clearComposerAttachments: Boolean = false,
    ): ChatScreenState {
        if (!canSend(state, text)) return state
        val user = ChatMessage.User(
            id = id,
            text = text.trim(),
            timestamp = timestamp,
            attachments = attachments,
        )
        return state.copy(
            messages = state.messages + user,
            inputText = "",
            isSending = true,
            errorMessage = null,
            attachments = if (clearComposerAttachments) emptyList() else state.attachments,
        )
    }

    fun beginAssistant(
        state: ChatScreenState,
        id: String,
        timestamp: Long,
    ): ChatScreenState =
        state.copy(
            messages = state.messages + ChatMessage.Assistant(
                id = id,
                text = "",
                timestamp = timestamp,
                isStreaming = true,
            ),
        )

    fun appendDelta(state: ChatScreenState, assistantId: String, delta: String): ChatScreenState =
        state.copy(
            messages = state.messages.map { message ->
                val assistant = message as? ChatMessage.Assistant
                if (assistant != null && assistant.id == assistantId) {
                    assistant.copy(text = assistant.text + delta)
                } else {
                    message
                }
            },
        )

    fun succeed(state: ChatScreenState, assistantId: String): ChatScreenState =
        state.copy(
            messages = state.messages.map { message ->
                val assistant = message as? ChatMessage.Assistant
                if (assistant != null && assistant.id == assistantId) {
                    assistant.copy(isStreaming = false)
                } else {
                    message
                }
            },
            isSending = false,
            errorMessage = null,
        )

    /**
     * Marks the send failed. A placeholder with no received text is
     * removed; partial streamed text is kept and clearly not marked as a
     * successful completion by the caller (error is shown for retry).
     */
    fun fail(
        state: ChatScreenState,
        assistantId: String,
        errorMessage: String,
    ): ChatScreenState {
        val messages = state.messages.filterNot { message ->
            val assistant = message as? ChatMessage.Assistant
            assistant != null && assistant.id == assistantId && assistant.text.isBlank()
        }.map { message ->
            val assistant = message as? ChatMessage.Assistant
            if (assistant != null && assistant.id == assistantId) {
                assistant.copy(isStreaming = false)
            } else {
                message
            }
        }
        return state.copy(messages = messages, isSending = false, errorMessage = errorMessage)
    }

    fun stopStreaming(state: ChatScreenState): ChatScreenState =
        state.copy(
            messages  = state.messages.map { message ->
                val a = message as? ChatMessage.Assistant
                if (a != null && a.isStreaming) a.copy(isStreaming = false, isStopped = true) else message
            },
            isSending = false,
        )
}
