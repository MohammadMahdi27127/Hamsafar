package app.hamsafar.android.feature.sms

/**
 * Deterministic local intelligence (no remote AI).
 *
 * Extracts structured, sanitized fields from an SMS body entirely on-device:
 * - keyword extraction (discount, promo, code, deal, sale, expiry, valid, limited, %)
 * - discount percent ("20%", "20 percent", "۲۰ درصد", "تخفیف بیست درصد")
 * - amount with currency (ریال, تومان, دلار, $)
 * - relative expiry ("3 days", "۳ روز") and absolute dates ("2025/01/15")
 * - URL detection (https?://)
 * - promo code (alphanumeric 4-12 chars near "code"/"promo"/"کد")
 * - semantic intent (discount, otp, appointment, bank, delivery, payment, promo, info)
 *
 * Confidence: keywords × 0.1 + intent × 0.2 + discount × 0.2 + amount × 0.3, capped at 1.0.
 * Bucket: high ≥ 0.7, medium ≥ 0.4, else low.
 *
 * The raw body is never returned and never leaves the device; only the
 * sanitized [SmsExtraction] is persisted or reported.
 */
object SmsExtractor {

    private val keywordTokens = listOf(
        "discount", "promo", "code", "deal", "sale", "expiry", "valid", "limited",
        "off", "%", "تخفیف", "کد", "جشنواره", "فروش", "ویژه", "حراج",
        "appointment", "booking", "reserved", "نوبت", "رزرو", "تایید",
        "bank", "transaction", "transfer", "withdrawal", "deposit", "payment",
        "بانک", "تراکنش", "برداشت", "واریز", "پرداخت", "مانده", "حساب",
        "delivery", "shipping", "parcel", "arriving", "مرسوله", "پستی", "ارسال",
        "deadline", "due", "bill", "مهلت", "تسویه", "صورتحساب"
    )

    /** Persian/Arabic-Indic digit ranges (۰-۹ and ٠-٩). */
    private val persianDigits = mapOf(
        '۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4',
        '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9',
        '٠' to '0', '١' to '1', '٢' to '2', '٣' to '3', '٤' to '4',
        '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9',
    )

    /** Persian character detection (0x0600–0x06FF). */
    fun isPersian(text: String): Boolean = text.any { it.code in 0x0600..0x06FF }

    fun detectLocale(text: String): String = if (isPersian(text)) "fa" else "en"

    /** Normalize Persian/Arabic digits to ASCII so numeric parsing works for FA bodies. */
    internal fun normalizeDigits(text: String): String = buildString(text.length) {
        for (c in text) append(persianDigits[c] ?: c)
    }

