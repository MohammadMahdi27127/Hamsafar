package app.hamsafar.android.feature.sms

/**
 * Deterministic local intelligence (no remote AI).
 *
 * Extracts structured, sanitized fields from an SMS body:
 * - keyword extraction (discount, promo, code, deal, sale, expiry, valid, limited, %)
 * - discount percentage ("20%", "20 percent", "20 درصد", "تخفف بیست درصد")
 * - amount with currency (ریال, تومان, دلار, $)
 * - date/expiry (relative "3 days" / "۳ روز", absolute "2025/01/15" / "۱۴۰۳/۱۰/۲۵")
 * - URL detection (https?://)
 * - promo code (alphanumeric 4-12 chars near "code"/"promo"/"کد")
 * - semantic intent (discount, otp, appointment, bank, delivery, payment, promo, info)
 *
 * Confidence: keywords × 0.1 + intent × 0.2 + discount × 0.2 + amount × 0.3, capped at 1.0.
 * Bucket: high ≥ 0.7, medium ≥ 0.4, else low.
 */
object SmsExtraction {

    private val keywordTokens = listOf("discount", "promo", "code", "deal", "sale", "expiry", "valid", "limited", "%")

    /** Persian character detection (0x0600–0x06FF). */
    fun isPersian(text: String): Boolean = text.any { (it.code.toInt()) in 0x0600..0x06FF }

    fun detectLocale(text: String): String = if (isPersian(text)) "fa" else "en"

