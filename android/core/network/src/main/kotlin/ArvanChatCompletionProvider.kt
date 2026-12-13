package app.hamsafar.android.core.network

import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Temporary, development-only direct Arvan Cloud AI implementation behind
 * [ChatCompletionProvider]. The API key is supplied by the composition
 * root only for debug builds (see :app BuildConfig + release guard); it
 * never appears in logs, errors, or source. Text conversation only: this
 * provider executes no tools and touches no Planner/Scanner state.
 */
data class ArvanDirectConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
)

class ArvanChatCompletionProvider(
    private val config: ArvanDirectConfig,
    private val client: OkHttpClient = defaultClient(),
    private val maxAttempts: Int = 3,
    private val backoffBaseMs: Long = 500L,
    private val maxRetryAfterMs: Long = 30_000L,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val jitterMs: () -> Long = { Random.nextLong(0L, 100L) },
) : ChatCompletionProvider {

    private val normalizedBaseUrl: String = config.baseUrl.trim().trimEnd('/')

    private fun isConfigured(): Boolean =
        normalizedBaseUrl.startsWith("https://") &&
            config.apiKey.isNotBlank() &&
            config.model.isNotBlank()

    override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome {
        if (!isConfigured()) {
            return ChatCompletionOutcome.Failure(ChatProviderError.NotConfigured)
        }
        val httpRequest = buildRequest(request, stream = false)
        var attempt = 0
        while (true) {
            attempt += 1
            when (val attemptResult = executeOnce(httpRequest)) {
                is HttpAttempt.Responded -> {
                    val code = attemptResult.statusCode
                    when {
                        code in 200..299 -> return parseCompletionBody(attemptResult.body)
                        code == 401 -> return failure(ChatProviderError.Unauthorized)
                        code == 403 -> return failure(ChatProviderError.Forbidden)
                        code == 429 -> {
                            val retryAfter = attemptResult.retryAfterMs
                            if (attempt >= maxAttempts) {
                                return failure(ChatProviderError.RateLimited(retryAfter))
                            }
                            sleeper((retryAfter ?: backoffMs(attempt)).coerceAtMost(maxRetryAfterMs))
                        }
                        code in 500..599 -> {
                            if (attempt >= maxAttempts) {
                                return failure(ChatProviderError.ServerError(code))
                            }
                            sleeper(backoffMs(attempt))
                        }
                        else -> return failure(ChatProviderError.ClientError(code))
                    }
                }
                is HttpAttempt.IoFailure -> {
                    if (attempt >= maxAttempts) {
                        return failure(ChatProviderError.NetworkError)
                    }
                    sleeper(backoffMs(attempt))
                }
            }
        }
    }

    override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> {
        if (!isConfigured()) {
            return kotlinx.coroutines.flow.flowOf(
                ChatStreamEvent.Failed(ChatProviderError.NotConfigured),
            )
        }
        val httpRequest = buildRequest(request, stream = true)
        return channelFlow {
            val call = client.newCall(httpRequest)
            val job = launch(Dispatchers.IO) {
                var receivedDelta = false
                var sawDone = false
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            trySend(
                                ChatStreamEvent.Failed(
                                    mapHttpError(
                                        statusCode = response.code,
                                        retryAfterMs = parseRetryAfter(response.header("Retry-After")),
                                    ),
                                ),
                            )
                            return@use
                        }
                        val source = response.body?.source()
                        if (source == null) {
                            trySend(ChatStreamEvent.Failed(ChatProviderError.MalformedResponse))
                            return@use
                        }
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            when (val parsed = ArvanSseParser.parseLine(line)) {
                                is ArvanSseParse.Delta -> {
                                    receivedDelta = true
                                    trySend(ChatStreamEvent.Delta(parsed.text))
                                }
                                ArvanSseParse.Done -> {
                                    sawDone = true
                                    trySend(ChatStreamEvent.Done)
                                    break
                                }
                                ArvanSseParse.ErrorEvent -> {
                                    trySend(ChatStreamEvent.Failed(ChatProviderError.ProviderStreamError))
                                    sawDone = true
                                    break
                                }
                                ArvanSseParse.Ignore -> Unit
                            }
                        }
                        if (!sawDone) {
                            if (receivedDelta) {
                                trySend(ChatStreamEvent.Done)
                            } else {
                                trySend(ChatStreamEvent.Failed(ChatProviderError.MalformedResponse))
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (!call.isCanceled()) {
                        trySend(ChatStreamEvent.Failed(ChatProviderError.NetworkError))
                    }
                } finally {
                    close()
                }
            }
            awaitClose {
                call.cancel()
                job.cancel()
            }
        }
    }

    private fun failure(error: ChatProviderError): ChatCompletionOutcome =
        ChatCompletionOutcome.Failure(error)

    private fun backoffMs(attempt: Int): Long {
        val shifted = backoffBaseMs shl (attempt - 1).coerceIn(0, 10)
        return shifted.coerceAtMost(MAX_BACKOFF_MS) + jitterMs()
    }

    private fun buildRequest(request: ChatCompletionRequest, stream: Boolean): Request {
        val messages = JSONArray()
        request.messages.forEach { message ->
            messages.put(
                JSONObject()
                    .put("role", message.role.wireValue)
                    .put("content", message.content),
            )
        }
        val payload = JSONObject()
            .put("model", config.model.trim())
            .put("stream", stream)
            .put("messages", messages)
        return Request.Builder()
            .url("$normalizedBaseUrl/chat/completions")
            .header("Authorization", "Bearer ${config.apiKey.trim()}")
            .header("Accept", if (stream) "text/event-stream" else "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private suspend fun executeOnce(request: Request): HttpAttempt =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resume(HttpAttempt.IoFailure(e))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use {
                            if (continuation.isActive) {
                                continuation.resume(
                                    HttpAttempt.Responded(
                                        statusCode = it.code,
                                        body = it.body?.string(),
                                        retryAfterMs = parseRetryAfter(it.header("Retry-After")),
                                    ),
                                )
                            }
                        }
                    }
                },
            )
        }

    private fun mapHttpError(statusCode: Int, retryAfterMs: Long?): ChatProviderError =
        when (statusCode) {
            401 -> ChatProviderError.Unauthorized
            403 -> ChatProviderError.Forbidden
            429 -> ChatProviderError.RateLimited(retryAfterMs)
            in 500..599 -> ChatProviderError.ServerError(statusCode)
            else -> ChatProviderError.ClientError(statusCode)
        }

    private sealed interface HttpAttempt {
        data class Responded(
            val statusCode: Int,
            val body: String?,
            val retryAfterMs: Long?,
        ) : HttpAttempt

        data class IoFailure(val cause: IOException) : HttpAttempt
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private const val MAX_BACKOFF_MS = 8_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // Mission minimum: 60s read timeout between chunks/response.
            .readTimeout(60, TimeUnit.SECONDS)
            // No overall call cap: streaming bodies may legitimately run
            // longer; the read timeout still bounds idle gaps.
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

        internal fun parseCompletionBody(body: String?): ChatCompletionOutcome {
            val text = try {
                val root = JSONObject(body.orEmpty())
                val choices = root.optJSONArray("choices")
                if (choices == null || choices.length() == 0) {
                    null
                } else {
                    val first = choices.optJSONObject(0)
                    val message = first?.optJSONObject("message")
                    message?.optString("content")
                }
            } catch (e: Exception) {
                return ChatCompletionOutcome.Failure(ChatProviderError.MalformedResponse)
            }
            return if (text.isNullOrBlank()) {
                ChatCompletionOutcome.Failure(ChatProviderError.EmptyResponse)
            } else {
                ChatCompletionOutcome.Success(text)
            }
        }

        internal fun parseRetryAfter(headerValue: String?): Long? {
            val value = headerValue?.trim().orEmpty()
            if (value.isEmpty()) return null
            value.toLongOrNull()?.let { seconds ->
                return if (seconds < 0) null else seconds * 1_000L
            }
            return try {
                val retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                Duration.between(Instant.now(), retryAt.toInstant())
                    .toMillis()
                    .coerceAtLeast(0L)
            } catch (e: Exception) {
                null
            }
        }
    }
}

