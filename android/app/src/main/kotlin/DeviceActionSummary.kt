package app.hamsafar.android

import org.json.JSONArray
import org.json.JSONObject

/**
 * Safe display summary for a pending device action.
 *
 * Security model (mirrors the backend confirmation-summary hardening):
 * - operation identity is always shown (Persian label + canonical tool id);
 * - payload parameters are rendered structurally, never as raw JSON;
 * - key matching is normalization-based (snake_case, camelCase, PascalCase,
 *   kebab-case, UPPERCASE, acronyms) and covers credentials, secrets,
 *   message content and user filter/search phrases;
 * - arrays whose contents cannot be classified as safe (package lists are the
 *   only allowlisted case) expose only their item count — never their items;
 * - limits (depth, key count, array items, scalar length, total length) are
 *   applied *before* rendering, with explicit omission markers;
 * - malformed or unsupported payloads fail closed (no raw text at all).
 *
 * Truncation is never used as a redaction mechanism: redaction happens first
 * and display bounds only follow it.
 */
object DeviceActionSummary {
    private const val REDACTED = "«محرمانه»"
    private const val MAX_VALUE_CHARS = 80
    private const val MAX_ITEMS = 5
    private const val MAX_DEPTH = 2
    private const val MAX_KEYS = 12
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

    /** Credential/secret concepts plus user filter/search phrase segments. */
    private val SENSITIVE_TOKENS = setOf(
        "token", "secret", "password", "passwd", "credential", "credentials",
        "authorization", "auth", "apikey", "otp", "pin", "cookie", "signature",
        "session", "private", "privatekey", "key",
        // User-provided filter/search phrases are content, not operation spec.
        "contains", "query", "phrase", "search",
    )

    /** Message/content-bearing concepts (raw bodies, transcripts, history). */
    private val CONTENT_TOKENS = setOf(
        "body", "bodies", "content", "contents", "message", "messages",
        "text", "texts", "raw", "raws", "history", "email", "emails",
    )

    /** Whole-key aliases that carry content even under generic naming. */
    private val CONTENT_KEYS = setOf(
        "sms_body", "message_body", "raw_body", "raw_text", "text_content",
        "message_content", "conversation_history", "notification_content",
        "sms_messages", "email_messages", "message_bodies", "raw_texts",
    )

    /** The only arrays whose primitive items are safe and useful to show. */
    private val SAFE_ARRAY_KEYS = setOf("packages", "package_names", "permissions")

    fun summary(toolName: String, payloadJson: String): String {
        val label = OPERATION_LABELS[toolName]
        val identity = if (label != null) "«$label» ($toolName)" else "«$toolName»"
        val base = "ابزار دستگاه $identity برای ادامه به تصمیم شما نیاز دارد."
        val details = safeDetails(payloadJson)
        // Redaction happens before this cosmetic bound; the ellipsis is
        // explicit and never used as a secrecy mechanism.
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
        return if (rendered.length > MAX_TOTAL_CHARS) {
            rendered.take(MAX_TOTAL_CHARS) + "…"
        } else {
            rendered
        }
    }

    private fun renderObject(payload: JSONObject, depth: Int): String {
        // Key cap is applied before any value is rendered.
        val keys = payload.keys().asSequence().toList().sorted()
        val visibleKeys = keys.take(MAX_KEYS)
        val parts = visibleKeys.mapNotNull { key ->
            "$key=${renderValue(key, payload.opt(key), depth)}"
        }
        val omittedKeys = keys.size - visibleKeys.size
        val joined = parts.joinToString("; ")
        return if (omittedKeys > 0) {
            if (joined.isEmpty()) "… (+$omittedKeys کلید نمایش داده نشد)"
            else "$joined … (+$omittedKeys کلید نمایش داده نشد)"
        } else {
            joined
        }
    }

    private fun renderValue(key: String, value: Any?, depth: Int): String {
        if (isSensitive(key)) return REDACTED
        return when (value) {
            null, JSONObject.NULL -> "null"
            is JSONObject ->
                if (depth >= MAX_DEPTH) "{…}" else "{" + renderObject(value, depth + 1) + "}"
            is JSONArray -> renderArray(key, value, depth)
            is Boolean -> if (value) "true" else "false"
            is Number -> value.toString()
            else -> scalar(value.toString())
        }
    }

    /**
     * Arrays are content by default: only allowlisted keys (installed package
     * and permission lists) render their primitive items. Everything else —
     * including nested arrays/objects and generic containers — exposes only
     * the item count so message/private content can never leak through an
     * array.
     */
    private fun renderArray(key: String, value: JSONArray, depth: Int): String {
        val count = value.length()
        if (count == 0) return "[]"
        if (!isSafeArrayKey(key) || depth >= MAX_DEPTH) {
            return "[$count مورد؛ محتوا نمایش داده نشد]"
        }
        val shown = (0 until minOf(count, MAX_ITEMS)).joinToString("، ") { index ->
            when (val item = value.opt(index)) {
                is JSONObject, is JSONArray -> REDACTED
                else -> renderValue("", item, depth + 1)
            }
        }
        val remaining = count - MAX_ITEMS
        return if (remaining > 0) "[$shown … (+$remaining مورد)]" else "[$shown]"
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

    /** Splits any naming convention into lowercase snake_case segments. */
    private fun keyParts(key: String): List<String> {
        val withBoundaries = key
            .replace(Regex("([a-z0-9])([A-Z])"), "$1_$2")
            .replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1_$2")
        return withBoundaries.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .split('_')
            .filter { it.isNotEmpty() }
    }

    private fun isSensitive(key: String): Boolean {
        val parts = keyParts(key)
        if (parts.isEmpty()) return false
        val normalized = parts.joinToString("_")
        if (normalized in CONTENT_KEYS || normalized in SENSITIVE_TOKENS) return true
        return parts.any { it in SENSITIVE_TOKENS || it in CONTENT_TOKENS }
    }

    private fun isSafeArrayKey(key: String): Boolean =
        keyParts(key).joinToString("_") in SAFE_ARRAY_KEYS
}
