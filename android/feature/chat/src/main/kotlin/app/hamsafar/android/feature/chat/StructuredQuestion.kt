package app.hamsafar.android.feature.chat

import org.json.JSONArray
import org.json.JSONObject

/**
 * Provider-neutral structured question contract.
 *
 * The model (any provider, via ChatSystemPrompt instruction) may end a
 * reply with a fenced JSON block tagged `hamsafar-question`:
 *
 * ```hamsafar-question
 * {"type":"question","id":"q1","text":"...?",
 *  "selectionMode":"single","allowFreeText":true,
 *  "options":[{"id":"a","label":"..."}]}
 * ```
 * The legacy `{"type":"hamsafar_question","question":...}` shape is also
 * accepted, as is a top-level `{"questions":[...]}` array. Parsing is
 * atomic: either every question block in the message is valid and is
 * replaced by interactive cards, or nothing is extracted and the raw
 * text is rendered as-is (Markdown code block). Malformed/incomplete
 * (still streaming) blocks therefore degrade gracefully, never crash.
 */
enum class QuestionSelectionMode { SINGLE, MULTIPLE }

data class QuestionOption(
    val id: String,
    val label: String,
)

data class StructuredQuestion(
    val id: String,
    val question: String,
    val selectionMode: QuestionSelectionMode,
    val allowFreeText: Boolean,
    val options: List<QuestionOption>,
) {
    fun canSubmit(selectedCount: Int, freeText: String): Boolean = when (selectionMode) {
        QuestionSelectionMode.SINGLE ->
            selectedCount == 1 || (allowFreeText && freeText.isNotBlank())
        QuestionSelectionMode.MULTIPLE -> selectedCount >= 1
    }
}

data class ParsedAssistantContent(
    val displayText: String,
    val questions: List<StructuredQuestion>,
)

data class QuestionAnswerSubmission(
    val selectedOptionIds: List<String>,
    val selectedOptionLabels: List<String>,
    val freeText: String,
    val answerText: String,
)

internal object StructuredQuestionParser {

    const val BLOCK_TYPE = "hamsafar_question"
    const val QUESTION_TYPE = "question"

    private val acceptedTypes = setOf(BLOCK_TYPE, QUESTION_TYPE)

    private val fencedRegex =
        Regex("""```([A-Za-z0-9_\-]*)[ \t]*\r?\n(.*?)```""", RegexOption.DOT_MATCHES_ALL)

    private val questionLangs = setOf("json", "hamsafar-question", "hamsafar_question", "question")

    /** System-prompt fragment teaching any provider the contract above. */
    const val SYSTEM_PROMPT_FRAGMENT =
        "وقتی برای ادامهٔ کار باید از کاربر توضیح یا انتخاب بگیری، پس از متن پاسخ خود، سؤال تعاملی را دقیقاً در قالب زیر و فقط در یک بلوک کد جداگانه بفرست:\n" +
            "```hamsafar-question\n" +
            "{\"type\":\"question\",\"id\":\"q1\",\"text\":\"متن سؤال؟\",\"selectionMode\":\"single\",\"allowFreeText\":true,\"options\":[{\"id\":\"opt1\",\"label\":\"گزینهٔ اول\"},{\"id\":\"opt2\",\"label\":\"گزینهٔ دوم\"}]}\n" +
            "```\n" +
            "selectionMode فقط یکی از single یا multiple است. برای چند سؤال می‌توانی به‌جای شیء منفرد، آرایهٔ questions بفرستی. گزینه‌ها باید حداقل دو مورد و متفاوت باشند. بلوک JSON را هیچ‌وقت با متن دیگری مخلوط نکن."

    fun parse(raw: String, messageId: String = "msg"): ParsedAssistantContent {
        val questions = mutableListOf<StructuredQuestion>()
        val removals = mutableListOf<IntRange>()

        for (match in fencedRegex.findAll(raw)) {
            val lang = match.groupValues[1].lowercase()
            if (lang !in questionLangs) continue
            val body = match.groupValues[2].trim()
            val parsed = parsePayload(body, messageId, questions.size) ?: continue
            questions += parsed
            removals += match.range
        }

        if (questions.isEmpty()) {
            // Whole-message unfenced JSON object fallback.
            val trimmed = raw.trim()
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                val parsed = parsePayload(trimmed, messageId, 0)
                if (!parsed.isNullOrEmpty()) {
                    return ParsedAssistantContent(displayText = "", questions = parsed)
                }
            }
            return ParsedAssistantContent(displayText = raw, questions = emptyList())
        }

        val display = buildString {
            var cursor = 0
            for (range in removals) {
                if (range.first > cursor) append(raw, cursor, range.first)
                cursor = maxOf(cursor, range.last + 1)
            }
            if (cursor < raw.length) append(raw, cursor, raw.length)
        }.replace(Regex("\n{3,}"), "\n\n").trim()

