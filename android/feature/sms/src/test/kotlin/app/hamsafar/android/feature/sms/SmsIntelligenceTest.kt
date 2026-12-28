package app.hamsafar.android.feature.sms

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsIntelligenceTest {

    private fun spec(
        status: SmsRuleStatus = SmsRuleStatus.active,
        sender: String = "snap",
        conditions: List<SmsContentCondition> = emptyList(),
        actions: List<SmsAction> = listOf(SmsAction.NotifyUser()),
        schedule: SmsSchedule? = null,
    ) = SmsRuleSpec(
        ruleId = "rule-1",
        name = "Snap deals",
        status = status,
        senderCondition = SmsSenderCondition(sender, "اسنپ"),
        contentConditions = conditions,
        schedule = schedule,
        actions = actions,
    )

    private fun record(body: String, sender: String = "Snap") = SmsIngestRecord(
        id = "rec-1",
        fingerprint = "fp-1",
        senderAddress = sender,
        body = body,
        receivedAtEpochMs = 1_700_000_000_000L,
        partsTotal = 1,
        partsReceived = 1,
        processingStatus = SmsRoomStore.STATUS_RECEIVED,
        skipReason = null,
        attemptCount = 0,
        updatedAtEpochMs = 1_700_000_000_000L,
    )

    @Test
    fun codecRoundTripsAllConditionsAndActions() {
        val original = spec(
            conditions = listOf(
                SmsContentCondition.Keyword("تخفیف"),
                SmsContentCondition.SemanticIntent(SmsSemanticIntent.discount, 0.8f),
                SmsContentCondition.MinimumDiscount(20),
                SmsContentCondition.MaximumDiscount(80),
                SmsContentCondition.ExpirationWindow(3, fromReceipt = true),
                SmsContentCondition.CurrencyThreshold(500000.0, SmsCurrencyComparator.greater),
                SmsContentCondition.ContainsUrl(true),
                SmsContentCondition.ContainsPromoCode(true),
            ),
            actions = listOf(
                SmsAction.NotifyUser("sms_monitoring_important", "high"),
                SmsAction.CreatePlannerProposal("Review offer"),
                SmsAction.CreateReminder("Use code", 1_800_000_000_000L, "Asia/Tehran"),
            ),
            schedule = SmsSchedule(
                activeWindows = listOf(SmsActiveWindow(null, 480, 1320)),
                quietHours = SmsQuietHours(1380, 420),
            ),
        )
        val encoded = SmsRuleCodec.encode(original)
        val decoded = SmsRuleCodec.decode(encoded)
        assertEquals(original, decoded)
        assertTrue(encoded.contains("\"ruleId\":\"rule-1\""))
        assertFalse(encoded.contains("rawBody"))
    }

    @Test
    fun codecRejectsRawBodyKeysUnknownStatusAndInvalidFields() {
        val withRawBody = """
            {
              "ruleId":"r","name":"n","status":"proposed",
              "senderCondition":{"value":"snap"},
              "contentConditions":[{"type":"keyword","value":"x","body":"raw sms"}],
              "actions":[{"type":"notify_user"}]
            }
        """.trimIndent()
        assertTrue(runCatching { SmsRuleCodec.decode(withRawBody) }.isFailure)

        val unknownStatus = """
            {
              "ruleId":"r","name":"n","status":"bogus",
              "senderCondition":{"value":"snap"},"contentConditions":[],"actions":[]
            }
        """.trimIndent()
        assertTrue(runCatching { SmsRuleCodec.decode(unknownStatus) }.isFailure)

        assertTrue(runCatching { SmsRuleCodec.encode(spec(sender = " ")) }.isFailure)
        assertTrue(runCatching {
            SmsRuleCodec.encode(spec(conditions = listOf(SmsContentCondition.MinimumDiscount(120))))
        }.isFailure)
        assertTrue(runCatching {
            SmsRuleCodec.encode(spec(conditions = listOf(SmsContentCondition.ExpirationWindow(0))))
        }.isFailure)
    }

    @Test
    fun statusTransitionTableMatchesLifecycle() {
        assertTrue(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.proposed, SmsRuleStatus.approved))
        assertTrue(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.approved, SmsRuleStatus.active))
        assertTrue(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.active, SmsRuleStatus.paused))
        assertTrue(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.paused, SmsRuleStatus.active))
        assertFalse(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.proposed, SmsRuleStatus.active))
        assertFalse(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.paused, SmsRuleStatus.proposed))
        assertTrue(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.active, SmsRuleStatus.active))
        assertFalse(SmsRuleCodec.validateStatusTransition(SmsRuleStatus.deleted, SmsRuleStatus.active))
    }

    @Test
    fun extractorParsesDiscountAmountPromoAndIntent() {
        val extraction = SmsExtractor.extract("Snap discount 20% off, code SAVE20, pay 150000 تومان, limited 3 days")
        assertEquals(SmsSemanticIntent.discount, extraction.intent)
        assertEquals(20, extraction.discountPercent)
        assertEquals(150000.0, extraction.amount!!, 0.01)
        assertEquals("Toman", extraction.currency)
        assertEquals("SAVE20", extraction.promoCode)
        assertNotNull(extraction.expiryEpochMs)
        assertTrue(extraction.confidence >= 0.7f)
        assertEquals(SmsConfidenceBucket.high, extraction.bucket)
    }

    @Test
    fun extractorHandlesPersianDigits() {
        val extraction = SmsExtractor.extract("تخفیف ۳۰ درصد تا ۲ روز، مبلغ ۵۰۰۰۰۰ ریال")
        assertEquals(SmsSemanticIntent.discount, extraction.intent)
        assertEquals(30, extraction.discountPercent)
        assertEquals(500000.0, extraction.amount!!, 0.01)
        assertEquals("Rial", extraction.currency)
    }

    @Test
    fun engineMatchesRuleAndKeepsRawBodyOutOfMatch() {
        val rawBody = "Snap discount 20% off code SAVE20"
        val rule = SmsRuleRecord(
            ruleId = "rule-1",
            name = "Snap deals",
            status = SmsRuleStatus.active.name,
            specJson = SmsRuleCodec.encode(
                spec(
                    conditions = listOf(
                        SmsContentCondition.Keyword("discount"),
                        SmsContentCondition.MinimumDiscount(15),
                        SmsContentCondition.ContainsPromoCode(true),
                        SmsContentCondition.SemanticIntent(SmsSemanticIntent.discount, 0.7f),
                    ),
                ),
            ),
            version = 1,
            createdInstruction = null,
            approvedAtEpochMs = null,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        )
        val engine = SmsRuleEngine(clockMs = { 1_700_000_000_000L })
        val outcome = engine.evaluateAll(
            record(rawBody),
            listOf(rule),
            SmsExtractor.extract(rawBody),
        )
        assertEquals(1, outcome.evaluations.size)
        assertTrue(outcome.evaluations.single().matched)
        assertEquals(1, outcome.matches.size)
        val match = outcome.matches.single()
        assertFalse(match.extractionJson.contains(rawBody))
        // Sanitized extracted fields (e.g. the promo code) are allowed; raw body is not.
        assertTrue(match.extractionJson.contains("SAVE20"))
        assertEquals("Snap", match.senderLabel)
    }

    @Test
    fun engineSkipsOtherSendersAndRespectsScheduleAndQuietHours() {
        val noon = LocalDateTime.of(2026, 1, 5, 12, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val engine = SmsRuleEngine(clockMs = { noon })
        val schedule = SmsSchedule(
            activeWindows = listOf(SmsActiveWindow(null, 13 * 60, 14 * 60)),
            quietHours = SmsQuietHours(11 * 60, 13 * 60),
        )
        val rule = SmsRuleRecord(
            ruleId = "rule-1",
            name = "Snap deals",
            status = SmsRuleStatus.active.name,
            specJson = SmsRuleCodec.encode(spec(schedule = schedule)),
            version = 1,
            createdInstruction = null,
            approvedAtEpochMs = null,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        )
        val body = "Snap discount 20%"
        val extraction = SmsExtractor.extract(body)

        val outside = engine.evaluateAll(record(body), listOf(rule), extraction)
        assertEquals(1, outside.evaluations.size)
        assertFalse(outside.evaluations.single().matched)
        assertEquals("outside_schedule", outside.evaluations.single().skipReason)
        assertTrue(outside.matches.isEmpty())

        val otherSender = engine.evaluateAll(record(body, sender = "OtherBank"), listOf(rule), extraction)
        assertTrue(otherSender.evaluations.isEmpty())
        assertTrue(otherSender.matches.isEmpty())

        assertTrue(engine.isWithinQuietHours(schedule, noon))
        assertEquals(3_601_000L, engine.quietHoursRemainingMs(schedule, noon))
        assertFalse(engine.isWithinQuietHours(schedule, noon + 2 * 60 * 60 * 1000))
        assertEquals(0L, engine.quietHoursRemainingMs(schedule, noon + 2 * 60 * 60 * 1000))
    }

    @Test
    fun deterministicIdentitySeparatesOwnersRecordsAndRules() {
        val matchA = SmsIdentity.matchId("account:a", "rec-1", "rule-1")
        assertEquals(matchA, SmsIdentity.matchId("account:a", "rec-1", "rule-1"))
        assertNotEquals(matchA, SmsIdentity.matchId("account:b", "rec-1", "rule-1"))
        assertNotEquals(matchA, SmsIdentity.matchId("account:a", "rec-2", "rule-1"))
        assertNotEquals(matchA, SmsIdentity.matchId("account:a", "rec-1", "rule-2"))
        assertEquals(64, matchA.length)

        val deliveryA = SmsIdentity.notificationDeliveryId("account:a", matchA)
        assertEquals(deliveryA, SmsIdentity.notificationDeliveryId("account:a", matchA))
        assertNotEquals(deliveryA, SmsIdentity.notificationDeliveryId("account:b", matchA))

        val notificationId = SmsIdentity.notificationId(matchA)
        assertTrue(notificationId > 0)
        assertEquals(notificationId, SmsIdentity.notificationId(matchA))
        assertNotEquals(
            SmsIdentity.notificationId("0".repeat(64)),
            SmsIdentity.notificationId("1".repeat(64)),
        )
        assertTrue(SmsIdentity.ownerTag("account:a").startsWith("sms-owner-"))
        assertFalse(SmsIdentity.ownerTag("account:a").contains("account"))
    }

    @Test
    fun engineProducesReplayStableMatchIdsPerOwner() {
        val body = "Snap discount 20% off code SAVE20"
        val rule = SmsRuleRecord(
            ruleId = "rule-1",
            name = "Snap deals",
            status = SmsRuleStatus.active.name,
            specJson = SmsRuleCodec.encode(spec()),
            version = 1,
            createdInstruction = null,
            approvedAtEpochMs = null,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        )
        val engine = SmsRuleEngine(clockMs = { 1_700_000_000_000L })
        val extraction = SmsExtractor.extract(body)

        val first = engine.evaluateAll(record(body), listOf(rule), extraction, "account:a")
        val replay = engine.evaluateAll(record(body), listOf(rule), extraction, "account:a")
        val otherOwner = engine.evaluateAll(record(body), listOf(rule), extraction, "account:b")
        val otherMessage = engine.evaluateAll(
            record(body).copy(id = "rec-2", fingerprint = "fp-2"),
            listOf(rule),
            extraction,
            "account:a",
        )

        assertEquals(first.matches.single().matchId, replay.matches.single().matchId)
        assertEquals(
            first.matches.single().matchId,
            SmsIdentity.matchId("account:a", "rec-1", "rule-1"),
        )
        assertNotEquals(first.matches.single().matchId, otherOwner.matches.single().matchId)
        assertNotEquals(first.matches.single().matchId, otherMessage.matches.single().matchId)
    }

    @Test
    fun sensitiveFilterFlagsOtpAndAllowsMarketing() {
        assertTrue(SmsSensitiveFilter.isSensitiveAuto("Your verification code is 482913"))
        assertTrue(SmsSensitiveFilter.isSensitiveAuto("کد تایید ۱۲۳۴۵۶"))
        assertTrue(SmsSensitiveFilter.isSensitiveAuto("رمز یکبار مصرف: 987654"))
        assertFalse(SmsSensitiveFilter.isSensitiveAuto("Snap discount 20% off today"))
        assertFalse(SmsSensitiveFilter.isSensitiveAuto("تخفیف ویژه ۳۰ درصد تا پایان هفته"))
    }

    @Test
    fun senderResolverMatchesBanksAndMasksPhones() {
        assertTrue(SmsSenderResolver.matches("bank_mellat", null, "10001234"))
        assertTrue(SmsSenderResolver.matches("bank", null, "300012345"))
        assertTrue(SmsSenderResolver.matches("bank_mellat", null, "Bank Mellat"))
        assertTrue(SmsSenderResolver.matches("snap", "اسنپ", "Snap"))
        assertFalse(SmsSenderResolver.matches("snap", null, "Bank Melli"))
        assertEquals("091***123", SmsSenderResolver.masked("0912123123"))
        assertEquals("Snap", SmsSenderResolver.masked("Snap"))
        assertNull(SmsSenderResolver.resolveAlias("unknown-address"))
    }

    @Test
    fun expirationWindowUsesReceiptReferenceWhenFromReceiptAndNowOtherwise() {
        val receipt = 1_700_000_000_000L
        val dayMs = 24L * 60 * 60 * 1000
        // Expiry is two days after receipt; "now" is five days after receipt.
        val extraction = SmsExtractor.extract("Snap discount").copy(expiryEpochMs = receipt + 2 * dayMs)
        val now = receipt + 5 * dayMs
        val engine = SmsRuleEngine(clockMs = { now })
        fun expiryRule(fromReceipt: Boolean) = SmsRuleRecord(
            ruleId = "rule-1",
            name = "Expiry",
            status = SmsRuleStatus.active.name,
            specJson = SmsRuleCodec.encode(
                spec(conditions = listOf(SmsContentCondition.ExpirationWindow(3, fromReceipt = fromReceipt))),
            ),
            version = 1,
            createdInstruction = null,
            approvedAtEpochMs = null,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        )

        // fromReceipt=true: reference is the message receipt time (2-day window -> match).
        val fromReceipt = engine.evaluateAll(record("Snap discount"), listOf(expiryRule(true)), extraction)
        assertTrue(fromReceipt.evaluations.single().matched)
        assertEquals(1, fromReceipt.matches.size)

        // fromReceipt=false: reference is "now" (the window has already passed).
        val fromNow = engine.evaluateAll(record("Snap discount"), listOf(expiryRule(false)), extraction)
        assertFalse(fromNow.evaluations.single().matched)
        assertTrue(fromNow.matches.isEmpty())
    }

    @Test
    fun senderScopedContentRuleDoesNotMatchUnrelatedContentFromSameSender() {
        val rule = SmsRuleRecord(
            ruleId = "rule-1",
            name = "Snap big discounts",
            status = SmsRuleStatus.active.name,
            specJson = SmsRuleCodec.encode(
                spec(conditions = listOf(SmsContentCondition.MinimumDiscount(15))),
            ),
            version = 1,
            createdInstruction = null,
            approvedAtEpochMs = null,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        )
        val engine = SmsRuleEngine(clockMs = { 1_700_000_000_000L })
        val body = "Snap hello, no numbers here"
        val outcome = engine.evaluateAll(record(body), listOf(rule), SmsExtractor.extract(body))

        // Sender matched (so it is a candidate), but the content condition failed.
        assertEquals(1, outcome.evaluations.size)
        assertFalse(outcome.evaluations.single().matched)
        assertEquals("conditions_not_met", outcome.evaluations.single().skipReason)
        assertTrue(outcome.matches.isEmpty())
    }

    @Test
    fun codecAcceptsRuleRevisionGreaterThanOneButRejectsNonPositive() {
        // The shared wire format uses `version` as a rule revision that the
        // backend increments on each edit; revisions > 1 must round-trip so
        // synced rule updates are not silently dropped.
        val revision2 = spec().copy(version = 2)
        val decoded = SmsRuleCodec.decode(SmsRuleCodec.encode(revision2))
        assertEquals(2, decoded.version)
        assertEquals(revision2, decoded)

        assertTrue(runCatching { SmsRuleCodec.encode(spec().copy(version = 0)) }.isFailure)
    }
}
