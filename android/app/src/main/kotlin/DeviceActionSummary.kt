package app.hamsafar.android

import org.json.JSONArray
import org.json.JSONObject

/**
 * Safe display summary for a pending device action (Stage 1 closure).
 *
 * Truncation is not redaction: the previous implementation showed the first
 * 220 raw characters of the invocation payload. This renderer applies the
 * same principles as the backend confirmation-summary security (credential/
 * content redaction) before any display bound:
 *
 * - operation identity (Persian label when known + canonical tool id);
 * - parameters rendered structurally, never as raw JSON;
 * - sensitive keys (tokens, secrets, credentials, sessions, signatures, …)
 *   are replaced with an explicit redaction marker;
 * - raw message/body content and user-supplied filter/search phrases are
 *   never displayed;
 * - nested objects/arrays are depth- and item-limited with explicit omission
 *   markers, and the total length is bounded only after redaction;
 * - malformed or non-object payloads fail closed (no details shown).
 */
object DeviceActionSummary {
    private const val REDACTED = "«محرمانه»"
    private const val MAX_VALUE_CHARS = 80
    private const val MAX_ITEMS = 5
    private const val MAX_DEPTH = 2
    private const val MAX_TOTAL_CHARS = 240
    private const val MAX_SUMMARY_CHARS = 320

    private val OPERATION_LABELS = mapOf(
        "scanner.open_app" to "اجرای برنامه",
        "scanner.open_app_settings" to "باز کردن تنظیمات برنامه",
        "sms.read_messages" to "خواندن پیامک‌ها",
        "scanner.get_usage_stats" to "بررسی آمار استفاده از برنامه‌ها",
        "scanner.find_large_files" to "جستجوی فایل‌های بزرگ",
        "scanner.find_old_files" to "جستجوی فایل‌های قدیمی",
        "scanner.get_device_info" to "دریافت اطلاعات دستگاه",
        "scanner.list_installed_apps" to "فهرست برنامه‌های نصب‌شده",
    )

    /** Credential/secret key segments; also user filter/search phrase keys. */
    private val SENSITIVE_TOKENS = setOf(
        "token", "secret", "password", "passwd", "credential", "credentials",
        "authorization", "auth", "apikey", "api_key", "otp", "pin", "cookie",
        "signature", "session", "privatekey", "private",
        // User-provided filter/search phrases are content, not operation spec.
        "contains", "query", "phrase", "search",
    )

    /** Exact keys that carry raw message/body content. */
    private val CONTENT_KEYS = setOf(
        "body", "content", "raw", "raw_body", "raw_text", "message_body",
        "sms_body", "text_content", "message_content", "text", "message",
    )

    fun summary(toolName: String, payloadJson: String): String {
        val label = OPERATION_LABELS[toolName]
        val identity = if (label != null) "«$label» ($toolName)" else "«$toolName»"
        val base = "ابزار دستگاه $identity برای ادامه به تصمیم شما نیاز دارد."
        val details = safeDetails(payloadJson)
        // Redaction happens before this cosmetic bound; ellipsis is explicit
        // and never used as a secrecy mechanism.
        val composed = if (details == null) base else "$base جزئیات: $details"
        return if (composed.length > MAX_SUMMARY_CHARS) {
            composed.take(MAX_SUMMARY_CHARS) + "…"
        } else {
            composed
        }
    }

    private fun safeDetails(payloadJson: String): String? {
        val cleaned = payloadJson.trim()
        if (cleaned.isEmpty()) return null
        // Fail closed: only a JSON object is interpretable; anything else is
        // shown as no details rather than raw text.
        val payload = runCatching { JSONObject(cleaned) }.getOrNull() ?: return null
        val rendered = renderObject(payload, 0)
        if (rendered.isBlank()) return null
        if (rendered.length > MAX_TOTAL_CHARS) {
            return rendered.take(MAX_TOTAL_CHARS) + "…"
        }
        return rendered
    }

    private fun renderObject(payload: JSONObject, depth: Int): String {
        val parts = payload.keys().asSequence().toList().sorted().mapNotNull { key ->
            val raw = payload.opt(key)
            val rendered = renderValue(key, raw, depth)
            "$key=$rendered"
        }
        return parts.joinToString("; ")
    }

    private fun renderValue(key: String, value: Any?, depth: Int): String {
        if (isSensitive(key)) return REDACTED
        return when (value) {
            null, JSONObject.NULL -> "null"
            is JSONObject ->
                if (depth >= MAX_DEPTH) "{…}" else "{" + renderObject(value, depth + 1) + "}"
            is JSONArray -> {
                if (depth >= MAX_DEPTH) {
                    "[…]"
                } else {
                    val shown = (0 until minOf(value.length(), MAX_ITEMS))
                        .joinToString("، ") { renderValue("", value.opt(it), depth + 1) }
                    val remaining = value.length() - MAX_ITEMS
                    if (remaining > 0) "[$shown … (+$remaining مورد)]" else "[$shown]"
                }
            }
            is Boolean -> if (value) "true" else "false"
            is Number -> value.toString()
            else -> scalar(value.toString())
        }
    }

    private fun scalar(text: String): String {
        val flat = text.replace('\r', ' ').replace('\n', ' ')
            .replace(Regex("\\s+"), " ").trim()
        return if (flat.length > MAX_VALUE_CHARS) {
            flat.take(MAX_VALUE_CHARS) + "…+${flat.length - MAX_VALUE_CHARS}"
        } else {
            flat
        }
    }

    private fun isSensitive(key: String): Boolean {
        val normalized = key.trim().lowercase().replace('-', '_')
        if (normalized in CONTENT_KEYS || normalized in SENSITIVE_TOKENS) return true
        return normalized.split('_').any { it in SENSITIVE_TOKENS }
    }
}
