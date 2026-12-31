package app.hamsafar.android.feature.sms

import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the local-first `sms.read_messages` executor. The platform
 * SMS provider is faked through [SmsInboxSource]; ContentResolver behavior and
 * the real READ_SMS dialog are device-validation concerns, not unit tests.
 */
class SmsReadToolsTest {

    private val fixedNow = 1_800_000_000_000L

    private fun message(sender: String, minutesAgo: Int, body: String) =
        SmsInboxMessage(sender = sender, receivedAtEpochMs = fixedNow - minutesAgo.toLong() * 60_000, body = body)

    private fun tools(
        messages: List<SmsInboxMessage>,
        reads: MutableList<Int> = mutableListOf(),
        result: (() -> SmsInboxReadResult)? = null,
    ) = SmsReadTools(
        source = object : SmsInboxSource {
            override fun readRecent(scanLimit: Int): SmsInboxReadResult {
                reads.add(scanLimit)
                return result?.invoke() ?: SmsInboxReadResult.Success(messages.take(scanLimit))
            }
        },
        clockIso = { "2027-01-01T00:00:00Z" },
        nowEpochMs = { fixedNow },
    )

    private fun request(payload: String) = LocalToolRequest(
        toolId = SmsReadTools.TOOL_ID,
        schemaVersion = SmsReadTools.SCHEMA_VERSION,
        requestId = "invocation-1",
        payloadJson = payload,
    )

    private fun outputOf(payload: String, messages: List<SmsInboxMessage>): JSONObject = runBlocking {
        val result = tools(messages).executors().single().execute(request(payload))
        JSONObject((result as LocalToolResult.Success).outputJson)
    }

    @Test
    fun manifestRequiresReadSmsAndIsReadOnly() {
        val manifest = tools(emptyList()).executors().single().manifest
        assertEquals("sms.read_messages", manifest.toolId)
        assertEquals(1, manifest.schemaVersion)
        assertEquals(setOf("android.permission.READ_SMS"), manifest.permissionIds)
        assertFalse(manifest.requiresConfirmation)
        assertTrue(manifest.idempotent)
    }

    @Test
    fun existsModeAnswersYesNoWithoutReturningAnyContent() = runBlocking {
        val secret = "کد ورود شما ۱۲۳۴۵ است"
        val result = tools(listOf(message("30001234", 30, secret))).executors().single()
            .execute(request("""{"mode":"exists","sender_contains":"3000"}"""))
        val output = JSONObject((result as LocalToolResult.Success).outputJson)
        assertEquals("succeeded", output.getString("status"))
        assertTrue(output.getBoolean("exists"))
        assertEquals(1, output.getInt("matched_count"))
        assertEquals(0, output.getJSONArray("messages").length())
        // The private body must never appear anywhere in the exists answer.
        assertFalse(output.toString().contains(secret))
        assertFalse(output.toString().contains("1234"))
    }

    @Test
    fun latestModeReturnsOnlyTheNewestMatchingTruncatedSnippet() = runBlocking {
        val longBody = "م".repeat(500)
        val result = tools(
            listOf(
                message("30001234", 5, "پیام جدیدتر"),
                message("30001234", 90, longBody),
            ),
        ).executors().single().execute(request("""{"mode":"latest","sender_contains":"3000"}"""))
        val output = JSONObject((result as LocalToolResult.Success).outputJson)
        val messages = output.getJSONArray("messages")
        assertEquals(1, messages.length())
        val first = messages.getJSONObject(0)
        assertEquals("پیام جدیدتر", first.getString("snippet"))
        assertFalse(first.getBoolean("truncated"))
        assertEquals(2, output.getInt("matched_count"))

        val truncatedResult = tools(listOf(message("30001234", 5, longBody))).executors().single()
            .execute(request("""{"mode":"latest"}"""))
        val truncatedMessage = JSONObject((truncatedResult as LocalToolResult.Success).outputJson)
            .getJSONArray("messages").getJSONObject(0)
        assertEquals(SmsReadTools.MAX_SNIPPET_CHARS, truncatedMessage.getString("snippet").length)
        assertTrue(truncatedMessage.getBoolean("truncated"))
    }

    @Test
    fun listModeRespectsTheBoundedLimit() = runBlocking {
        val messages = (1..10).map { message("30001234", it, "پیام $it") }
        val result = tools(messages).executors().single().execute(request("""{"mode":"list","limit":4}"""))
        val output = JSONObject((result as LocalToolResult.Success).outputJson)
        assertEquals(4, output.getJSONArray("messages").length())
        assertEquals(10, output.getInt("matched_count"))

        val defaultLimit = tools(messages).executors().single().execute(request("""{"mode":"list"}"""))
        assertEquals(
            SmsReadTools.DEFAULT_LIST_LIMIT,
            JSONObject((defaultLimit as LocalToolResult.Success).outputJson).getJSONArray("messages").length(),
        )
    }

