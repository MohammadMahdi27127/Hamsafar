package app.hamsafar.android.feature.sms

/** Cheap, deterministic receiver-side filter. It never calls the network. */
object SmsSpamFilter {
    enum class Decision { Eligible, HighConfidenceSpam, Uncertain }
    fun classify(text: String, sender: String): Decision {
        val n = SmsText.normalize(text)
        if (n.isBlank()) return Decision.Uncertain
        val strong = listOf("\u0628\u0631\u0646\u062f\u0647 \u0634\u062f\u06cc", "\u062c\u0627\u06cc\u0632\u0647 \u0646\u0642\u062f\u06cc", "\u0628\u0631\u062f\u0627\u0634\u062a \u063a\u06cc\u0631\u0645\u062c\u0627\u0632", "you won", "claim your prize", "urgent action required", "crypto investment")
        val links = Regex("https?://|www\\.")
        val marketing = listOf("\u062a\u062e\u0641\u06cc\u0641", "\u0641\u0631\u0648\u0634 \u0648\u06cc\u0698\u0647", "offer", "sale", "promo")
        val score = strong.count { n.contains(it) } + if (links.containsMatchIn(n) && marketing.any { n.contains(it) }) 1 else 0
        return when { score >= 2 -> Decision.HighConfidenceSpam; score == 1 -> Decision.Uncertain; else -> Decision.Eligible }
    }
}

object SmsText {
    fun normalize(value: String): String = value
        .replace('\u064a', '\u06cc').replace('\u0649', '\u06cc').replace('\u0643', '\u06a9')
        .replace('\u06c0', '\u0647').replace('\u0629', '\u0647').replace("\u200c", " ")
        .map { when (it) { '\u06f0' -> '0'; '\u06f1' -> '1'; '\u06f2' -> '2'; '\u06f3' -> '3'; '\u06f4' -> '4'; '\u06f5' -> '5'; '\u06f6' -> '6'; '\u06f7' -> '7'; '\u06f8' -> '8'; '\u06f9' -> '9'; else -> it } }
        .joinToString("").lowercase().replace(Regex("\\s+"), " ").trim()
}

/** Provider-neutral local intelligence. No model is bundled or remotely loaded. */
object SmsLocalIntelligence {
    const val IMPORTANT_THRESHOLD = 0.65f
    const val ANALYSIS_VERSION = 1
    val onDeviceModelAvailable: Boolean get() = false

    fun analyze(record: SmsIngestRecord, extraction: SmsExtraction): SmsAnalysisRecord {
        val text = SmsText.normalize(record.body)
        val category = when {
            extraction.intent == SmsSemanticIntent.otp -> "account_security"
            extraction.intent == SmsSemanticIntent.bank -> "banking_transaction"
            extraction.intent == SmsSemanticIntent.payment || extraction.intent == SmsSemanticIntent.transaction -> "payment"
            extraction.intent == SmsSemanticIntent.delivery -> "delivery"
            extraction.intent == SmsSemanticIntent.appointment || extraction.intent == SmsSemanticIntent.booking -> "appointment"
            extraction.intent == SmsSemanticIntent.discount || extraction.intent == SmsSemanticIntent.promo -> "discount_promotion"
            extraction.intent == SmsSemanticIntent.deadline -> "deadline"
            else -> "ordinary_information"
        }
        val urgent = listOf("\u0641\u0648\u0631\u06cc", "urgent", "\u0645\u0648\u0639\u062f", "deadline", "\u0633\u0631\u0631\u0633\u06cc\u062f", "\u0645\u0633\u062f\u0648\u062f").any(text::contains)
        val score = when { urgent -> 0.95f; category in setOf("banking_transaction", "payment", "delivery", "appointment", "deadline") -> 0.78f; extraction.confidence >= 0.75f -> 0.68f; else -> 0.35f }
        val summary = when (category) {
            "delivery" -> "delivery information"
            "banking_transaction" -> "banking transaction"
            "payment" -> "payment information"
            "appointment" -> "appointment or booking"
            "discount_promotion" -> "promotion or discount"
            "deadline" -> "deadline information"
            else -> "general information"
        }
        return SmsAnalysisRecord(
            analysisId = SmsIdentity.analysisId(record.id), recordId = record.id, category = category,
            importanceScore = score, confidence = extraction.confidence, summary = summary,
            extractionJson = extraction.toJson(), reason = if (urgent) "urgent_keyword" else "local_category_classifier",
            analysisVersion = ANALYSIS_VERSION, analyzedAtEpochMs = System.currentTimeMillis(),
        )
    }
}
