package com.hamsafar.app.domain.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Provider-neutral OpenAI-compatible chat request message. */
data class ChatCompletionMessage(
    val role: String,
    val content: String
)

/** Stable provider boundary; Arvan, a private proxy or a local server can implement this. */
interface ChatCompletionGateway {
    suspend fun complete(
        messages: List<ChatCompletionMessage>,
        temperature: Double = 0.2,
        maxTokens: Int = 3_000
    ): String

    /** Providers with SSE override this. The default keeps older/local gateways replaceable. */
    fun stream(
        messages: List<ChatCompletionMessage>,
        temperature: Double = 0.2,
        maxTokens: Int = 3_000
    ): Flow<String> = flow {
        val response = complete(messages, temperature, maxTokens)
        response.chunked(5).forEach { emit(it) }
    }
}
