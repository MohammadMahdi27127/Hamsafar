package app.hamsafar.android.feature.chat

/**
 * Pure ChatScreenState transitions used by the Compose shell. Kept free
 * of Android/Compose types so send-state behavior (including duplicate
 * submission prevention) is unit-testable on the JVM.
 */
internal object ChatStateLogic {

    fun canSend(state: ChatScreenState, text: String = state.inputText): Boolean =
        text.isNotBlank() && !state.isSending

    fun appendUser(
        state: ChatScreenState,
        id: String,
        timestamp: Long,
    ): ChatScreenState = appendUserText(state, id, timestamp, state.inputText)

    /** Appends a preset user text (e.g. a structured-question answer). */
    fun appendUserText(
        state: ChatScreenState,
        id: String,
        timestamp: Long,
        text: String,
    ): ChatScreenState {
        if (!canSend(state, text)) return state
        val user = ChatMessage.User(id = id, text = text.trim(), timestamp = timestamp)
        return state.copy(
            messages = state.messages + user,
            inputText = "",
            isSending = true,
            errorMessage = null,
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
