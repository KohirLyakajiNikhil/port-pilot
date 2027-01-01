package com.portpilot.app.terminal

/**
 * Extracts the typed command from a terminal prompt line, for the local
 * command history. Pure logic, unit-tested.
 *
 * Recognized prompt markers (followed by a space): `$`, `#`, `%`, `❯`, `»`
 * always; `>` only when directly attached to a word (e.g. `mysql>`) so shell
 * redirects like `cat x > y` are not mistaken for a prompt.
 */
object TerminalPrompt {

    private val MARKERS = charArrayOf('$', '#', '%', '❯', '>', '»')
    const val MAX_COMMAND_LENGTH = 500

    /** Returns the command after the first prompt marker, or null. */
    fun extractCommand(promptLine: String): String? {
        val text = promptLine.trimEnd()
        if (text.isBlank()) return null
        for (i in text.indices) {
            val c = text[i]
            if (c !in MARKERS) continue
            val followedBySpace = i + 1 < text.length && text[i + 1] == ' '
            val precededByNonSpace = i > 0 && !text[i - 1].isWhitespace()
            val looksLikePrompt = followedBySpace && (c != '>' || precededByNonSpace)
            if (!looksLikePrompt) continue
            val command = text.substring(i + 1).trim()
            if (command.isEmpty()) return null
            if (command.length > MAX_COMMAND_LENGTH) return null
            return command
        }
        return null
    }
}
