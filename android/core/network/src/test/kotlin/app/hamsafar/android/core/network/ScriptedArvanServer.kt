package app.hamsafar.android.core.network

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/**
 * Test double for the Arvan endpoint. An OkHttp interceptor captures the
 * outgoing request (method/url/headers/body) and returns pre-scripted
 * responses, so serialization, auth headers, retry/backoff and error
 * mapping are exercised without any real network or credential.
 */
internal class ScriptedArvanServer {

    data class Recorded(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private val queue = ArrayDeque<(Request) -> Response>()
    val requests = CopyOnWriteArrayList<Recorded>()

    fun enqueue(factory: (Request) -> Response) {
        queue.addLast(factory)
    }

    fun enqueueJson(code: Int, body: String, retryAfter: String? = null) {
        enqueue { request -> buildResponse(request, code, body, retryAfter) }
    }

    fun enqueueIoFailure() {
        enqueue { throw IOException("scripted transport failure") }
    }

    /** Respond after [delayMs] so concurrent callers overlap in flight. */
    fun enqueueDelayedJson(code: Int, body: String, delayMs: Long) {
        enqueue { request ->
            Thread.sleep(delayMs)
            buildResponse(request, code, body, null)
        }
    }

    /** Block the response until [gate] is released, then respond. */
    fun enqueueGatedJson(code: Int, body: String, gate: CountDownLatch) {
        enqueue { request ->
            gate.await()
            buildResponse(request, code, body, null)
        }
    }

    fun enqueueSse(body: String, code: Int = 200) {
        enqueue { request ->
            buildResponse(
                request = request,
                code = code,
                body = body,
                retryAfter = null,
                contentType = "text/event-stream",
            )
        }
    }

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                val request = chain.request()
                requests += Recorded(
                    method = request.method,
                    url = request.url.toString(),
                    headers = request.headers.names()
                        .associateWith { name -> request.headers.values(name).joinToString(",") },
                    body = request.body?.let { body ->
                        Buffer().also { body.writeTo(it) }.readUtf8()
                    }.orEmpty(),
                )
                val responder = queue.removeFirstOrNull()
                    ?: throw IllegalStateException("No scripted response for ${request.url}")
                responder(request)
            },
        )
        .build()

    private fun buildResponse(
        request: Request,
        code: Int,
        body: String,
        retryAfter: String?,
        contentType: String = "application/json",
    ): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("scripted")
            .body(body.toResponseBody(contentType.toMediaType()))
        if (retryAfter != null) {
            builder.header("Retry-After", retryAfter)
        }
        return builder.build()
    }
}
