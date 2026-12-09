package com.hamsafar.app.engine.ai

import com.hamsafar.app.domain.engine.ChatCompletionGateway
import com.hamsafar.app.domain.engine.ChatCompletionMessage
import com.hamsafar.app.domain.plugins.BaleAnalysisBatch
import com.hamsafar.app.domain.plugins.BaleInsightDraft
import com.hamsafar.app.domain.plugins.BaleInsightType
import com.hamsafar.app.domain.plugins.BaleMessageAnalyzer
import com.hamsafar.app.domain.plugins.BaleStoredMessage
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

class BaleAnalysisFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Sends only user-authorized selected-chat batches and stores compact structured insights, never raw AI output. */
class ArvanBaleMessageAnalyzer(
    private val gateway: ChatCompletionGateway
) : BaleMessageAnalyzer {
    override suspend fun analyze(messages: List<BaleStoredMessage>): BaleAnalysisBatch {
        require(messages.isNotEmpty()) { "بسته پیام برای تحلیل خالی است." }
        val chatId = messages.first().chatId
        require(messages.all { it.chatId == chatId }) { "پیام‌های چند گفتگو نباید در یک درخواست ترکیب شوند." }

        val input = JSONArray().apply {
            messages.forEach { message ->
                put(
                    JSONObject()
                        .put("id", message.id)
                        .put("sender", message.sender.take(80))
                        .put("text", message.body.take(1_800))
                        .put("timestamp_millis", message.timestampMillis)
                        .put("outgoing", message.isOutgoing)
                )
            }
        }
        val response = gateway.complete(
            listOf(
                ChatCompletionMessage("system", BALE_ANALYSIS_SYSTEM_PROMPT),
                ChatCompletionMessage("user", "پیام‌های یک گفتگوی مجاز را بررسی کن. خروجی فقط JSON باشد:\n${input}")
            ),
            temperature = 0.1,
            maxTokens = 4_000
        )
        val root = runCatching { JSONObject(extractJsonObject(response)) }.getOrElse {
            throw BaleAnalysisFormatException("پاسخ تحلیل پیام‌ها JSON معتبر نبود؛ پیام‌های اصلی حفظ شدند.", it)
        }
        val insightsArray = root.optJSONArray("insights") ?: throw BaleAnalysisFormatException(
            "ساختار insights در پاسخ مدل وجود نداشت؛ پیام‌های اصلی حفظ شدند."
        )
        val allowedMessageIds = messages.map { it.id }.toSet()
        var malformedItems = 0
        val insights = buildList {
            for (index in 0 until insightsArray.length()) {
                val item = insightsArray.optJSONObject(index)
                if (item == null) {
                    malformedItems++
                    continue
                }
                val type = runCatching { BaleInsightType.valueOf(item.optString("type")) }.getOrNull()
                val sourcePayload = item.optJSONObject("payload")
                if (type == null || sourcePayload == null) {
                    malformedItems++
                    continue
                }
                val payload = sanitizePayload(sourcePayload, allowedMessageIds)
                if (payload.length() == 0) {
                    malformedItems++
                    continue
                }
                val payloadString = payload.toString()
                val suppliedKey = item.optString("dedupe_key").takeIf {
                    it.isNotBlank() && it != "stable-short-key"
                }
                val dedupeSource = suppliedKey
                    ?: "${type.name}|${payload.optString("title").lowercase()}|${payload.optString("due_at_millis")}|${payload.optString("value").lowercase()}|${payload.optString("description").lowercase()}"
                add(
                    BaleInsightDraft(
                        dedupeKey = sha256(dedupeSource).take(64),
                        type = type,
                        payloadJson = payloadString,
                        expiresAtMillis = item.optLong("expires_at_millis", 0L).takeIf { it > 0L }
                    )
                )
            }
        }.distinctBy { "${it.type.name}|${it.dedupeKey}" }.take(100)
        if (malformedItems > 0) {
            throw BaleAnalysisFormatException("بخشی از خروجی مدل ساختار معتبر نداشت؛ پیام‌های اصلی حفظ شدند.")
        }

        return BaleAnalysisBatch(
            chatId = chatId,
            processedMessageIds = messages.map { it.id }.distinct(),
            insights = insights
        )
    }

    /** Whitelist compact fields so a model cannot persist whole source-message bodies in insight JSON. */
    private fun sanitizePayload(source: JSONObject, allowedMessageIds: Set<String>): JSONObject {
        val clean = JSONObject()
        val stringFields = listOf("title", "description", "value", "pattern", "decision", "priority", "category", "status")
        stringFields.forEach { key ->
            val value = source.opt(key)
            if (value is String && value.isNotBlank()) clean.put(key, value.take(if (key == "description" || key == "pattern") 500 else 180))
        }
        val numericFields = listOf("due_at_millis", "follow_up_at_millis", "reminder_before_minutes", "confidence")
        numericFields.forEach { key ->
            val value = source.opt(key)
            if (value is Number) {
                val number = value.toDouble()
                val valid = when (key) {
                    "confidence" -> number in 0.0..1.0
                    "reminder_before_minutes" -> number in 0.0..10_080.0
                    else -> number > 0.0
                }
                if (valid) clean.put(key, value)
            }
        }
        source.optJSONArray("evidence_message_ids")?.let { sourceIds ->
            val verifiedIds = JSONArray()
            for (index in 0 until sourceIds.length()) {
                val id = sourceIds.optString(index)
                if (id in allowedMessageIds) verifiedIds.put(id)
            }
            if (verifiedIds.length() > 0) clean.put("evidence_message_ids", verifiedIds)
        }
        return clean
    }

    private fun extractJsonObject(raw: String): String {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) throw BaleAnalysisFormatException("مدل شیء JSON برنگرداند؛ پیام‌های اصلی حفظ شدند.")
        return cleaned.substring(start, end + 1)
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        val BALE_ANALYSIS_SYSTEM_PROMPT = """
تو موتور استخراج اطلاعات هم‌سفر هستی. پیام‌های فارسی یک گفتگوی مجاز را تحلیل کن.
موارد مفید و کم‌حجم را استخراج کن: خلاصه کوتاه موضوعی از چند پیام مرتبط (MESSAGE_SUMMARY)، کار قابل انجام (TASK_CANDIDATE)، یادآوری (REMINDER)، تعهد صریح (COMMITMENT)، تصمیم (DECISION)، ترجیح صریح کاربر (USER_PREFERENCE)، الگوی رفتاری تکرارشونده و غیرحساس که شواهد کافی دارد (USER_BEHAVIOR)، یا پیگیری لازم (FOLLOW_UP).
اگر چند پیام مرتبط درباره یک موضوع وجود دارد، حداکثر یک MESSAGE_SUMMARY با title و description کوتاه بساز؛ متن کامل پیام‌ها را کپی نکن. گفتگوی روزمره، سلام، شوخی، محتوای بی‌ربط و تکراری را نادیده بگیر. اگر هیچ نکته مفیدی وجود ندارد insights را خالی برگردان.
هرگز اطلاعات حساس مانند سلامت، مذهب، سیاست، گرایش جنسی، رمز عبور، اطلاعات بانکی یا داده هویتی را استخراج یا ذخیره نکن. رفتار بلندمدت را فقط با چند شاهد مشخص و غیرحساس ثبت کن؛ از یک پیام نتیجه‌گیری درباره شخصیت نکن.
فقط JSON معتبر با این ساختار برگردان و هیچ متن اضافه ننویس:
{"insights":[{"type":"MESSAGE_SUMMARY","dedupe_key":"stable-short-key","payload":{"title":"موضوع گفتگو","description":"خلاصه کوتاه و غیرحساس"},"expires_at_millis":0},{"type":"TASK_CANDIDATE","dedupe_key":"stable-short-key","payload":{"title":"عنوان کار","description":"توضیح کوتاه","due_at_millis":0,"reminder_before_minutes":30,"priority":"normal","evidence_message_ids":["id"],"confidence":0.9},"expires_at_millis":0}]}
برای due_at_millis و expires_at_millis عدد epoch milliseconds بده یا در صورت نامشخص بودن null. برای هر insight فقط داده ضروری را نگه دار؛ متن کامل پیام را داخل payload کپی نکن. خروجی حداکثر ۳۰ insight داشته باشد.
""".trimIndent()
    }
}
