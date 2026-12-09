package com.hamsafar.app.data.ai

import com.hamsafar.app.domain.engine.ChatCompletionGateway
import com.hamsafar.app.domain.engine.ChatCompletionMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.ConnectException
import java.net.SocketException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import java.net.HttpURLConnection
import java.net.URL

class AiProviderException(
    val statusCode: Int? = null,
    val retryable: Boolean = false,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/** Direct HTTPS client for the OpenAI Chat Completions-compatible Arvan AIaaS endpoint. */
class ArvanCloudChatCompletionsClient(
    private val config: AiProviderConfig,
    private val connectTimeoutMillis: Int = 20_000,
    private val readTimeoutMillis: Int = 90_000
) : ChatCompletionGateway {

    override suspend fun complete(
        messages: List<ChatCompletionMessage>,
        temperature: Double,
        maxTokens: Int
    ): String = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            throw AiProviderException(message = "تنظیمات اتصال هوش مصنوعی کامل نیست؛ راهنمای AI_CONNECTION_SETUP.md را ببین.")
        }
        require(messages.isNotEmpty()) { "فهرست پیام‌های درخواست خالی است." }
        require(temperature in 0.0..2.0)
        require(maxTokens in 1..16_000)

        val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
        val payload = JSONObject()
            .put("model", config.model)
            .put("messages", JSONArray().apply {
                messages.forEach { message ->
                    put(JSONObject().put("role", message.role).put("content", message.content))
                }
            })
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
            .put("stream", false)

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Authorization", config.authorizationValue())
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }

        try {
            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val responseStream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = responseStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw mapHttpError(status).copyWithBody(responseText)

            val root = runCatching { JSONObject(responseText) }.getOrElse {
                throw AiProviderException(message = "پاسخ سرویس هوش مصنوعی JSON معتبر نبود.", cause = it)
            }
            val content = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.opt("content")
            val result = when (content) {
                is String -> content
                is JSONArray -> buildString {
                    for (i in 0 until content.length()) {
                        val item = content.optJSONObject(i)
                        append(item?.optString("text").orEmpty())
                    }
                }
                else -> ""
            }.trim()
            if (result.isBlank()) throw AiProviderException(message = "مدل پاسخ متنی برنگرداند.")
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AiProviderException) {
            throw error
        } catch (error: Exception) {
            throw mapTransportError(error)
        } finally {
            connection.disconnect()
        }
    }

    override fun stream(
        messages: List<ChatCompletionMessage>,
        temperature: Double,
        maxTokens: Int
    ): Flow<String> = flow {
        if (!config.isConfigured) {
            throw AiProviderException(message = "تنظیمات اتصال هوش مصنوعی کامل نیست؛ راهنمای AI_CONNECTION_SETUP.md را ببین.")
        }
        require(messages.isNotEmpty()) { "فهرست پیام‌های درخواست خالی است." }
        require(temperature in 0.0..2.0)
        require(maxTokens in 1..16_000)

        val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
        val payload = JSONObject()
            .put("model", config.model)
            .put("messages", JSONArray().apply {
                messages.forEach { message ->
                    put(JSONObject().put("role", message.role).put("content", message.content))
                }
            })
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
            .put("stream", true)

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMillis
            // A 1-second read timeout previously caused the SSE reader to spin forever while
            // the model was thinking. Use a real idle timeout; cancellation disconnects the
            // HttpURLConnection through the Job completion handler below.
            readTimeout = readTimeoutMillis
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Authorization", config.authorizationValue())
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
        }
        val cancellationHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { connection.disconnect() }
        try {
            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                val errorBody = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw mapHttpError(status).copyWithBody(errorBody)
            }

            var receivedAnyToken = false
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") break
                    val root = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val delta = root.optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.opt("content")
                    val token = when (delta) {
                        is String -> delta
                        is JSONArray -> buildString {
                            for (index in 0 until delta.length()) {
                                val part = delta.optJSONObject(index)
                                append(part?.optString("text").orEmpty())
                            }
                        }
                        else -> ""
                    }
                    if (token.isNotEmpty()) {
                        receivedAnyToken = true
                        emit(token)
                    }
                }
            }
            if (!receivedAnyToken) {
                throw AiProviderException(message = "جریان پاسخ آروان هیچ توکنی برنگرداند؛ پشتیبانی SSE مدل و Endpoint را بررسی کن.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AiProviderException) {
            throw error
        } catch (error: Exception) {
            throw mapTransportError(error)
        } finally {
            cancellationHandle?.dispose()
            connection.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun mapTransportError(error: Exception): AiProviderException {
        val cause = generateSequence(error as Throwable?) { it.cause }
            .firstOrNull {
                it is SocketTimeoutException || it is UnknownHostException || it is ConnectException ||
                    it is SSLException || it is SocketException
            } ?: error
        return when (cause) {
            is SocketTimeoutException -> AiProviderException(
                retryable = true,
                message = "پاسخ سرویس هوش مصنوعی در مهلت مقرر نرسید؛ اتصال را بررسی کن و دوباره تلاش کن.",
                cause = error
            )
            is UnknownHostException -> AiProviderException(
                retryable = true,
                message = "نشانی سرور هوش مصنوعی پیدا نشد؛ اینترنت یا DNS دستگاه را بررسی کن.",
                cause = error
            )
            is ConnectException -> AiProviderException(
                retryable = true,
                message = "اتصال به سرور هوش مصنوعی برقرار نشد؛ دسترسی شبکه یا وضعیت سرور را بررسی کن.",
                cause = error
            )
            is SSLHandshakeException -> AiProviderException(
                retryable = false,
                message = "مذاکره TLS با سرور هوش مصنوعی ناموفق بود؛ گواهی و تنظیمات امن سرور را بررسی کن.",
                cause = error
            )
            is SSLException -> AiProviderException(
                retryable = true,
                message = "ارتباط امن با سرور هوش مصنوعی ناپایدار شد؛ کمی بعد دوباره تلاش کن.",
                cause = error
            )
            is SocketException -> AiProviderException(
                retryable = true,
                message = "اتصال شبکه هنگام دریافت پاسخ قطع شد؛ دوباره تلاش کن.",
                cause = error
            )
            else -> AiProviderException(
                retryable = true,
                message = "درخواست به سرویس هوش مصنوعی کامل نشد؛ شبکه و Endpoint را بررسی کن.",
                cause = error
            )
        }
    }

    private fun AiProviderException.copyWithBody(body: String): AiProviderException {
        val safeBody = body.take(240).replace(Regex("[\r\n\t]+"), " ")
        return AiProviderException(
            statusCode = statusCode,
            retryable = retryable,
            message = if (safeBody.isBlank()) message.orEmpty() else "${message.orEmpty()} ($safeBody)",
            cause = this
        )
    }

    private fun mapHttpError(status: Int): AiProviderException = when (status) {
        401 -> AiProviderException(status, message = "خطای ۴۰۱: API Key یا پیشوند apikey معتبر نیست.")
        403 -> AiProviderException(status, message = "خطای ۴۰۳: Machine User دسترسی AIaaS ندارد یا قانون IAM ناقص است.")
        404 -> AiProviderException(status, message = "خطای ۴۰۴: آدرس Endpoint یا شناسه مدل اشتباه است؛ وجود /v1 را بررسی کن.")
        408, 425 -> AiProviderException(status, retryable = true, message = "پاسخ سرویس آروان به‌موقع آماده نشد؛ دوباره تلاش کن.")
        429 -> AiProviderException(status, retryable = true, message = "محدودیت درخواست آروان فعال شده است؛ کمی بعد دوباره تلاش می‌کنیم.")
        in 500..599 -> AiProviderException(status, retryable = true, message = "سرویس آروان موقتاً پاسخ‌گو نیست.")
        else -> AiProviderException(status, message = "سرویس هوش مصنوعی درخواست را با کد $status رد کرد.")
    }
}
