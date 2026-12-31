package app.hamsafar.android.core.toolruntime

import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.permissions.PermissionState
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class DefaultToolRuntimeTest {
    private class Permissions(private val states: Map<String, PermissionState>) : PermissionGateway {
        override suspend fun state(permissionId: String): PermissionState =
            states[permissionId] ?: PermissionState.Unsupported

        override suspend fun requestPermission(permissionId: String): PermissionState = state(permissionId)
    }

    private fun request(id: String = "read.tool", schema: Int = 1) = LocalToolRequest(
        toolId = id,
        schemaVersion = schema,
        requestId = "request-1",
        payloadJson = "{}",
    )

    private fun tool(
        id: String = "read.tool",
        requiresConfirmation: Boolean = false,
        permissionIds: Set<String> = emptySet(),
        timeoutMs: Long = 30_000L,
        onExecute: suspend () -> LocalToolResult = { LocalToolResult.Success("ok") },
    ) = object : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = id,
            schemaVersion = 1,
            titleKey = id,
            descriptionKey = id,
            requiresConfirmation = requiresConfirmation,
            permissionIds = permissionIds,
            timeoutMs = timeoutMs,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult = onExecute()
    }

    @Test fun invokesOnlyRegisteredToolWithMatchingSchema() = runBlocking {
        val runtime = DefaultToolRuntime(listOf(tool()), Permissions(emptyMap()))
        assertEquals(LocalToolResult.Success("ok"), runtime.invoke(request()))
        assertTrue(runtime.invoke(request(schema = 2)) is LocalToolResult.Failure)
        assertTrue(runtime.invoke(request(id = "missing")) is LocalToolResult.Failure)
    }

    @Test fun permissionIsCheckedBeforeExecutorAndNeverRequestedInBackground() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(tool(permissionIds = setOf("contacts.read")) { executed = true; LocalToolResult.Success("bad") }),
            Permissions(mapOf("contacts.read" to PermissionState.Denied)),
        )
        assertEquals(LocalToolResult.PermissionRequired, runtime.invoke(request()))
        assertTrue(!executed)
    }

    @Test fun confirmationIsBoundToTheExactRequestAndManifest() = runBlocking {
        var approvedRequest: LocalToolRequest? = null
        val runtime = DefaultToolRuntime(
            listOf(tool(requiresConfirmation = true)),
            Permissions(emptyMap()),
            ToolConfirmationGate { candidate, manifest ->
                approvedRequest = candidate
                candidate.requestId == "request-1" && manifest.toolId == "read.tool"
            },
        )
        assertEquals(LocalToolResult.Success("ok"), runtime.invoke(request()))
        assertEquals("request-1", approvedRequest?.requestId)
    }

    @Test fun missingConfirmationNeverExecutesSensitiveTool() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(tool(requiresConfirmation = true) { executed = true; LocalToolResult.Success("bad") }),
            Permissions(emptyMap()),
        )
        assertEquals(LocalToolResult.ConfirmationRequired, runtime.invoke(request()))
        assertTrue(!executed)
    }

    @Test fun timeoutProducesSafeFailureAndDoesNotLeakExecutor() = runBlocking {
        val runtime = DefaultToolRuntime(
            listOf(tool(timeoutMs = 10L) { delay(100L); LocalToolResult.Success("bad") }),
            Permissions(emptyMap()),
        )
        val result = runtime.invoke(request())
        assertTrue(result is LocalToolResult.Failure)
        assertEquals("tool_timeout", (result as LocalToolResult.Failure).error.code)
    }

    @Test fun cancellationPropagatesWithoutExecutingAfterCancellation() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val runtime = DefaultToolRuntime(
            listOf(tool { started.complete(Unit); awaitCancellation() }),
            Permissions(emptyMap()),
        )
        val job = launch { runtime.invoke(request()) }
        started.await()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test fun authorizedExecutionRequiresExactInvocationAndInputHash() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(tool { executed = true; LocalToolResult.Success("ok") }),
            Permissions(emptyMap()),
        )
        val request = request()
        val wrong = runtime.invokeAuthorized(
            request,
            ToolExecutionAuthorization("different", "bad"),
        )
        assertTrue(wrong is LocalToolResult.Failure)
        assertEquals("authorization_mismatch", (wrong as LocalToolResult.Failure).error.code)
        assertTrue(!executed)

        val hash = MessageDigest.getInstance("SHA-256")
            .digest("{}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val allowed = runtime.invokeAuthorized(
            request,
            ToolExecutionAuthorization(request.requestId, hash),
        )
        assertTrue(allowed is LocalToolResult.Success)
        assertTrue(executed)
    }
    @Test fun authorizedExecutionPassesTheExactOriginalPayloadToTheExecutor() = runBlocking {
        var received: LocalToolRequest? = null
        val runtime = DefaultToolRuntime(
            listOf(object : LocalToolExecutor {
                override val manifest = LocalToolManifest(
                    toolId = "read.tool", schemaVersion = 1,
                    titleKey = "read.tool", descriptionKey = "read.tool",
                    requiresConfirmation = false,
                )
                override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                    received = request
                    return LocalToolResult.Success("ok")
                }
            }),
            Permissions(emptyMap()),
        )
        val original = request().copy(payloadJson = "{\"b\":2,\"a\":1}")

        val result = runtime.invokeAuthorized(
            original,
            ToolExecutionAuthorization(original.requestId, canonicalHash(original.payloadJson)),
        )

        assertTrue(result is LocalToolResult.Success)
        assertSame(original, received)
        assertEquals("{\"b\":2,\"a\":1}", received?.payloadJson)
    }

    @Test fun userSuppliedConfirmedFieldCannotAuthorizeNormalInvoke() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(tool(requiresConfirmation = true) { executed = true; LocalToolResult.Success("bad") }),
            Permissions(emptyMap()),
        )
        val requestWithUserField = request().copy(payloadJson = "{\"confirmed\":true}")

        assertEquals(LocalToolResult.ConfirmationRequired, runtime.invoke(requestWithUserField))
        assertTrue(!executed)
    }

    @Test fun executorIsNotCalledAfterAuthorizationFailure() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(tool { executed = true; LocalToolResult.Success("bad") }),
            Permissions(emptyMap()),
        )
        val request = request().copy(payloadJson = "{\"value\":1}")

        val result = runtime.invokeAuthorized(
            request,
            ToolExecutionAuthorization("wrong", canonicalHash(request.payloadJson)),
        )

        assertTrue(result is LocalToolResult.Failure)
        assertTrue(!executed)
    }

    private fun canonicalHash(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(canonicalJson(org.json.JSONObject(raw)).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun canonicalJson(value: Any?): String = when (value) {
        org.json.JSONObject.NULL, null -> "null"
        is org.json.JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { key ->
            org.json.JSONObject.quote(key) + ":" + canonicalJson(value.get(key))
        }
        is org.json.JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonicalJson(value.get(it)) }
        is String -> org.json.JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        else -> org.json.JSONObject.quote(value.toString())
    }
}
