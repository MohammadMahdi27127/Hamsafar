package com.hamsafar.app.engine.rules

import com.hamsafar.app.domain.engine.AssistantEngine
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantMode
import com.hamsafar.app.domain.model.AssistantResult
import org.json.JSONObject

/** Safe offline fallback with the same product knowledge and access boundaries as the cloud engine. */
class RuleBasedAssistantEngine : AssistantEngine {
    override suspend fun process(input: AssistantInput): AssistantResult {
        val text = input.text.trim()
        val normalized = text.lowercase().replace('ي', 'ی').replace('ك', 'ک').replace('‌', ' ')
        val snapshot = input.appSnapshot
        val syncReportSuffix = input.baleSyncReport?.takeIf { it.isNotBlank() }?.let { "\n\n${it.take(1_500)}" }.orEmpty()
        if (input.assistantMode == AssistantMode.PLANNER) {
            if (normalized.contains("سلام") || normalized.contains("درود")) {
                return AssistantResult("سلام! من برنامه‌ریز هم‌سفرم. کارها و زمان‌های آزادت را بگو تا یک برنامه پیشنهادی بچینیم.")
            }
            val explicitTaskSignal = listOf("باید", "یادم", "انجام", "جلسه", "خرید", "تماس", "مطالعه", "تمرین", "تحویل", "پروژه", "قرار", "ارسال", "بررسی")
                .any(normalized::contains)
            val proposals = if (explicitTaskSignal) {
                LocalPlannerParser.suggestTasks(text).filterNot { proposal ->
                    proposal.title.contains("برنامه") && proposal.title.length < 28
                }
            } else emptyList()
            return if (proposals.isNotEmpty()) {
                AssistantResult(
                    responseText = "این موارد را از توضیحت استخراج کردم. زمان‌هایی که مشخص کرده‌ای در پیشنهادها آمده‌اند؛ برای ثبت هر مورد در «کارهای من» تأییدش کن.",
                    proposals = proposals.take(10)
                )
            } else {
                AssistantResult(
                    responseText = "حتماً. کارهایی را که باید انجام بدهی برایم بنویس؛ اگر می‌توانی برای هرکدام روز، ساعت، مهلت و میزان اهمیت را هم مشخص کن. من برنامه پیشنهادی می‌چینم و قبل از ثبت، برای تأیید به تو نشان می‌دهم."
                )
            }
        }
        val response = when {
            text.isBlank() -> "من اینجام؛ بگو چطور کمکت کنم."
            normalized.contains("سلام") || normalized.contains("درود") ->
                "سلام! خوش اومدی. من هم‌سفرم؛ دستیار یکپارچه اپلیکیشن هم‌سفر. چطور می‌تونم کمکت کنم؟"
            input.baleContextRequested && input.selectedBaleChatCount == 0 ->
                "هنوز گفتگوی بله‌ای برای هم‌سفر انتخاب نشده است. از بخش افزونه‌ها وارد بله شو و گفتگوهای موردنظرت را باز کن تا مجوز همان گفتگو ثبت شود.$syncReportSuffix"
            input.baleContextRequested && input.baleInsights.isEmpty() ->
                if (!snapshot.baleCloudAnalysisEnabled) {
                    "گفتگوهای بله انتخاب شده‌اند، اما تحلیل ابری پیام‌ها فعال نیست. پس از فعال‌سازی تحلیل بله و اجرای همگام‌سازی، نتیجه‌های مفید در حافظه هم‌سفر ذخیره می‌شوند.$syncReportSuffix"
                } else {
                    "برای گفتگوهای انتخاب‌شده هنوز بینش تحلیل‌شده‌ای در دسترس نیست. ممکن است تحلیل پس‌زمینه هنوز اجرا نشده باشد یا پیام مفیدی پیدا نشده باشد.$syncReportSuffix"
                }
            input.baleContextRequested -> buildBaleInsightAnswer(input)
            isTaskRequest(normalized) -> buildTaskAnswer(input)
            isAboutHamsafarRequest(normalized) -> buildProductAnswer(input)
            else ->
                "پیامت رو دریافت کردم. من هم‌سفرم و می‌تونم در گفتگوی عمومی، وظایف، پیام‌های تحلیل‌شده بله، افزونه‌ها، تقویم، اسکن دستگاه و حافظه کاربر کمکت کنم. برای پاسخ تحلیلی کامل، اتصال مدل زبانی ابری را فعال کن."
        }
        return AssistantResult(responseText = response)
    }

