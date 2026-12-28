package app.hamsafar.android.feature.sms

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for SMS rule sync retry semantics: an incomplete batch must
 * surface as a retryable outcome without advancing the per-account cursor,
 * while applied changes, safe no-ops and successful batches behave exactly
 * as before. No Android Context, transport network or raw SMS content is
 * involved — only backend-issued rule lifecycle payloads.
 */
class SmsRuleSyncTest {

    private class FakeTarget : SmsRuleSyncTarget {
        val rules = LinkedHashMap<String, SmsRuleRecord>()
        override suspend fun ruleById(ruleId: String): SmsRuleRecord? = rules[ruleId]
        override suspend fun upsertRule(rule: SmsRuleRecord) { rules[rule.ruleId] = rule }
        override suspend fun deleteRule(ruleId: String) { rules.remove(ruleId) }
    }

    private class FakeCursors : SmsRuleCursorStore {
        val map = mutableMapOf<String, String>()
        override fun cursor(ownerKey: String): String? = map[ownerKey]
        override fun advance(ownerKey: String, nextCursor: String) { map[ownerKey] = nextCursor }
    }

    private class FakeTransport(var result: AppResult<ApiResponse>) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            return result
        }
    }

    private fun validChange(ruleId: String, entityVersion: Long, specVersion: Int = 1): String =
        """{"entity_type":"sms_rule","entity_version":$entityVersion,"operation":"upsert",""" +
            """"payload":{"command":{"rule_id":"$ruleId","status":"active","spec":{""" +
            """"ruleId":"$ruleId","name":"Bank alerts","status":"active",""" +
            """"senderCondition":{"value":"bank"},"contentConditions":[{"type":"keyword","value":"code"}],""" +
            """"actions":[{"type":"notify_user","channelId":"sms_monitoring_default"}],""" +
            """"executionLocation":"device","version":$specVersion}}}}"""

    private val malformedChange =
        """{"entity_type":"sms_rule","operation":"upsert","payload":{"command":{}}}"""

    private val nonRuleChange =
        """{"entity_type":"calendar_event","entity_version":4,"operation":"upsert","payload":{}}"""

    private fun pullPayload(changes: List<String>, nextCursor: String = "cursor-2"): String =
        """{"changes":[${changes.joinToString(",")}],"next_cursor":"$nextCursor"}"""

    private fun sync(
        transport: HamsafarApiTransport?,
        target: FakeTarget,
        cursors: FakeCursors,
        owner: String = "account:u1",
    ) = SmsRuleSync(transport, target, cursors, { owner }, { 1_000L })

    private fun success(payload: String) = FakeTransport(
        AppResult.Success(ApiResponse(statusCode = 200, bodyJson = payload)),
    )

    private fun record(ruleId: String, version: Int) = SmsRuleRecord(
        ruleId = ruleId, name = "existing", status = "active", specJson = "{}", version = version,
        createdInstruction = null, approvedAtEpochMs = null,
        createdAtEpochMs = 1L, updatedAtEpochMs = 1L,
    )

    @Test
    fun validThenMalformedChangeBlocksCursorAndSurfacesRetry() = runBlocking {
        val target = FakeTarget()
        val transport = success(
            pullPayload(listOf(validChange("r1", entityVersion = 1), malformedChange)),
        )
        val cursors = FakeCursors()
        assertEquals(SmsRuleSyncOutcome.PENDING_RETRY, sync(transport, target, cursors).pullAndApply())
        // The valid change stays applied for the redelivered batch.
        assertEquals(1, target.rules["r1"]?.version)
        // Cursor intentionally not advanced: the batch will be pulled again.
        assertTrue(transport.requests.isNotEmpty())
        assertNull(cursors.map["account:u1"])
    }

    @Test
    fun malformedBeforeValidChangeStillAppliesValidRuleWithoutLosingIt() = runBlocking {
        val target = FakeTarget()
        val transport = success(
            pullPayload(listOf(malformedChange, validChange("r2", entityVersion = 1))),
        )
        val cursors = FakeCursors()
        assertEquals(SmsRuleSyncOutcome.PENDING_RETRY, sync(transport, target, cursors).pullAndApply())
        assertNotNull(target.rules["r2"])
        assertNull(cursors.map["account:u1"])
    }

    @Test
    fun unsupportedRuleRevisionMismatchIsBlockedNotDiscarded() = runBlocking {
        val target = FakeTarget()
        // Spec revision 1 vs entity_version 3: the change cannot be trusted.
        val payload = pullPayload(listOf(validChange("r3", entityVersion = 3, specVersion = 1)))
        assertEquals(SmsRuleSyncOutcome.PENDING_RETRY, sync(success(payload), target, FakeCursors()).pullAndApply())
        assertNull(target.rules["r3"])
    }

    @Test
    fun successfulBatchAdvancesCursorAndRedeliveryIsIdempotent() = runBlocking {
        val target = FakeTarget()
        val transport = success(pullPayload(listOf(validChange("r1", entityVersion = 1))))
        val cursors = FakeCursors()
        assertEquals(
            SmsRuleSyncOutcome.COMPLETED,
            sync(transport, target, cursors).pullAndApply(),
        )
        assertEquals("cursor-2", cursors.map["account:u1"])
        assertNull(cursors.map["account:u2"])

        // Redelivery of the same applied change is a safe no-op that completes.
        assertEquals(
            SmsRuleSyncOutcome.COMPLETED,
            sync(transport, target, cursors).pullAndApply(),
        )
        assertEquals(setOf("r1"), target.rules.keys)
        assertEquals(1, target.rules["r1"]?.version)
        // The follow-up pull carried the persisted per-account cursor.
        assertTrue(transport.requests.last().bodyJson!!.contains("cursor-2"))
    }

    @Test
    fun staleAbsentDeleteAndNonRuleChangesNeverBlockAdvancement() = runBlocking {
        val target = FakeTarget().apply {
            upsertRule(record("r1", version = 2)) // newer local revision
        }
        val payload = pullPayload(
            listOf(
                validChange("r1", entityVersion = 1),          // stale revision
                """{"entity_type":"sms_rule","entity_version":5,"operation":"delete",""" +
                    """"payload":{"command":{"rule_id":"absent-rule","status":"deleted"}}}""",
                nonRuleChange,                                  // other entity type
                validChange("r3", entityVersion = 1),           // fresh valid rule
            ),
        )
        val cursors = FakeCursors()
        assertEquals(SmsRuleSyncOutcome.COMPLETED, sync(success(payload), target, cursors).pullAndApply())
        assertEquals("cursor-2", cursors.map["account:u1"])
        // Stale change did not overwrite the newer local revision.
        assertEquals(2, target.rules["r1"]?.version)
        assertNotNull(target.rules["r3"])
        assertNull(target.rules["absent-rule"])
    }

    @Test
    fun transportFailureBadPayloadAndMissingTransportStayPendingWithoutCursorAdvance() = runBlocking {
        val target = FakeTarget()
        val cursors = FakeCursors()

        val failing = FakeTransport(
            AppResult.Failure(AppError(code = "network", message = "offline", retryable = true)),
        )
        assertEquals(
            SmsRuleSyncOutcome.PENDING_RETRY,
            sync(failing, target, cursors).pullAndApply(),
        )

        val garbage = success("not-json")
        assertEquals(
            SmsRuleSyncOutcome.PENDING_RETRY,
            sync(garbage, target, cursors).pullAndApply(),
        )

        assertEquals(
            SmsRuleSyncOutcome.PENDING_RETRY,
            sync(null, target, cursors).pullAndApply(),
        )
        assertTrue(cursors.map.isEmpty())
        assertTrue(target.rules.isEmpty())
    }

    @Test
    fun deleteChangeRemovesExistingRuleAndCompletes() = runBlocking {
        val target = FakeTarget().apply { upsertRule(record("r1", version = 1)) }
        val payload = pullPayload(
            listOf(
                """{"entity_type":"sms_rule","entity_version":2,"operation":"delete",""" +
                    """"payload":{"command":{"rule_id":"r1","status":"deleted"}}}""",
            ),
        )
        val cursors = FakeCursors()
        assertEquals(
            SmsRuleSyncOutcome.COMPLETED,
            sync(success(payload), target, cursors).pullAndApply(),
        )
        assertNull(target.rules["r1"])
        assertEquals("cursor-2", cursors.map["account:u1"])
    }

    @Test
    fun unknownOperationIsBlockedAndNeverBecomesAnUpsert() = runBlocking {
        // "pause"/"create" exist as backend push/tool verbs, but the pull
        // contract for sms_rule only ever emits "upsert"/"delete".
        for (op in listOf("pause", "create", "update", "activate", "")) {
            val target = FakeTarget()
            val cursors = FakeCursors()
            val payload = pullPayload(
                listOf(
                    validChange("r1", entityVersion = 1).replace("\"operation\":\"upsert\"", "\"operation\":\"$op\""),
                ),
            )
            assertEquals(
                "operation '$op' must block the batch",
                SmsRuleSyncOutcome.PENDING_RETRY,
                sync(success(payload), target, cursors).pullAndApply(),
            )
            assertNull("operation '$op' must not create a rule", target.rules["r1"])
            assertNull(cursors.map["account:u1"])
        }
    }

    @Test
    fun invalidChangesEnvelopeIsPendingWithoutCursorAdvance() = runBlocking {
        val invalidPayloads = listOf(
            """{"next_cursor":"cursor-2"}""",                            // missing changes
            """{"changes":null,"next_cursor":"cursor-2"}""",
            """{"changes":{"entity_type":"sms_rule"},"next_cursor":"cursor-2"}""",
            """{"changes":"not-an-array","next_cursor":"cursor-2"}""",
            """{"changes":[]}""",                                        // missing next_cursor
        )
        for (payload in invalidPayloads) {
            val target = FakeTarget()
            val cursors = FakeCursors()
            assertEquals(
                "payload must be rejected: $payload",
                SmsRuleSyncOutcome.PENDING_RETRY,
                sync(success(payload), target, cursors).pullAndApply(),
            )
            assertTrue(cursors.map.isEmpty())
            assertTrue(target.rules.isEmpty())
        }
    }

    @Test
    fun explicitlyEmptyChangesArrayCompletesAndAdvancesCursor() = runBlocking {
        val target = FakeTarget()
        val cursors = FakeCursors()
        assertEquals(
            SmsRuleSyncOutcome.COMPLETED,
            sync(success("""{"changes":[],"next_cursor":"cursor-empty"}"""), target, cursors).pullAndApply(),
        )
        assertEquals("cursor-empty", cursors.map["account:u1"])
        assertTrue(target.rules.isEmpty())
    }

    @Test
    fun invalidEntityVersionsAreBlockedWithoutCursorAdvance() = runBlocking {
        // Zero, negative, non-numeric and beyond-Int-range entity versions.
        val badVersions = listOf("0", "-1", "\"1\"", "3000000000", "9223372036854775808")
        for (bad in badVersions) {
            val target = FakeTarget()
            val cursors = FakeCursors()
            val change = validChange("r1", entityVersion = 1)
                .replace("\"entity_version\":1", "\"entity_version\":$bad")
            val payload = pullPayload(listOf(change))
            assertEquals(
                "entity_version $bad must block the batch",
                SmsRuleSyncOutcome.PENDING_RETRY,
                sync(success(payload), target, cursors).pullAndApply(),
            )
            assertNull(target.rules["r1"])
            assertNull(cursors.map["account:u1"])
        }
    }

    @Test
    fun nonStringNextCursorIsRejectedWithoutApplyingChangesOrAdvancingCursor() = runBlocking {
        // Numeric, boolean, null, blank/whitespace, object and array cursors.
        val badCursors = listOf("42", "-1", "true", "null", "\"\"", "\"   \"", """{"a":1}""", "[1]")
        for (cursor in badCursors) {
            val target = FakeTarget()
            val cursors = FakeCursors()
            val payload = """{"changes":[${validChange("r1", entityVersion = 1)}],"next_cursor":$cursor}"""
            assertEquals(
                "next_cursor $cursor must reject the envelope",
                SmsRuleSyncOutcome.PENDING_RETRY,
                sync(success(payload), target, cursors).pullAndApply(),
            )
            // Invalid envelope => no change applied and cursor untouched.
            assertNull(target.rules["r1"])
            assertTrue(cursors.map.isEmpty())
        }
    }

    @Test
    fun validStringNextCursorStillCompletesAndAdvancesCursor() = runBlocking {
        val target = FakeTarget()
        val cursors = FakeCursors()
        assertEquals(
            SmsRuleSyncOutcome.COMPLETED,
            sync(
                success(pullPayload(listOf(validChange("r1", entityVersion = 1)), nextCursor = "cursor-9")),
                target, cursors,
            ).pullAndApply(),
        )
        assertEquals("cursor-9", cursors.map["account:u1"])
        assertNotNull(target.rules["r1"])
    }

    @Test
    fun malformedEntityTypeBlocksButValidNonSmsEntityTypeIsIgnored() = runBlocking {
        // Missing, null, non-string (number/boolean/object) and blank are
        // malformed and must block the batch.
        val malformedEntityTypes = listOf(
            """{"entity_version":1,"operation":"upsert","payload":{}}""",
            """{"entity_type":null,"entity_version":1,"operation":"upsert","payload":{}}""",
            """{"entity_type":7,"entity_version":1,"operation":"upsert","payload":{}}""",
            """{"entity_type":true,"entity_version":1,"operation":"upsert","payload":{}}""",
            """{"entity_type":{"x":1},"entity_version":1,"operation":"upsert","payload":{}}""",
            """{"entity_type":"","entity_version":1,"operation":"upsert","payload":{}}""",
        )
        for (change in malformedEntityTypes) {
            val target = FakeTarget()
            val cursors = FakeCursors()
            assertEquals(
                "malformed entity_type must block: $change",
                SmsRuleSyncOutcome.PENDING_RETRY,
                sync(success(pullPayload(listOf(change))), target, cursors).pullAndApply(),
            )
            assertTrue(cursors.map.isEmpty())
        }

        // A valid string entity_type other than sms_rule stays a safe no-op
        // and does not block cursor advancement.
        val target = FakeTarget()
        val cursors = FakeCursors()
        assertEquals(
            SmsRuleSyncOutcome.COMPLETED,
            sync(success(pullPayload(listOf(nonRuleChange))), target, cursors).pullAndApply(),
        )
        assertEquals("cursor-2", cursors.map["account:u1"])
        assertTrue(target.rules.isEmpty())
    }
}
