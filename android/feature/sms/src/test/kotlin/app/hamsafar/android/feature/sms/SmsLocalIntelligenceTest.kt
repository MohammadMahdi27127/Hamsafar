package app.hamsafar.android.feature.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic, provider-neutral local intelligence. Verifies that every
 * eligible message is classified even when the user has no custom rule, that
 * ordinary messages are not escalated to "important", and that no derived
 * record ever carries the raw SMS body. No remote/on-device model is bundled,
 * so availability must be reported honestly and the deterministic path used.
 */
class SmsLocalIntelligenceTest {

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
    fun classifiesEligibleMessageWithoutAnyRuleAndKeepsRawBodyOutOfDerivedOutput() {
        val body = "مرسوله پستی شما امروز تحویل داده می‌شود"
        val analysis = SmsLocalIntelligence.analyze(record(body), SmsExtractor.extract(body))

        assertEquals("delivery", analysis.category)
        assertTrue(analysis.importanceScore >= SmsLocalIntelligence.IMPORTANT_THRESHOLD)
        assertEquals("delivery information", analysis.summary)
        assertEquals(SmsIdentity.analysisId("rec-1"), analysis.analysisId)
        assertEquals(SmsLocalIntelligence.ANALYSIS_VERSION, analysis.analysisVersion)
        // The raw body never appears in any derived, persisted field.
        assertFalse(analysis.extractionJson.contains(body))
        assertFalse(analysis.summary.contains(body))
    }

    @Test
    fun ordinaryMessageIsNotMarkedImportant() {
        val body = "سلام، حال شما چطور است"
        val analysis = SmsLocalIntelligence.analyze(record(body), SmsExtractor.extract(body))
        assertEquals("ordinary_information", analysis.category)
        assertTrue(analysis.importanceScore < SmsLocalIntelligence.IMPORTANT_THRESHOLD)
        assertEquals("local_category_classifier", analysis.reason)
    }

    @Test
    fun bankingIsImportantWhileOrdinaryPromotionIsNot() {
        val bankBody = "واریز ۵۰۰۰۰۰۰ ریال به حساب شما انجام شد"
        val bank = SmsLocalIntelligence.analyze(record(bankBody), SmsExtractor.extract(bankBody))
        assertEquals("banking_transaction", bank.category)
        assertTrue(bank.importanceScore >= SmsLocalIntelligence.IMPORTANT_THRESHOLD)

        val promoBody = "تخفیف ۳۰ درصد"
        val promo = SmsLocalIntelligence.analyze(record(promoBody), SmsExtractor.extract(promoBody))
        assertEquals("discount_promotion", promo.category)
        assertTrue(promo.importanceScore < SmsLocalIntelligence.IMPORTANT_THRESHOLD)
    }

    @Test
    fun urgentKeywordRaisesImportanceAndIsRecordedAsReason() {
        val body = "پرداخت فوری قبض برق"
        val analysis = SmsLocalIntelligence.analyze(record(body), SmsExtractor.extract(body))
        assertEquals("urgent_keyword", analysis.reason)
        assertTrue(analysis.importanceScore >= SmsLocalIntelligence.IMPORTANT_THRESHOLD)
    }

    @Test
    fun noOnDeviceModelIsClaimed() {
        assertFalse(SmsLocalIntelligence.onDeviceModelAvailable)
        val body = "مرسوله پستی شما ارسال شد"
        val analysis = SmsLocalIntelligence.analyze(record(body), SmsExtractor.extract(body))
        assertFalse(analysis.reason.lowercase().contains("llm"))
        assertFalse(analysis.reason.lowercase().contains("model"))
    }
}
