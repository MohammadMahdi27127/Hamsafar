package com.hamsafar.app.domain.engine

import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Stable boundary for the local rules engine and future on-device language model.
 * Implementations must stay on-device by default; any remote processing requires a separate,
 * explicit product decision and user consent before personal context is transmitted.
 */
interface AssistantEngine {
    suspend fun process(input: AssistantInput): AssistantResult

    /** Default progressive adapter; network/local token engines override for true streaming. */
    fun stream(input: AssistantInput): Flow<GenerationEvent> = flow {
        val result = process(input)
        result.responseText.chunked(5).forEach { emit(GenerationEvent.Token(it)) }
        emit(GenerationEvent.Done(result))
    }
}
