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
        val wrongInvocation = ToolExecutionAuthorization.fromValidatedDeviceAction(
            request, "different", canonicalToolInputHash(request.payloadJson),
        )
        assertEquals(null, wrongInvocation)
        assertTrue(!executed)

        val hash = canonicalToolInputHash(request.payloadJson)
        val authorization = requireNotNull(
            ToolExecutionAuthorization.fromValidatedDeviceAction(request, request.requestId, hash),
        )
        val allowed = runtime.invokeAuthorized(
            request,
            authorization,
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
            requireNotNull(
                ToolExecutionAuthorization.fromValidatedDeviceAction(
                    original, original.requestId, canonicalToolInputHash(original.payloadJson),
                ),
            ),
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

    @Test fun authorizationCannotBeReusedForAnotherToolOrSchema() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(
                tool { executed = true; LocalToolResult.Success("read") },
                tool(id = "other.tool") { executed = true; LocalToolResult.Success("other") },
            ),
            Permissions(emptyMap()),
        )
        val original = request()
        val authorization = requireNotNull(
            ToolExecutionAuthorization.fromValidatedDeviceAction(
                original, original.requestId, canonicalToolInputHash(original.payloadJson),
            ),
        )
        val differentTool = original.copy(toolId = "other.tool")
        assertTrue((runtime.invokeAuthorized(differentTool, authorization) as LocalToolResult.Failure).error.code == "authorization_mismatch")
        val differentSchema = original.copy(schemaVersion = 2)
        assertTrue((runtime.invokeAuthorized(differentSchema, authorization) as LocalToolResult.Failure).error.code == "authorization_mismatch")
        assertTrue(!executed)
    }

    @Test fun authorizationCannotBeReplayedAfterExecution() = runBlocking {
        var executions = 0
        val runtime = DefaultToolRuntime(
            listOf(tool { executions += 1; LocalToolResult.Success("ok") }),
            Permissions(emptyMap()),
        )
        val request = request()
        val authorization = requireNotNull(
            ToolExecutionAuthorization.fromValidatedDeviceAction(
                request, request.requestId, canonicalToolInputHash(request.payloadJson),
            ),
        )

        assertTrue(runtime.invokeAuthorized(request, authorization) is LocalToolResult.Success)
        val replay = runtime.invokeAuthorized(request, authorization)
        assertEquals("authorization_replayed", (replay as LocalToolResult.Failure).error.code)
        assertEquals(1, executions)
    }

    @Test fun mismatchedHashAndMissingPermissionFailBeforeExecutor() = runBlocking {
        var executed = false
        val request = request().copy(payloadJson = "{\"text\":\"sensitive\"}")
        val runtime = DefaultToolRuntime(
            listOf(tool(permissionIds = setOf("contacts.read")) { executed = true; LocalToolResult.Success("bad") }),
            Permissions(mapOf("contacts.read" to PermissionState.Denied)),
        )
        assertEquals(
            null,
            ToolExecutionAuthorization.fromValidatedDeviceAction(
                request, request.requestId, canonicalToolInputHash("{\"text\":\"tampered\"}"),
            ),
        )
        val authorization = requireNotNull(
            ToolExecutionAuthorization.fromValidatedDeviceAction(
                request, request.requestId, canonicalToolInputHash(request.payloadJson),
            ),
        )
        assertEquals(LocalToolResult.PermissionRequired, runtime.invokeAuthorized(request, authorization))
        assertTrue(!executed)
    }

    @Test fun executorIsNotCalledAfterAuthorizationFailure() = runBlocking {
        var executed = false
        val runtime = DefaultToolRuntime(
            listOf(tool { executed = true; LocalToolResult.Success("bad") }),
            Permissions(emptyMap()),
        )
        val request = request().copy(payloadJson = "{\"value\":1}")

        val authorization = ToolExecutionAuthorization.fromValidatedDeviceAction(
            request, "wrong", canonicalToolInputHash(request.payloadJson),
        )

        assertEquals(null, authorization)
        assertTrue(!executed)
    }


}
