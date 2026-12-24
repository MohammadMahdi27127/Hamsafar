package app.hamsafar.android.feature.sms

import java.util.Locale
import java.util.regex.Pattern

/**
 * Local-only sensitive-message classifier. Runs entirely on-device.
 * Identifies OTP / one-time codes and other categories that must never be
 * processed by the monitoring rule engine, stored as extracted content, or
 * transmitted to any backend / remote AI.
 *
 * Implements a conservative, pattern-based approach for both English and
 * Persian (FA) messages. If any OTP pattern matches, the message is
 * classified as sensitive and excluded from rule evaluation.
 */
object SmsSensitiveFilter {

    private val otpPatternsEn = listOf(
        // Common English OTP patterns
        "\\b(?:your|the|verification|verification|one[- ]?time|login|authentication|security|access|confirmation|reset|verification)\\s*(?:code|password|pin|number|token)\\s*(?:is|:)?\\s*\\d{4,8}\\b",
        "\\b\\d{4,8}\\s*(?:is|:)?\\s*(?:your|the|verification|login|authentication|security|access|confirmation|reset|verification)\\s*(?:code|password|pin|number|token)\\b",
        "\\b(?:code|password|pin|number|token)\\s*(?:is|:)?\\s*\\d{4,8}\\b",
        "\\b(?:otp|one[- ]?time\\s*(?:password|code|pin))\\s*(?:is|:)?\\s*\\d{4,8}\\b",
        "\\b\\d{4,8}\\s*(?:otp|one[- ]?time\\s*(?:password|code|pin))\\b",
        // Banking/financial OTP
        "\\b(?:bank|transaction|transfer|withdrawal|deposit|payment)\\s*(?:otp|code|pin|verification)\\s*(?:is|:)?\\s*\\d{4,8}\\b",
        "\\b(?:verification|confirmation)\\s*(?:code|number)\\s*(?:is|:)?\\s*\\d{4,8}\\b",
        // Generic N-digit code with contextual words
        "\\b(?:please\\s*)?(?:use|enter|provide)\\s*(?:this|the)\\s*(?:code|pin|number|token)\\s*:?\\s*\\d{4,8}\\b",
        // Common formats: "Your code is 123456", "Code: 123456", "123456 is your code"
        "\\b(?:your|verification|authentication|login|security)\\s*(?:code|pin|number|token)\\s*(?:is|:)\\s*\\d{4,8}\\b"
    ).map { Pattern.compile(it, Pattern.CASE_INSENSITIVE) }

    private val otpPatternsFa = listOf(
        // Persian OTP patterns
        "کد\\s*(?:تأیید|تایید|ورود|احراز|امنیت|بازنشانی|فراموشی|تغییر)\\s*(?:رمز|کد|شماره|توکن)?\\s*(?:است|:)?\\s*\\d{4,8}",
        "\\d{4,8}\\s*(?:کد|شماره)\\s*(?:تأیید|تایید|ورود|احراز|امنیت|بازنشانی|فراموشی|تغییر)\\s*(?:رمز|کد|شماره|توکن)?",
        "رمز\\s*(?:یکبار مصرف|موقت|تأیید|تایید|ورود)\\s*(?:است|:)?\\s*\\d{4,8}",
        "\\d{4,8}\\s*(?:رمز|کد|شماره)\\s*(?:یکبار مصرف|موقت|تأیید|تایید|ورود)",
        "کد\\s*(?:تأیید|تایید|ورود|احراز)\\s*(?:است|:)?\\s*\\d{4,8}",
        "\\d{4,8}\\s*(?:است|:)\\s*کد\\s*(?:تأیید|تایید|ورود|احراز|امنیت|بازنشانی|فراموشی|تغییر)",
        "برای\\s*(?:تأیید|تایید|ورود|احراز)\\s*(?:کد|شماره)\\s*\\d{4,8}\\s*(?:را|را)?\\s*(?:وارد|استفاده)\\s*(?:کنید|نمایید)",
        "رمز\\s*\\d{4,8}\\s*(?:برای|است)",
        "کد\\s*\\d{4,8}"
    ).map { Pattern.compile(it) }

    private val persianDigits = mapOf(
        '۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4',
        '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9',
        '٠' to '0', '١' to '1', '٢' to '2', '٣' to '3', '٤' to '4',
        '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9',
    )

    private fun normalizeDigits(text: String): String = buildString(text.length) {
        for (c in text) append(persianDigits[c] ?: c)
    }

    // Sensitive categories beyond OTP
    private val sensitivePatternsEn = listOf(
        // Password reset links
        "(?i)\\b(?:reset|change|forgot)\\s*(?:your\\s*)?password\\b.*https?://",
        // 2FA backup codes
        "(?i)\\bbackup\\s*(?:code|codes)\\s*:?\\s*\\d+",
        // Credit card / banking sensitive info (conservative)
        "(?i)\\b(?:card|credit|debit)\\s*(?:number|ending\\s*in)\\s*\\d{4,}",
        // Login links with tokens
        "(?i)\\blogin\\s*(?:link|url)\\b.*https?://",
    ).map { Pattern.compile(it) }

    private val sensitivePatternsFa = listOf(
        // Password reset / link
        "بازنشانی\\s*رمز\\s*عبور.*https?://",
        "فراموشی\\s*رمز\\s*عبور.*https?://",
        "تغییر\\s*رمز\\s*عبور.*https?://",
        // Backup codes
        "کد\\s*(?:پشتیبان|پشتیبانی)\\s*:?\\s*\\d+",
        // Banking card info
        "شماره\\s*کارت\\s*(?:به\\s*پایان\\s*رسید|معتبر\\s*است|پایان\\s*یابد)?\\s*\\d{4,}",
    ).map { Pattern.compile(it) }

    /** Result of sensitive-message classification. */
    sealed class Result {
        data class Otp(val matchedPattern: String, val locale: String) : Result()
        data class Sensitive(val category: String, val matchedPattern: String, val locale: String) : Result()
        object Clean : Result()
    }

    /**
     * Classify the given message text. Returns Clean if no sensitive pattern
     * matched, otherwise the specific classification.
     */
    fun classify(text: String, locale: String = "en"): Result {
        val normalized = normalizeDigits(text.trim())
        if (normalized.isBlank()) return Result.Clean

        val patterns = when (locale.lowercase(Locale.ROOT)) {
            "fa", "persian" -> otpPatternsFa
            else -> otpPatternsEn
        }
        for (p in patterns) {
            val m = p.matcher(normalized)
            if (m.find()) {
                return Result.Otp(m.group(), locale)
            }
        }

        val sensitivePatterns = when (locale.lowercase(Locale.ROOT)) {
            "fa", "persian" -> sensitivePatternsFa
            else -> sensitivePatternsEn
        }
        for (p in sensitivePatterns) {
            val m = p.matcher(normalized)
            if (m.find()) {
                return Result.Sensitive("other", m.group(), locale)
            }
        }

        return Result.Clean
    }

    /**
     * Classify with default locale detection (simple heuristic: Persian char presence).
     */
    fun classifyAuto(text: String): Result {
        val hasPersian = text.any { c -> c in '\u0600'..'\u06FF' }
        return if (hasPersian) classify(text, "fa") else classify(text, "en")
    }

    /** Convenience: true if message should be excluded from rule processing. */
    fun isSensitive(text: String, locale: String = "en"): Boolean =
        classify(text, locale) != Result.Clean

    fun isSensitiveAuto(text: String): Boolean = classifyAuto(text) != Result.Clean
}
