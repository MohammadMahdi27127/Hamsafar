package app.hamsafar.android.feature.scanner

import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the real `scanner.open_app` executor. The Android
 * [AppLauncher] is faked here; PackageManager/startActivity behavior itself is
 * Android-runtime behavior and is covered by device validation, not by these
 * unit tests.
 */
class AppLaunchToolsTest {

    private val confirmedLaunches = mutableListOf<String>()

    private fun tools(outcome: AppLaunchOutcome) = AppLaunchTools(
        launcher = { packageName ->
            confirmedLaunches.add(packageName)
            outcome
        },
        clockIso = { "2027-01-01T00:00:00Z" },
    )

    private fun request(payload: String) = LocalToolRequest(
        toolId = AppLaunchTools.TOOL_ID,
        schemaVersion = AppLaunchTools.SCHEMA_VERSION,
        requestId = "invocation-1",
        payloadJson = payload,
    )

    @Test
    fun manifestDeclaresTheRegisteredDeviceTool() {
        val manifest = tools(AppLaunchOutcome.LAUNCHED).executors().single().manifest
        assertEquals("scanner.open_app", manifest.toolId)
        assertEquals(1, manifest.schemaVersion)
        assertFalse(manifest.requiresConfirmation)
        assertTrue(manifest.permissionIds.isEmpty())
        assertTrue(manifest.idempotent)
    }

    @Test
    fun launchesVisiblePackageAndReturnsBoundedEnvelope() = runBlocking {
        val result = tools(AppLaunchOutcome.LAUNCHED).executors().single()
            .execute(request("""{"package_name":"app.hamsafar.android"}"""))
        assertEquals(listOf("app.hamsafar.android"), confirmedLaunches)
        val output = JSONObject((result as LocalToolResult.Success).outputJson)
        assertEquals("succeeded", output.getString("status"))
        assertTrue(output.getBoolean("opened"))
        assertEquals("app.hamsafar.android", output.getString("package_name"))
        // The scanner envelope contract (additionalProperties=false backend
        // schema) allows exactly these keys.
        val keys = output.keys().asSequence().toSet()
        assertEquals(
            setOf("status", "observed_at", "coverage", "limitations", "opened", "package_name"),
            keys,
        )
    }

    @Test
    fun reportsApplicationNotFoundWithoutPretendingSuccess() = runBlocking {
        val result = tools(AppLaunchOutcome.NOT_FOUND).executors().single()
            .execute(request("""{"package_name":"com.example.missing"}"""))
        val failure = result as LocalToolResult.Failure
        assertEquals("APPLICATION_NOT_FOUND", failure.error.code)
        assertFalse(failure.error.retryable)
    }

    @Test
    fun reportsLaunchFailureAsExecutionFailed() = runBlocking {
        val result = tools(AppLaunchOutcome.FAILED).executors().single()
            .execute(request("""{"package_name":"com.example.blocked"}"""))
        val failure = result as LocalToolResult.Failure
        assertEquals("EXECUTION_FAILED", failure.error.code)
    }

    @Test
    fun rejectsInvalidPackageIdentifiersBeforeAnyLaunch() = runBlocking {
        val executor = tools(AppLaunchOutcome.LAUNCHED).executors().single()
        for (payload in listOf(
            "{}",
            """{"package_name":""}""",
            """{"package_name":"nodots"}""",
            """{"package_name":".leading"}""",
            """{"package_name":"com..double"}""",
            """{"package_name":"com.example app"}""",
            """{"package_name":"com.example;rm -rf"}""",
            """{"package_name":"${"a".repeat(300)}"}""",
            "not-json",
        )) {
            val result = executor.execute(request(payload))
            val failure = result as LocalToolResult.Failure
            assertEquals("INVALID_INPUT", failure.error.code)
        }
        assertTrue(confirmedLaunches.isEmpty())
    }

    @Test
    fun extraPayloadFieldsCannotOverrideTheValidatedInput() = runBlocking {
        val result = tools(AppLaunchOutcome.LAUNCHED).executors().single().execute(
            request("""{"package_name":"app.hamsafar.android","confirmed":true,"tool_id":"other"}"""),
        )
        assertTrue(result is LocalToolResult.Success)
        assertEquals(listOf("app.hamsafar.android"), confirmedLaunches)
    }
}
