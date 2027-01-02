package com.portpilot.app.terminal

/**
 * One local suggestion for the terminal input line. [display] is what the
 * user sees; [insert] is the text to send to the PTY to complete the typed
 * prefix (everything after what the user already typed).
 */
data class TerminalSuggestion(
    val display: String,
    val insert: String
)

/**
 * Rule-based, fully local command suggestions for the terminal: prefix
 * matches from the user's own command history and snippets. No AI, no
 * network — matching happens on-device against stored strings.
 */
object TerminalSuggestions {

    /**
     * The pending line the user is typing: the tail of the invisible input
     * buffer after the last newline / carriage return.
     */
    fun pendingLine(buffer: String): String =
        buffer.substringAfterLast('\n').substringAfterLast('\r')

    /**
     * Returns up to [limit] suggestions completing [current].
     *
     * Rules:
     * - The typed line must be at least [MIN_PREFIX] characters long to avoid
     *   noise on every keystroke.
     * - A candidate must start with the typed line (case-sensitive — commands
     *   and paths are case-sensitive) and differ from it.
     * - History order wins: entries are newest-first, and the typed line's own
     *   exact continuation is offered before snippets.
     * - Duplicates collapse to the first occurrence.
     */
    fun suggest(
        current: String,
        history: List<String>,
        snippets: List<String>,
        limit: Int = 3
    ): List<TerminalSuggestion> {
        val line = pendingLine(current)
        if (line.length < MIN_PREFIX) return emptyList()

        val seen = HashSet<String>()
        val out = ArrayList<TerminalSuggestion>()

        fun addCandidate(raw: String) {
            if (out.size >= limit) return
            val candidate = raw.trim()
            if (candidate.isEmpty()) return
            if (candidate == line) return
            if (!candidate.startsWith(line)) return
            if (!seen.add(candidate)) return
            out.add(TerminalSuggestion(display = candidate, insert = candidate.substring(line.length)))
        }

        history.forEach(::addCandidate)
        if (out.size < limit) snippets.forEach(::addCandidate)
        return out
    }

    const val MIN_PREFIX = 3
}