        return ParsedAssistantContent(displayText = display, questions = questions)
    }

    /**
     * Serializes parsed questions for durable storage so the definition
     * survives a restart independently of the raw Markdown block.
     */
    fun encodePayload(questions: List<StructuredQuestion>): String? {
        if (questions.isEmpty()) return null
        val array = JSONArray()
        questions.forEach { question ->
            array.put(
                JSONObject().apply {
                    put("id", question.id)
                    put("question", question.question)
                    put(
                        "selectionMode",
                        if (question.selectionMode == QuestionSelectionMode.MULTIPLE) "multiple" else "single",
                    )
                    put("allowFreeText", question.allowFreeText)
                    put(
                        "options",
                        JSONArray().apply {
                            question.options.forEach { option ->
                                put(JSONObject().apply {
                                    put("id", option.id)
                                    put("label", option.label)
                                })
                            }
                        },
                    )
                },
            )
        }
        return array.toString()
    }

    fun submission(
        question: StructuredQuestion,
        selected: List<QuestionOption>,
        freeText: String,
    ): QuestionAnswerSubmission = QuestionAnswerSubmission(
        selectedOptionIds = selected.map { it.id },
        selectedOptionLabels = selected.map { it.label },
        freeText = freeText.trim(),
        answerText = formatAnswer(question, selected, freeText),
    )

    /** Deterministic user-answer text sent back to the provider. */
    fun formatAnswer(        question: StructuredQuestion,
        selected: List<QuestionOption>,
        freeText: String,
    ): String = buildString {
        append("پاسخ به سؤال: ").append(question.question)
        if (selected.isNotEmpty()) {
            append(' ').append(selected.joinToString("، ") { it.label })
        }
        if (freeText.isNotBlank()) {
            append(" — ").append(freeText.trim())
        }
    }

    private fun parsePayload(body: String, messageId: String, offset: Int): List<StructuredQuestion>? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val type = root.optString("type", "")
        if (type.isNotBlank() && type.lowercase() !in acceptedTypes) return null

        val array: JSONArray = when {
            root.has("questions") -> root.optJSONArray("questions") ?: return null
            else -> JSONArray().put(root)
        }
        if (array.length() == 0) return null

        val result = mutableListOf<StructuredQuestion>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: return null
            result += parseQuestionObject(obj, "$messageId-q${offset + i}") ?: return null
        }
        return result
    }

    private fun parseQuestionObject(obj: JSONObject, fallbackId: String): StructuredQuestion? {
        val type = obj.optString("type", "")
        if (type.isNotBlank() && type.lowercase() !in acceptedTypes) return null

        val questionText = listOf("question", "prompt", "text")
            .firstNotNullOfOrNull { key -> obj.optString(key, "").takeIf { it.isNotBlank() } }
            ?: return null

        val modeRaw = listOf("selectionMode", "selection_mode", "mode")
            .firstNotNullOfOrNull { key -> obj.optString(key, "").takeIf { it.isNotBlank() } }
            ?.lowercase()
        val mode = when (modeRaw) {
            "multiple", "multi", "multiple_choice", "multiplechoice", "checkbox", "check" ->
                QuestionSelectionMode.MULTIPLE
            null -> if (obj.optBoolean("multi", false)) {
                QuestionSelectionMode.MULTIPLE
            } else {
                QuestionSelectionMode.SINGLE
            }
            else -> QuestionSelectionMode.SINGLE
        }

        val allowFreeText = when {
            obj.has("allowFreeText") -> obj.optBoolean("allowFreeText", true)
            obj.has("allowCustomText") -> obj.optBoolean("allowCustomText", true)
            obj.has("allow_free_text") -> obj.optBoolean("allow_free_text", true)
            else -> true
        }

        val optionsArray = obj.optJSONArray("options") ?: obj.optJSONArray("choices") ?: return null
        val options = mutableListOf<QuestionOption>()
        val seenIds = mutableSetOf<String>()
        val seenLabels = mutableSetOf<String>()
        for (i in 0 until optionsArray.length()) {
            val element = optionsArray.opt(i) ?: continue
            val (id, label) = when (element) {
                is String -> (element to element)
                is JSONObject -> {
                    val lbl = listOf("label", "text", "title")
                        .firstNotNullOfOrNull { k -> element.optString(k, "").takeIf { it.isNotBlank() } }
                        ?: continue
                    val oid = listOf("id", "value")
                        .firstNotNullOfOrNull { k -> element.optString(k, "").takeIf { it.isNotBlank() } }
                        ?: lbl
                    oid to lbl
                }
                else -> continue
            }
            val cleanLabel = label.trim()
            if (cleanLabel.isBlank()) continue
            if (!seenIds.add(id) || !seenLabels.add(cleanLabel)) continue
            options += QuestionOption(id = id, label = cleanLabel)
        }
        if (options.size < 2) return null

        val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: fallbackId
        return StructuredQuestion(
            id = id,
            question = questionText.trim(),
            selectionMode = mode,
            allowFreeText = allowFreeText,
            options = options,
        )
    }
}