    private fun buildProductAnswer(input: AssistantInput): String {
        val state = input.appSnapshot
        val bale = when {
            state.baleConnectionState.startsWith("کاربر") -> "وضعیت بله: کاربر ورود/تعامل را تأیید کرده است؛ این وضعیت به‌تنهایی احراز هویت سمت سرور بله نیست."
            state.baleConnectionState.startsWith("منقضی") -> "وضعیت بله: نشست محلی منقضی شده است."
            else -> "وضعیت بله: ${state.baleConnectionState}."
        }
        return buildString {
            append("هم‌سفر یک دستیار هوشمند یکپارچه است، نه فقط برنامه‌ریز. بخش‌های اصلی آن عبارت‌اند از گفتگوی هوشمند، برنامه‌های من (کارها و یادآوری‌ها)، پیام‌های مهم استخراج‌شده از گفتگوها، افزونه‌ها، تقویم گوگل، اسکن دستگاه و حافظه ترجیحات کاربر. ")
            append("در نسخه فعلی فقط اتصال بله عملیاتی است؛ سایر افزونه‌ها هنوز اتصال واقعی ندارند. ")
            append("وضعیت مدل هوش مصنوعی: ${state.aiMode}. ")
            append("در مسیر بله، درخواست بررسی تازه از چت اصلی WebView رسمی را در پیش‌زمینه باز می‌کند و فقط گفتگوهای مجاز را می‌خواند؛ WorkManager خودش WebView را اجرا یا پیام‌رسان را اسکرپ نمی‌کند. پیام‌های قابل مشاهده ابتدا به‌صورت رمزگذاری‌شده و موقت در جدول bale_messages قرار می‌گیرند؛ پس از تحلیل موفق، فقط بینش‌های فشرده در جدول bale_insights باقی می‌مانند و متن خام همان بسته حذف می‌شود. چت اصلی فقط همین بینش‌های گفتگوهای انتخاب‌شده را هنگام درخواست مرتبط دریافت می‌کند. ")
            append(bale)
            append(" تعداد گفتگوهای مجاز بله: ${faDigits(state.selectedBaleChatCount)} و تعداد بینش‌های مهم تحلیل‌شده: ${faDigits(state.analyzedBaleInsightCount)}. ")
            append("تعداد کارهای انجام‌نشده ثبت‌شده: ${faDigits(state.pendingTaskCount)}. ")
            append(if (state.googleCalendarConnected) "اتصال تقویم گوگل در حال حاضر برقرار است. " else "اتصال تقویم گوگل در وضعیت فعلی برقرار نیست. ")
            append("در اسکن دستگاه می‌توان فضای ذخیره‌سازی، RAM، برنامه‌ها، مجوزهای درخواستی و پوشه انتخاب‌شده را بررسی کرد؛ این بررسی به‌تنهایی تشخیص قطعی بدافزار نیست. ")
            append("در این نسخه، کارهای استخراج‌شده از پیام‌های بله ابتدا به‌صورت پیشنهاد در پیام‌های مهم قرار می‌گیرند و با تأیید کاربر به وظایف تبدیل می‌شوند.")
        }
    }

    private fun buildTaskAnswer(input: AssistantInput): String {
        val tasks = input.appSnapshot.taskItems
        if (tasks.isEmpty()) {
            return if (input.appSnapshot.pendingTaskCount == 0) {
                "در حال حاضر کار انجام‌نشده‌ای در فهرست واقعی برنامه‌های من ثبت نشده است. کارهای پیشنهادی استخراج‌شده از بله را می‌توانی در پیام‌های مهم بررسی و در صورت تأیید ذخیره کنی."
            } else {
                "${faDigits(input.appSnapshot.pendingTaskCount)} کار انجام‌نشده ثبت شده است، اما جزئیات آن‌ها در این درخواست بارگذاری نشد. از صفحه برنامه‌های من فهرست کامل را ببین."
            }
        }
        val lines = tasks.mapIndexed { index, task ->
            val status = if (task.isDone) "انجام‌شده" else "باقی‌مانده"
            val due = task.dueAtMillis?.let { "؛ مهلت: ${formatTaskDue(it)}" } ?: "؛ بدون مهلت"
            "${faDigits(index + 1)}. ${task.title} — $status$due"
        }
        return "فهرست وظایفی که از دیتابیس واقعی هم‌سفر دریافت کردم:\n${lines.joinToString("\n")}"
    }

    private fun buildBaleInsightAnswer(input: AssistantInput): String {
        val items = input.baleInsights.take(8).mapNotNull { insight ->
            val payload = runCatching { JSONObject(insight.payloadJson) }.getOrNull() ?: return@mapNotNull null
            val title = payload.optString("title").ifBlank { insight.type }
            val detail = sequenceOf(
                payload.optString("description"),
                payload.optString("decision"),
                payload.optString("value"),
                payload.optString("pattern")
            ).firstOrNull { it.isNotBlank() }.orEmpty()
            "• ${insight.chatTitle}: $title${if (detail.isNotBlank()) " — $detail" else ""}"
        }
        val report = input.baleSyncReport?.takeIf { it.isNotBlank() }?.let { "\n\n$it" }.orEmpty()
        return if (items.isEmpty()) {
            "نتیجه تحلیل‌شده‌ای از گفتگوهای انتخاب‌شده بله پیدا نکردم.$report"
        } else {
            "این موارد از بینش‌های ذخیره‌شده گفتگوهای انتخاب‌شده بله به دست آمده‌اند؛ پیام خام به چت اصلی منتقل نشده است:\n${items.joinToString("\n")}$report"
        }
    }

    private fun formatTaskDue(millis: Long): String {
        val formatted = java.time.Instant.ofEpochMilli(millis)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        return formatted.map { ch ->
            if (ch in '0'..'9') ('۰'.code + (ch.code - '0'.code)).toChar() else ch
        }.joinToString("")
    }

    private fun faDigits(value: Int): String = value.toString().map { ch ->
        if (ch in '0'..'9') ('۰'.code + (ch.code - '0'.code)).toChar() else ch
    }.joinToString("")

    private fun isTaskRequest(text: String): Boolean = listOf(
        "برنامه‌های من", "برنامه های من", "کارهای من", "وظایف من", "تسک", "لیست کار", "فهرست کار", "چه کارهایی دارم", "کارهای امروز",
        "کارهای عقب افتاده", "کارهای عقب‌افتاده", "کار پیش رو", "برنامه فردا", "برنامه امروز", "یادآوری"
    ).any(text::contains)

    private fun isAboutHamsafarRequest(text: String): Boolean =
        listOf("همسفر", "هم سفر", "افزونه", "قابلیت", "امکانات", "اپلیکیشن", "بله", "تقویم", "اسکن", "حافظه", "تاریخچه", "پیام مهم", "برنامه چه کار", "چه کاری میتونه")
            .any(text::contains) ||
            (text.contains("کجا") && listOf("ذخیره", "پیام", "داده", "دیتابیس", "room").any(text::contains))
}
