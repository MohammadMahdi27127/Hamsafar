// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Minimal JSON codec for calendar payloads (same rationale as
 * PlannerJson: no serialization dependency until B-08 versions are
 * decided). Strict recursive-descent reader; malformed input fails
 * closed (null) instead of guessing.
 */
object CalendarJson {

    fun write(value: Any?): String = buildString { writeValue(this, value) }

    private fun writeValue(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> writeString(out, value)
            is Boolean, is Number -> out.append(value.toString())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    writeString(out, k.toString())
                    out.append(':')
                    writeValue(out, v)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (v in value) {
                    if (!first) out.append(',')
                    first = false
                    writeValue(out, v)
                }
                out.append(']')
            }
            else -> writeString(out, value.toString())
        }
    }

    private fun writeString(out: StringBuilder, value: String) {
        out.append('"')
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
            }
        }
        out.append('"')
    }

    fun readObject(json: String?): Map<String, Any?>? {
        if (json == null) return null
        return try {
            val parser = Parser(json)
            val value = parser.parseValue()
            parser.skipWhitespace()
            if (!parser.atEnd()) null else value as? Map<String, Any?>
        } catch (e: Exception) {
            null
        }
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= text.length) throw IllegalArgumentException("eof")
            return when (text[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            pos++
            skipWhitespace()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return out
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                out[key] = parseValue()
                skipWhitespace()
                if (pos < text.length && text[pos] == ',') {
                    pos++
                    continue
                }
                expect('}')
                return out
            }
        }

        private fun parseArray(): List<Any?> {
            val out = ArrayList<Any?>()
            pos++
            skipWhitespace()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                out.add(parseValue())
                skipWhitespace()
                if (pos < text.length && text[pos] == ',') {
                    pos++
                    continue
                }
                expect(']')
                return out
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (pos >= text.length) throw IllegalArgumentException("unterminated")
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) throw IllegalArgumentException("escape")
                        when (val e = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("unicode")
                                sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape $e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!text.regionMatches(pos, literal, 0, literal.length)) {
                throw IllegalArgumentException("literal")
            }
            pos += literal.length
            return value
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            if (start == pos) throw IllegalArgumentException("number")
            val raw = text.substring(start, pos)
            return raw.toDoubleOrNull() ?: throw IllegalArgumentException("number")
        }

        private fun expect(c: Char) {
            if (pos >= text.length || text[pos] != c) throw IllegalArgumentException("expected $c")
            pos++
        }
    }
}