    fun extract(text: String, locale: String = "en"): SmsExtraction {
        val body = text.trim()
        if (body.isBlank()) return empty()
        val ascii = normalizeDigits(body)
        val localeDetected = if (isPersian(body)) "fa" else locale.ifBlank { "en" }

        // --- keyword extraction -----------------------------------------------
        val keywords = keywordTokens.filter { body.contains(it, ignoreCase = true) }

        // --- discount % extraction --------------------------------------------
        var discountPercent: Int? = null
        val percentRegex = Regex("""(\d{1,3})\s*(%|percent|درصد)""", RegexOption.IGNORE_CASE)
        for (m in percentRegex.findAll(ascii)) {
            m.groupValues[1].toIntOrNull()?.let { if (it in 0..100) discountPercent = it }
        }
        if (discountPercent == null && localeDetected == "fa") {
            val wordMap = mapOf(
                "بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50,
                "شصت" to 60, "هفتاد" to 70, "هشتاد" to 80, "نود" to 90,
            )
            val faRegex = Regex("""تخفیف\s+(\S+)\s+(?:درصد|در\s*صد)""")
            val m = faRegex.find(body)
            val token = m?.groupValues?.get(1)
            if (token != null) {
                discountPercent = token.toIntOrNull() ?: wordMap[token]
            }
        }

        // --- amount extraction with currency ----------------------------------
        var amount: Double? = null
        var currency: String? = null
        val currencySymbols = linkedMapOf(
            "ریال" to "Rial", "﷼" to "Rial", "تومان" to "Toman", "دلار" to "Dollar", "$" to "Dollar",
        )
        for ((sym, unit) in currencySymbols) {
            val idx = body.indexOf(sym)
            if (idx >= 0) {
                val prefix = ascii.substring(0, idx).trimEnd(' ', '\u00A0', ',', ':')
                val suffix = ascii.substring(idx + sym.length).trimStart(' ', '\u00A0', ',', ':')

                // Prefer a number directly adjacent to the currency symbol.
                val numAfter = if (suffix.firstOrNull()?.isDigit() == true) firstNumber(suffix) else null
                if (numAfter != null) {
                    amount = numAfter
                    currency = unit
                    break
                }

                val numBefore = if (prefix.lastOrNull()?.isDigit() == true) lastNumber(prefix) else null
                if (numBefore != null) {
                    amount = numBefore
                    currency = unit
                    break
                }
            }
        }

        // --- date / expiry / time extraction ----------------------------------
        var expiryEpochMs: Long? = null
        var paymentDeadlineEpochMs: Long? = null
        val dateMentions = mutableListOf<Long>()
        val timeMentions = mutableListOf<Long>()

        // Relative expiry
        val relativeRegex = Regex("""(\d{1,4})\s*(days?|hours?|روز|ساعت)""", RegexOption.IGNORE_CASE)
        for (m in relativeRegex.findAll(ascii)) {
            val n = m.groupValues[1].toIntOrNull() ?: continue
            val unit = m.groupValues[2].lowercase()
            if (n <= 0) continue
            val deltaMs = when {
                unit.startsWith("day") || unit == "روز" -> n.toLong() * 24L * 60L * 60L * 1000L
                else -> n.toLong() * 60L * 60L * 1000L
            }
            expiryEpochMs = System.currentTimeMillis() + deltaMs
        }

        // Absolute dates (YYYY/MM/DD or DD/MM/YYYY)
        val absRegex = Regex("""(\d{1,4})[/-](\d{1,2})[/-](\d{1,4})""")
        for (m in absRegex.findAll(ascii)) {
            val v1 = m.groupValues[1].toInt()
            val v2 = m.groupValues[2].toInt()
            val v3 = m.groupValues[3].toInt()
            
            var y: Int; var mo: Int; var d: Int
            if (v1 > 1900) { y = v1; mo = v2; d = v3 }
            else if (v3 > 1900) { y = v3; mo = v2; d = v1 }
            else continue

            if (y !in 1990..2200) continue
            val epoch = runCatching {
                java.time.LocalDate.of(y, mo, d).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull() ?: continue
            dateMentions += epoch
        }

        // Time extraction (HH:MM)
        val timeRegex = Regex("""(\d{1,2}):(\d{2})(?:\s*(am|pm|ق\.ظ|ب\.ظ))?""", RegexOption.IGNORE_CASE)
        for (m in timeRegex.findAll(ascii)) {
            var hh = m.groupValues[1].toInt()
            val mm = m.groupValues[2].toInt()
            val ampm = m.groupValues[3].lowercase()
            
            if (ampm == "pm" || ampm == "ب.ظ") {
                if (hh < 12) hh += 12
            } else if (ampm == "am" || ampm == "ق.ظ") {
                if (hh == 12) hh = 0
            }
            
            if (hh in 0..23 && mm in 0..59) {
                timeMentions += (hh * 60 + mm).toLong()
            }
        }

        // Payment deadline detection
        if (body.contains("مهلت") || body.contains("deadline") || body.contains("تسویه")) {
            paymentDeadlineEpochMs = expiryEpochMs ?: dateMentions.firstOrNull()
        }

        // --- URL detection ---------------------------------------------------
        val containsUrl = Regex("""https?://""", RegexOption.IGNORE_CASE).containsMatchIn(body)

        // --- promo code extraction -------------------------------------------
        var promoCode: String? = null
        val promoRegex = Regex("""(?:code|promo|کد)\s*[:\s]\s*([A-Za-z0-9]{4,12})""", RegexOption.IGNORE_CASE)
        promoRegex.find(body)?.let { promoCode = it.groupValues[1] }

        // --- semantic intent --------------------------------------------------
        val intent = detectIntent(body, containsUrl)

        // --- confidence scoring ----------------------------------------------
        var confidence = 0f
        confidence += keywords.size * 0.1f
        if (intent != null) confidence += 0.2f
        if (discountPercent != null) confidence += 0.2f
        if (amount != null) confidence += 0.3f
        confidence = confidence.coerceAtMost(1.0f)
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
            timeMentions = timeMentions,
            paymentDeadlineEpochMs = paymentDeadlineEpochMs,
            confidence = confidence,
            bucket = bucket,
        )
    }

    private fun detectIntent(body: String, containsUrl: Boolean): SmsSemanticIntent? {
        val lower = body.lowercase()
        return when {
            lower.contains("تخفیف") || lower.contains("discount") || lower.contains("off") || lower.contains("حراج") -> SmsSemanticIntent.discount
            lower.contains("نوبت") || lower.contains("appointment") -> SmsSemanticIntent.appointment
            lower.contains("رزرو") || lower.contains("booking") || lower.contains("reserved") -> SmsSemanticIntent.booking
            lower.contains("بانک") || lower.contains("bank") || lower.contains("تراکنش") ||
                lower.contains("برداشت") || lower.contains("واریز") || lower.contains("مانده") -> SmsSemanticIntent.bank
            lower.contains("ارسال") || lower.contains("delivery") || lower.contains("مرسوله") || lower.contains("پستی") -> SmsSemanticIntent.delivery
            lower.contains("پرداخت") || lower.contains("payment") || lower.contains("فاکتور") -> SmsSemanticIntent.payment
            lower.contains("مهلت") || lower.contains("deadline") || lower.contains("تسویه") -> SmsSemanticIntent.deadline
            lower.contains("تراکنش") || lower.contains("transaction") -> SmsSemanticIntent.transaction
            lower.contains("promo") || lower.contains("کد تخفیف") || lower.contains("جشنواره") -> SmsSemanticIntent.promo
            lower.contains("اطلاعیه") || lower.contains("info") || containsUrl -> SmsSemanticIntent.info
            else -> null
        }
    }

    /** First decimal/integer number found at the start of (or embedded in) a string. */
    private fun firstNumber(text: String): Double? =
        Regex("""\d[\d,]*(?:\.\d+)?""").find(text)?.value?.replace(",", "")?.toDoubleOrNull()

    /** Last decimal/integer number found in a string. */
    private fun lastNumber(text: String): Double? =
        Regex("""\d[\d,]*(?:\.\d+)?""").findAll(text).lastOrNull()?.value?.replace(",", "")?.toDoubleOrNull()

    private fun empty() = SmsExtraction(
        keywords = emptyList(),
        intent = null,
        discountPercent = null,
        amount = null,
        currency = null,
        expiryEpochMs = null,
        containsUrl = false,
        promoCode = null,
        dateMentions = emptyList(),
        timeMentions = emptyList(),
        paymentDeadlineEpochMs = null,
        confidence = 0f,
        bucket = SmsConfidenceBucket.low,
    )
}
