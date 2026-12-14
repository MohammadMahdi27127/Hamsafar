package app.hamsafar.android.feature.chat

/** Composer speech-to-text replaces the live partial while keeping any pre-typed base text. */
internal fun joinSpokenText(base: String, spoken: String): String {
    val phrase = spoken.trim()
    return when {
        phrase.isEmpty() -> base.trim()
        base.isBlank() -> phrase
        else -> "${base.trim()} $phrase"
    }
}

/** Re-attaches persisted attachment metadata to restored user messages. */
internal fun attachToMessages(
    messages: List<ChatMessage>,
    attachmentsByMessage: Map<String, List<ChatAttachment>>,
): List<ChatMessage> = messages.map { message ->
    if (message is ChatMessage.User) {
        val attachments = attachmentsByMessage[message.id].orEmpty()
        if (attachments.isEmpty()) message else message.copy(attachments = attachments)
    } else {
        message
    }
}