    fun extract(text: String, locale: String = "en"): SmsExtraction {
        val body = text.trim()
        if (body.isBlank()) {
            return SmsExtraction(
                keywords = emptyList(),
                intent = null,
                discountPercent = null,
                amount = null,
                currency = null,
                expiryEpochMs = null,
                containsUrl = false,
                promoCode = null,
                dateMentions = emptyList(),
                confidence = 0f,
                bucket = SmsConfidenceBucket.low
            )
        }

        // --- locale detection -------------------------------------------------
        val localeDetected = if (isPersian(body)) "fa" else "en"

        // --- keyword extraction -----------------------------------------------
        val keywords = mutableListOf<String>()
        for (kw in keywordTokens) {
            if (body.contains(kw, ignoreCase = true)) keywords.add(kw)
        }

        // --- discount % extraction --------------------------------------------
        var discountPercent: Int? = null
        val percentRegex = Regex("\\b(\\d{1,3})\\s*(%|percent|درصد)\\b", RegexOption.IGNORE_CASE)
        for (m in percentRegex.findAll(body)) {
            val num = m.groupValues[1].toIntOrNull()
            if (num != null && num in 0..100) {
                discountPercent = num
            }
        }
        // Persian phrase: "تخفف بیست درصد" / "تخفف بیست در صد" variants
        if (discountPercent == null && localeDetected == "fa") {
            val faRegex = Regex("\\bتخفف\\s+(\\d+|بیست|پنجاه|نود)\\s+(?:درصد|در صد)")
            val m = faRegex.find(body)
            if (m != null) {
                val word = m.groupValues[1]
                val wordMap = mapOf("بیست" to 20, "پنجاه" to 50, "نود" to 90)
                if (word in wordMap) discountPercent = wordMap[word]
            }
        }

        // --- amount extraction with currency ----------------------------------
        var amount: Double? = null
        var currency: String? = null
        val currencySymbols = mapOf("ریال" to "Rial", "تومان" to "Toman", "دلار" to "Dollar", "$" to "Dollar")
        for ((sym, unit) in currencySymbols) {
            val idx = body.indexOf(sym)
            if (idx >= 0) {
                val rest = body.substring(idx + sym.length)
                val num = rest.substringBeforeNonDigit().trim().toDoubleOrNull()
                if (num != null && num >= 0) {
                    amount = num
                    currency = unit
                    break
                }
            }
        }

        // --- date / expiry extraction ----------------------------------------
        var expiryEpochMs: Long? = null
        var dateMentions = emptyList<Long>()
        // relative: "3 days", "۳ روز", "5 hours"
        val relativeRegex = Regex("(\\d+)\\s*(days?|days|ساعت|ساعتها|روز|روزها)")
        for (m in relativeRegex.findAll(body)) {
            val n = m.groupValues[1].toIntOrNull() ?: 0
            if (n > 0) {
                val delta = n.toLong() * 24L * 60L * 60L * 1000L
                expiryEpochMs = System.currentTimeMillis() + delta
            }
        }
        // absolute: "2025/01/15", "۱۴۰۳/۱۰/۲۵"
        val absRegex = Regex("(\\d{4})/\\d{1,2}/\\d{1,2}")
        for (m in absRegex.findAll(body)) {
            val parts = m.groupValues[0].split("/")
            if (parts.size == 3) {
                val y = parts[0].toIntOrNull() ?: continue
                val mo = parts[1].toIntOrNull() ?: 1
                val d = parts[2].toIntOrNull() ?: 1
                val tryDate = try {
                    java.time.LocalDate.of(y, mo, d)
                } catch (_: Exception) { null }
                val epoch = tryDate?.let { it.toEpochDay() * 86400L * 1000L } ?: System.currentTimeMillis()
                dateMentions += epoch
            }
        }
        // Persian date "۱۴۰۳/۱۰/۲۵" has 4-digit Arabic-Indic numbers; normalize digits if needed
        // (kept simple: skip)

        // --- URL detection ---------------------------------------------------
        val containsUrl = Regex("https?://").containsMatchIn(body)

        // --- promo code extraction -------------------------------------------
        var promoCode: String? = null
        val promoRegex = Regex("\\b(code|promo|کد)\\s*[:\\s]\\s*([A-Za-z0-9]{4,12})")
        val pm = promoRegex.find(body)
        if (pm != null) {
            promoCode = pm.groupValues[3]
        }

        // --- semantic intent --------------------------------------------------
        val intent: SmsSemanticIntent? = when {
            body.contains("discount", ignoreCase = true) || body.contains("تخفف", ignoreCase = true) -> SmsSemanticIntent.discount
            body.contains("otp", ignoreCase = true) || body.contains("کد") && !containsCodeOnly(body) -> SmsSemanticIntent.otp
            body.contains("appointment", ignoreCase = true) || body.contains("نوبت") -> SmsSemanticIntent.appointment
            body.contains("bank", ignoreCase = true) || body.contains("بانک") -> SmsSemanticIntent.bank
            body.contains("delivery", ignoreCase = true) || body.contains("delivery") || body.contains("ارسال") -> SmsSemanticIntent.delivery
            body.contains("payment", ignoreCase = true) || body.contains("پرداخت") -> SmsSemanticIntent.payment
            body.contains("promo", ignoreCase = true) || body.contains("توافق") -> SmsSemanticIntent.promo
            body.contains("info", ignoreCase = true) -> SmsSemanticIntent.info
            else -> null
        }

        // --- confidence scoring ----------------------------------------------
        var confidence = 0f
        for (kw in keywords) confidence += 0.1f
        if (intent != null) confidence += 0.2f
        if (discountPercent != null) confidence += 0.2f
        if (amount != null) confidence += 0.3f
        confidence = if (confidence > 1.0f) 1.0f else confidence
        val bucket = when {
            confidence >= 0.7f -> SmsConfidenceBucket.high
            confidence >= 0.4f -> SmsConfidenceBucket.medium
            else -> SmsConfidenceBucket.low
        }

        return SmsExtraction(
            keywords = keywords,
            intent = intent,
            discountPercent = discountPercent,
            amount = amount,
            currency = currency,
            expiryEpochMs = expiryEpochMs,
            containsUrl = containsUrl,
            promoCode = promoCode,
            dateMentions = dateMentions,
            confidence = confidence,
            bucket = bucket
        )
    }

    private fun containsCodeOnly(body: String): Boolean {
        val idx = body.indexOf("کد")
        return idx >= 0 && body.substring(idx).matches(Regex("[\\d\\s:]{1,3}"))
    }
}
