package com.hamsafar.app.engine.rules

import com.hamsafar.app.domain.model.PlannerProposal
import java.util.UUID
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Deterministic, fully offline parser used until the on-device language model is integrated.
 * It deliberately returns drafts only; the user must confirm before a task is saved.
 */
object LocalPlannerParser {
    private val timePattern = Regex(
        "(ساعت\\s*)?(\\d{1,2})(?::(\\d{2})|\\s*و\\s*(نیم|ربع))?\\s*(صبح|بعد\\s*از\\s*ظهر|بعدازظهر|ظهر|عصر|شب)?"
    )
    private val datePattern = Regex("پس\\s*فردا|پس‌فردا|فردا|امروز|یکشنبه|دوشنبه|سه‌شنبه|سه شنبه|چهارشنبه|پنجشنبه|جمعه|شنبه")
    private val splitOnAndBeforeSchedule = Regex(
        "\\s+و\\s+(?=(?:(?:ساعت\\s*)?\\d{1,2}(?::\\d{2}|\\s*و\\s*(?:نیم|ربع))?(?:\\s*(?:صبح|بعد\\s*از\\s*ظهر|بعدازظهر|ظهر|عصر|شب))?|امروز|فردا|پس\\s*فردا|پس‌فردا|شنبه|یکشنبه|دوشنبه|سه‌شنبه|سه شنبه|چهارشنبه|پنجشنبه|جمعه))"
    )

    /** Backward-compatible single-task helper. */
    fun suggestTask(
        message: String,
        now: LocalDateTime = LocalDateTime.now()
    ): PlannerProposal? = suggestTasks(message, now).firstOrNull()

    fun suggestTasks(
        message: String,
        now: LocalDateTime = LocalDateTime.now()
    ): List<PlannerProposal> {
        val normalized = normalizeText(message)
        if (normalized.isBlank()) return emptyList()

        val segments = splitSegments(normalized)
        var inheritedDate: LocalDate? = null
        val parsed = segments.mapNotNull { segment ->
            val explicitDate = extractDate(segment, now.toLocalDate())
            if (explicitDate != null) inheritedDate = explicitDate

            val time = extractTime(segment)
            val effectiveDate = explicitDate ?: inheritedDate ?: if (time != null) now.toLocalDate() else null
            val title = extractTitle(segment, time?.raw)
            if (title.isBlank()) return@mapNotNull null

            val dueAt = if (time != null && effectiveDate != null) {
                effectiveDate.atTime(time.hour, time.minute)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            } else null

            val reminderAt = dueAt?.minus(10 * 60 * 1000L)
                ?.takeIf { it > now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            PlannerProposal(
                id = UUID.randomUUID().toString(),
                title = title,
                dueAtMillis = dueAt,
                reminderAtMillis = reminderAt
            )
        }

        return parsed.distinctBy { it.title.lowercase(Locale.ROOT) to it.dueAtMillis }
    }

    private fun splitSegments(text: String): List<String> = text
        .split(Regex("[\\n؛;.!؟]+|،"))
        .flatMap { sentence -> sentence.split(splitOnAndBeforeSchedule) }
        .map { it.trim().trim(',', '،', ';', '؛', ':', ' ') }
        .filter { it.isNotBlank() }

    private data class ParsedTime(val hour: Int, val minute: Int, val raw: String)

    private fun extractTime(segment: String): ParsedTime? {
        val match = timePattern.findAll(segment).firstOrNull { candidate ->
            val hasHourLabel = !candidate.groupValues[1].isNullOrBlank()
            val hasMinutes = candidate.groupValues[3].isNotBlank()
            val hasFraction = candidate.groupValues[4].isNotBlank()
            val hasDayPart = candidate.groupValues[5].isNotBlank()
            hasHourLabel || hasMinutes || hasFraction || hasDayPart
        } ?: return null

        val rawHour = match.groupValues[2].toIntOrNull() ?: return null
        if (rawHour !in 0..23) return null
        val minute = when {
            match.groupValues[3].isNotBlank() -> match.groupValues[3].toIntOrNull() ?: return null
            match.groupValues[4] == "نیم" -> 30
            match.groupValues[4] == "ربع" -> 15
            else -> 0
        }
        if (minute !in 0..59) return null

        val part = match.groupValues[5].replace(" ", "")
        val hour = when (part) {
            "صبح" -> if (rawHour == 12) 0 else rawHour
            "ظهر" -> if (rawHour in 1..11) rawHour + 12 else rawHour
            "عصر", "بعدازظهر" -> if (rawHour in 1..11) rawHour + 12 else rawHour
            "شب" -> when (rawHour) {
                12 -> 0
                in 1..6 -> rawHour
                in 7..11 -> rawHour + 12
                else -> rawHour
            }
            else -> rawHour
        }
        return ParsedTime(hour, minute, match.value)
    }

    private fun extractDate(segment: String, today: LocalDate): LocalDate? {
        val text = segment.replace('ي', 'ی').replace('ك', 'ک')
        return when {
            "پس فردا" in text || "پس‌فردا" in text -> today.plusDays(2)
            "فردا" in text -> today.plusDays(1)
            "امروز" in text -> today
            else -> {
                val weekday = weekdayIndex(text) ?: return null
                val todayIndex = (today.dayOfWeek.value + 1) % 7 // Saturday = 0
                var daysAhead = (weekday - todayIndex + 7) % 7
                if (daysAhead == 0) daysAhead = 7
                today.plusDays(daysAhead.toLong())
            }
        }
    }

    private fun weekdayIndex(text: String): Int? {
        val normalized = text.replace("سه شنبه", "سه‌شنبه")
        val indexes = listOf(
            "یکشنبه" to 1, "دوشنبه" to 2, "سه‌شنبه" to 3,
            "چهارشنبه" to 4, "پنجشنبه" to 5, "جمعه" to 6, "شنبه" to 0
        )
        return indexes.firstOrNull { it.first in normalized }?.second
    }

    private fun extractTitle(segment: String, matchedTime: String?): String {
        var title = segment
        datePattern.findAll(segment).map { it.value }.toList().forEach { title = title.replace(it, " ") }
        if (!matchedTime.isNullOrBlank()) title = title.replace(matchedTime, " ")

        listOf(
            "یادم باشه", "یادم باشد", "یادم بمونه", "یادم بماند", "لطفاً", "لطفا",
            "قرار است", "لازم است", "باید", "انجام بده", "انجام دهم", "انجام بدم",
            "دارم", "داریم"
        ).forEach { phrase -> title = title.replace(phrase, " ") }

        return title
            .replace(Regex("\\s*و\\s*نیم\\b"), " ")
            .replace(Regex("(^|\\s)و(?=\\s|$)"), " ")
            .replace(Regex("\\s+"), " ")
            .trim('،', ',', '.', '؛', ';', ':', '-', ' ')
    }

    private fun normalizeText(value: String): String = normalizeDigits(value)
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace('\u200c', '‌')
        .replace(Regex("[\\t ]+"), " ")
        .trim()

    private fun normalizeDigits(value: String): String = value.map { ch ->
        when (ch) {
            in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar()
            in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar()
            else -> ch
        }
    }.joinToString("")
}
