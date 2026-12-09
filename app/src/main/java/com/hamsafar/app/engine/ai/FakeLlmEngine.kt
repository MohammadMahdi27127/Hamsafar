package com.hamsafar.app.engine.ai

import com.hamsafar.app.domain.engine.GenerationEvent
import com.hamsafar.app.domain.engine.GenerationParams
import com.hamsafar.app.domain.engine.LlmEngine
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Deterministic local stream for previews and unit tests. */
class FakeLlmEngine(
    private val response: (AssistantInput) -> String = { "پیامت دریافت شد. این یک پاسخ آزمایشی هم‌سفر است." },
    private val delayMillis: Long = 18L
) : LlmEngine {
    override fun generate(input: AssistantInput, params: GenerationParams): Flow<GenerationEvent> = flow {
        val result = AssistantResult(response(input))
        result.responseText.chunked(4).forEach { part ->
            emit(GenerationEvent.Token(part))
            if (delayMillis > 0) delay(delayMillis)
        }
        emit(GenerationEvent.Done(result))
    }
}
