package app.hamsafar.android.feature.chat

/**
 * Pure pacing and boundary rules for the calm typewriter reveal of assistant
 * messages. Text is revealed only at word boundaries so Persian glyph shaping
 * and line wrapping stay stable instead of reshaping a word every character.
 */
internal object ChatRevealLogic {

    const val BASE_CHARS_PER_SECOND = 28f
    const val CATCH_UP_PER_BACKLOG_CHAR = 0.14f
    const val MAX_CHARS_PER_SECOND = 100f

    /** Characters per second to print given how many characters are waiting. */
    fun speedCharsPerSecond(backlogChars: Int): Float {
        val backlog = backlogChars.coerceAtLeast(0)
        return (BASE_CHARS_PER_SECOND + backlog * CATCH_UP_PER_BACKLOG_CHAR)
            .coerceAtMost(MAX_CHARS_PER_SECOND)
    }

    private val BLOCK_MARKER_PREFIX = Regex(
        """^(?:>+|#{1,6}|[-*+]|\d+[.)]|\[[ xX]\]|`{3,}\S*|~{3,}\S*|\*{2,}|_{2,}|~{2,})(?:\s+|$)"""
    )
    private val THEMATIC_BREAK = Regex("""^(?:[-*_]\s*){3,}$""")

    /**
     * Largest prefix length not exceeding [maxChars] that ends on a word
     * boundary, never splitting a run of non-whitespace characters. A prefix
     * whose last line contains only block markers (for example a lone "- " list
     * bullet) is rejected so Markdown does not flash an empty list item.
     */
    fun revealedLength(text: String, maxChars: Int): Int {
        if (maxChars <= 0) return 0
        if (maxChars >= text.length) return text.length
        var index = 0
        var end = 0
        while (index < text.length) {
            while (index < text.length && text[index].isWhitespace()) index++
            while (index < text.length && !text[index].isWhitespace()) index++
            if (index > maxChars) break
            val lineStart = text.lastIndexOf('\n', index - 1).let { if (it < 0) 0 else it + 1 }
            if (!isMarkerOnlyLine(text.substring(lineStart, index))) end = index
        }
        return end
    }

    private fun isMarkerOnlyLine(rawLine: String): Boolean {
        var rest = rawLine.trim()
        if (rest.isEmpty()) return false
        if (THEMATIC_BREAK.matches(rest)) return true
        while (rest.isNotEmpty()) {
            val match = BLOCK_MARKER_PREFIX.find(rest)
            if (match == null || match.range.first != 0) return false
            rest = rest.substring(match.range.last + 1).trimStart()
        }
        return true
    }
}
