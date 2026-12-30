package app.hamsafar.android.core.common

/**
 * Persian-aware wake-phrase matching over ASR transcripts.
 *
 * The wake word is matched on the recognized text of a real local ASR engine,
 * never on loudness or tone. Matching unifies keyboard variants (Arabic/Persian
 * Yeh and Kaf), removes ZWNJ and punctuation, and then requires the configured
 * phrase to appear either exactly or within a small edit distance that covers
 * typical ASR slips.
 */
object WakePhraseMatcher {
    fun normalize(text: String): String {
        val builder = StringBuilder(text.length)
        for (char in text) {
            when (char) {
                '\u064A', '\u0649' -> builder.append('\u06CC') // Arabic Yeh / Alef Maksura
                '\u0643' -> builder.append('\u06A9') // Arabic Kaf
                '\u0629' -> builder.append('\u0647') // Teh Marbuta
                '\u0640' -> Unit // Tatweel
                in '\u064B'..'\u065F' -> Unit // diacritics\n                '\u0670' -> Unit // diacritics\n                in '\u06D6'..'\u06ED' -> Unit // diacritics
                in '\u0660'..'\u0669' -> builder.append('0' + (char - '\u0660')) // Arabic-Indic digits
                in '\u06F0'..'\u06F9' -> builder.append('0' + (char - '\u06F0')) // Persian digits
                '\u200C', '\u200D', '\u200E', '\u200F' -> Unit // ZWNJ/ZWNJ/bidi marks
                else -> {
                    val lower = char.lowercaseChar()
                    if (lower.isLetterOrDigit()) builder.append(lower)
                }
            }
        }
        return builder.toString()
    }

    /** Maximum edit distance tolerated between the phrase and a transcript window. */
    internal fun allowedDistance(phraseLength: Int): Int = when {
        phraseLength <= 2 -> 0
        phraseLength <= 4 -> 1
        else -> phraseLength / 4
    }

    fun matches(transcript: String, wakePhrase: String): Boolean {
        val phrase = normalize(wakePhrase)
        if (phrase.length < 2) return false
        val text = normalize(transcript)
        if (text.length < phrase.length) return false
        if (text.contains(phrase)) return true
        val allowed = allowedDistance(phrase.length)
        if (allowed == 0) return false
        for (start in 0 until text.length) {
            val minEnd = (start + phrase.length - allowed).coerceAtLeast(start + 1)
            val maxEnd = (start + phrase.length + allowed).coerceAtMost(text.length)
            for (end in minEnd..maxEnd) {
                if (editDistance(phrase, text.substring(start, end)) <= allowed) return true
            }
        }
        return false
    }

    /** Plain Levenshtein distance; strings here are short (wake phrases and windows). */
    internal fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}

