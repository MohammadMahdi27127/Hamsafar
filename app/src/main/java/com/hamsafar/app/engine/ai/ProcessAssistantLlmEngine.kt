package com.hamsafar.app.engine.ai

import com.hamsafar.app.domain.engine.GenerationEvent
import com.hamsafar.app.domain.engine.GenerationParams
import com.hamsafar.app.domain.engine.LlmEngine
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.usecase.ProcessAssistantMessage
import kotlinx.coroutines.flow.Flow

/**
 * Streaming adapter for the app-aware assistant use case. SSE-capable gateways forward true
 * provider tokens; local engines use the provider-neutral progressive fallback.
 */
class ProcessAssistantLlmEngine(
    private val processAssistantMessage: ProcessAssistantMessage
) : LlmEngine {
    override fun generate(input: AssistantInput, params: GenerationParams): Flow<GenerationEvent> =
        processAssistantMessage.generate(input)

}