    @Test
    fun filtersAreAppliedLocallyAndCaseInsensitively() = runBlocking {
        val messages = listOf(
            message("+98 912 345 6789", 10, "SNAP discount 20%"),
            message("+98 912 345 6789", 20, "پیام بدون عبارت"),
            message("30009999", 30, "SNAP discount 20%"),
            message("+98 912 345 6789", 60 * 30, "SNAP discount 20%"),
        )
        // sender normalization: "+98 912 345 6789" matches "912345"
        val senderOnly = tools(messages).executors().single().execute(
            request("""{"mode":"list","sender_contains":"912345","since_hours":24}"""),
        )
        assertEquals(
            2,
            JSONObject((senderOnly as LocalToolResult.Success).outputJson).getInt("matched_count"),
        )
        // body filter is case-insensitive and combines with the time window
        val combined = tools(messages).executors().single().execute(
            request(
                """{"mode":"exists","sender_contains":"912345","body_contains":"snap","since_hours":24}""",
            ),
        )
        val output = JSONObject((combined as LocalToolResult.Success).outputJson)
        assertTrue(output.getBoolean("exists"))
        assertEquals(1, output.getInt("matched_count"))
    }

    @Test
    fun timeWindowIsEnforcedFromTheMessageTimestamp() = runBlocking {
        val result = tools(
            listOf(message("30001234", 60 * 48, "قدیمی"), message("30001234", 60, "جدید")),
        ).executors().single().execute(
            request("""{"mode":"exists","sender_contains":"3000","since_hours":24}"""),
        )
        assertEquals(
            1,
            JSONObject((result as LocalToolResult.Success).outputJson).getInt("matched_count"),
        )
    }

    @Test
    fun boundedScanIsReportedAsAnExplicitLimitation() = runBlocking {
        val messages = (1..SmsReadTools.SCAN_LIMIT).map { message("30001234", it, "پیام") }
        val result = tools(messages).executors().single().execute(request("""{"mode":"exists"}"""))
        val output = JSONObject((result as LocalToolResult.Success).outputJson)
        assertEquals("scan_window_capped", output.getJSONArray("limitations").getString(0))
    }

    @Test
    fun invalidInputIsRejectedBeforeReadingTheInbox() = runBlocking {
        val reads = mutableListOf<Int>()
        val executor = tools(listOf(message("1", 1, "x")), reads).executors().single()
        for (payload in listOf(
            """{"mode":"wipe"}""",
            """{"mode":"latest","limit":99}""",
            """{"mode":"latest","since_hours":0}""",
            "not-json",
        )) {
            val result = executor.execute(request(payload))
            assertEquals("INVALID_INPUT", (result as LocalToolResult.Failure).error.code)
        }
        assertTrue(reads.isEmpty())
    }

    @Test
    fun revokedPermissionDuringExecutionIsReturnedAsPermissionRequired() = runBlocking {
        // The runtime gate passed but the OS permission was revoked before the
        // read: this must map to the durable permission-pending state so the
        // SAME invocation can resume after re-granting, never to a terminal
        // failure and never to "no messages".
        val executor = tools(emptyList(), result = { SmsInboxReadResult.PermissionDenied })
            .executors().single()
        val result = executor.execute(request("""{"mode":"exists"}"""))
        assertTrue(result is LocalToolResult.PermissionRequired)
    }

    @Test
    fun unavailableProviderIsNeverAnEmptyInbox() = runBlocking {
        val executor = tools(emptyList(), result = { SmsInboxReadResult.QueryUnavailable })
            .executors().single()
        val result = executor.execute(request("""{"mode":"exists"}"""))
        val failure = result as LocalToolResult.Failure
        assertEquals("INBOX_UNAVAILABLE", failure.error.code)
        assertFalse(failure.error.retryable)
    }

    @Test
    fun emptyInboxIsAValidZeroResultDistinctFromFailure() = runBlocking {
        val result = tools(emptyList()).executors().single().execute(request("""{"mode":"exists"}"""))
        val output = JSONObject((result as LocalToolResult.Success).outputJson)
        assertEquals(0, output.getInt("matched_count"))
        assertFalse(output.getBoolean("exists"))
        assertEquals(0, output.getJSONArray("messages").length())
        assertEquals(0, output.getJSONArray("limitations").length())
    }

    @Test
    fun inputValidationMirrorsTheBackendManifest() = runBlocking {
        val reads = mutableListOf<Int>()
        val executor = tools(listOf(message("30001234", 1, "x")), reads).executors().single()
        for (payload in listOf(
            // unknown fields (backend additionalProperties=false)
            """{"mode":"exists","package":"x"}""",
            // null and non-string types
            """{"mode":null}""",
            """{"mode":5}""",
            """{"since_hours":null}""",
            """{"since_hours":"48"}""",
            """{"since_hours":48.5}""",
            """{"limit":null}""",
            """{"limit":"3"}""",
            """{"sender_contains":null}""",
            """{"sender_contains":["a"]}""",
            """{"body_contains":{} }""",
            // bounds identical to the backend schema
            """{"sender_contains":"${"x".repeat(101)}"}""",
            """{"body_contains":"${"x".repeat(201)}"}""",
        )) {
            val result = executor.execute(request(payload))
            assertEquals(
                "payload=$payload",
                "INVALID_INPUT",
                (result as LocalToolResult.Failure).error.code,
            )
        }
        assertTrue(reads.isEmpty())
    }

    @Test
    fun onlyDeclaredOutputFieldsAreEverReturned() {
        val output = outputOf("""{"mode":"latest"}""", listOf(message("30001234", 1, "سلام")))
        assertEquals(
            setOf("status", "observed_at", "matched_count", "exists", "messages", "limitations"),
            output.keys().asSequence().toSet(),
        )
    }
}
