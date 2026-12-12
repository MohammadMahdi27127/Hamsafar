// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Minimal JSON writer + reader for planner payloads.
 *
 * The module has no serialization dependency yet (library versions are
 * blocked with B-08), so planner payloads are built/read through this
 * small self-contained codec. The reader is a strict recursive-descent
 * parser producing Map/List/String/Number/Boolean/null; malformed input
 * fails closed (returns null) instead of guessing. When a JSON library
 * is approved, swap the two functions — call sites stay unchanged.
 */
object PlannerJson {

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
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (ch.code < 0x20) out.append(String.format("\\u%04x", ch.code)) else out.append(ch)
            }
        }
        out.append('"')
    }

    fun readObject(json: String?): Map<String, Any?>? {
        if (json.isNullOrBlank()) return null
        return try {
            val parser = Parser(json)
            val value = parser.parseValue()
            parser.skipWhitespace()
            if (!parser.atEnd()) null else value as? Map<String, Any?>
        } catch (e: RuntimeException) {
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
            if (pos >= text.length) throw IllegalArgumentException("empty")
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
            val out = linkedMapOf<String, Any?>()
            pos++ // {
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
                if (pos >= text.length) throw IllegalArgumentException("unterminated object")
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return out
                    }
                    else -> throw IllegalArgumentException("expected , or }")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            val out = mutableListOf<Any?>()
            pos++ // [
            skipWhitespace()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                out.add(parseValue())
                skipWhitespace()
                if (pos >= text.length) throw IllegalArgumentException("unterminated array")
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return out
                    }
                    else -> throw IllegalArgumentException("expected , or ]")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < text.length) {
                when (val ch = text[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) throw IllegalArgumentException("bad escape")
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("bad \\u")
                                sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape $esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            if (start == pos) throw IllegalArgumentException("bad number")
            val raw = text.substring(start, pos)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull()
                ?: throw IllegalArgumentException("bad number $raw")
        }

        private fun parseLiteral(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) throw IllegalArgumentException("bad literal")
            pos += word.length
            return value
        }

        private fun expect(ch: Char) {
            if (pos >= text.length || text[pos] != ch) throw IllegalArgumentException("expected $ch")
            pos++
        }
    }
}

/**
 * RFC 3339 <-> epoch-ms conversion helpers (wire timestamps are UTC
 * instants; the IANA zone travels in its own field and is never folded
 * into the instant).
 */
object PlannerWireTime {

    fun epochMsToWire(epochMs: Long?): String? {
        if (epochMs == null) return null
        // java.time is unavailable in the pure-Kotlin scaffold (no Android
        // runtime pinned yet); format via civil-date computation instead.
        return formatUtc(epochMs)
    }

    fun wireToEpochMs(wire: String?): Long? {
        if (wire.isNullOrBlank()) return null
        return parseUtc(wire) ?: offsetToEpochMs(wire)
    }

    private fun formatUtc(epochMs: Long): String {
        val days = Math.floorDiv(epochMs, 86_400_000L)
        var rem = Math.floorMod(epochMs, 86_400_000L)
        val hour = rem / 3_600_000L; rem %= 3_600_000L
        val minute = rem / 60_000L; rem %= 60_000L
        val second = rem / 1_000L
        val (year, month, day) = civilFromDays(days)
        return String.format("%04d-%02d-%02dT%02d:%02d:%02dZ", year, month, day, hour, minute, second)
    }

    private fun parseUtc(wire: String): Long? {
        // Accepts ...Z with optional fractional seconds.
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(\.\d+)?Z$""").matchEntire(wire.trim())
            ?: return null
        val y = m.groupValues[1].toLong()
        val mo = m.groupValues[2].toLong()
        val d = m.groupValues[3].toLong()
        val hour = m.groupValues[4].toLong()
        val minute = m.groupValues[5].toLong()
        val second = m.groupValues[6].toLong()
        val days = daysFromCivil(y, mo, d)
        var ms = days * 86_400_000L + hour * 3_600_000L + minute * 60_000L + second * 1_000L
        val frac = m.groupValues[7]
        if (frac.isNotEmpty()) {
            val digits = frac.substring(1)
            ms += digits.take(3).padEnd(3, '0').toLong()
        }
        return ms
    }

    private fun offsetToEpochMs(wire: String): Long? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(\.\d+)?([+-]\d{2}):(\d{2})$""")
            .matchEntire(wire.trim()) ?: return null
        val base = parseUtc(wire.substring(0, 19) + "Z") ?: return null
        val sign = if (m.groupValues[8].startsWith("-")) -1L else 1L
        val offsetMs = sign * (m.groupValues[8].removePrefix("+").removePrefix("-").toLong() * 3_600_000L +
            m.groupValues[9].toLong() * 60_000L)
        return base - offsetMs
    }

    /** Howard Hinnant's civil-from-days / days-from-civil algorithms. */
    private fun civilFromDays(zIn: Long): Triple<Long, Long, Long> {
        val z = zIn + 719_468L
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era * 400
        val doy = doe - (365*yoe + yoe/4 - yoe/100)
        val mp = (5*doy + 2) / 153
        val d = doy - (153*mp+2)/5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val year = if (m <= 2) y + 1 else y
        return Triple(year, m, d)
    }

    private fun daysFromCivil(y0: Long, m: Long, d: Long): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = Math.floorDiv(y, 400L)
        val yoe = y - era * 400
        val mp = if (m > 2) m - 3 else m + 9
        val doy = (153*mp + 2)/5 + d - 1
        val doe = yoe * 365 + yoe/4 - yoe/100 + doy
        return era * 146_097L + doe - 719_468L
    }
}
