package com.hamsafar.app.domain.engine

import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantResult
import kotlinx.coroutines.flow.Flow

/** Provider-neutral streaming boundary. Cancellation of the collecting Job must cancel generation. */
interface LlmEngine {
    fun generate(input: AssistantInput, params: GenerationParams = GenerationParams()): Flow<GenerationEvent>
}

data class GenerationParams(
    val temperature: Double = 0.4,
    val maxTokens: Int = 1_800,
    val modelId: String? = null
)

sealed interface GenerationEvent {
    data class Token(val value: String) : GenerationEvent
    data class Done(val result: AssistantResult) : GenerationEvent
    data class Error(val cause: Throwable) : GenerationEvent
}
