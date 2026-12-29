package app.hamsafar.android

import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import app.hamsafar.android.feature.voice.VoiceConversationGateway
import app.hamsafar.android.feature.chat.PendingConfirmation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Adapter that routes a voice transcript into the existing Central Agent
 * conversation path. It reuses [ChatRepository] (the single Agent boundary)
 * instead of creating a second conversation engine: the transcript becomes a
 * normal user turn, and streaming deltas / confirmation waits are mapped onto
 * the voice companion's own event vocabulary.
 *
 * No raw audio, speaker embeddings or extracted personal data cross this
 * boundary — only the recognized transcript text the user actually spoke.
 */
class ChatRepositoryVoiceGateway(
    private val repository: ChatRepository,
) : VoiceConversationGateway {

    private var pending: PendingConfirmation? = null

    override fun streamResponse(transcript: String): Flow<VoiceConversationEvent> = flow {
        pending = null
        val messages = listOf(ChatProviderMessage(ChatRole.USER, transcript))
        repository.streamConversation(messages).collect { event ->
            when (event) {
                is ChatRepository.Event.Delta -> emit(VoiceConversationEvent.Delta(event.text))
                ChatRepository.Event.Done -> emit(VoiceConversationEvent.Completed)
                is ChatRepository.Event.Failed -> emit(VoiceConversationEvent.Failed(event.safeMessage))
                is ChatRepository.Event.WaitingForUser -> {
                    pending = event.confirmation
                    emit(
                        VoiceConversationEvent.ConfirmationRequired(
                            event.confirmation.summary ?: "این عملیات به تأیید صریح شما نیاز دارد.",
                        ),
                    )
                }
            }
        }
    }

    override suspend fun resolveConfirmation(approve: Boolean): Boolean {
        val confirmation = pending ?: return false
        val resolved = repository.resolveConfirmation(confirmation, approve)
        if (resolved) pending = null
        return resolved
    }
}