private val ChatRole.wireValue: String
    get() = when (this) {
        ChatRole.SYSTEM -> "system"
        ChatRole.USER -> "user"
        ChatRole.ASSISTANT -> "assistant"
    }

internal sealed interface ArvanSseParse {
    data class Delta(val text: String) : ArvanSseParse
    data object Done : ArvanSseParse
    data object ErrorEvent : ArvanSseParse
    data object Ignore : ArvanSseParse
}

/** Minimal SSE line parser for OpenAI-compatible `data:` streams. */
internal object ArvanSseParser {
    fun parseLine(rawLine: String): ArvanSseParse {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith(":")) return ArvanSseParse.Ignore
        if (!line.startsWith("data:")) return ArvanSseParse.Ignore
        val payload = line.substringAfter("data:").trim()
        if (payload == "[DONE]") return ArvanSseParse.Done
        if (payload.isEmpty()) return ArvanSseParse.Ignore
        return try {
            val root = JSONObject(payload)
            if (root.has("error") && !root.isNull("error")) {
                ArvanSseParse.ErrorEvent
            } else {
                val choices = root.optJSONArray("choices")
                val first = choices?.optJSONObject(0)
                val delta = first?.optJSONObject("delta")
                val text = delta?.optString("content").orEmpty()
                if (text.isEmpty()) ArvanSseParse.Ignore else ArvanSseParse.Delta(text)
            }
        } catch (e: Exception) {
            // Malformed events are ignored; a later well-formed event or
            // [DONE] can still complete the stream.
            ArvanSseParse.Ignore
        }
    }
}
