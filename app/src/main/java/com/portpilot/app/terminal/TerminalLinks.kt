package com.portpilot.app.terminal

/**
 * URL detection inside terminal text, used for tap-to-open links.
 * Pure logic so it is unit-testable.
 */
object TerminalLinks {

    private val URL_REGEX = Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = ".,;:!?)]}\"'»›"

    /** A detected link: [url] is the cleaned link, [start]/[end] are char offsets (end exclusive). */
    data class TerminalLink(val url: String, val start: Int, val end: Int)

    /**
     * Finds links in a line of terminal text. Trailing punctuation that is
     * almost certainly sentence punctuation (`.`, `,`, `)` …) is trimmed from
     * the match so "see https://example.com." does not include the final dot.
     */
    fun detect(text: String): List<TerminalLink> {
        if (!text.contains("http", ignoreCase = true) && !text.contains("www.", ignoreCase = true)) {
            return emptyList()
        }
        return URL_REGEX.findAll(text).mapNotNull { match ->
            var end = match.range.last
            while (end > match.range.first && text[end] in TRAILING_PUNCTUATION) end--
            val url = match.value.substring(0, end - match.range.first + 1)
            if (url.length < 4) return@mapNotNull null
            TerminalLink(url = url, start = match.range.first, end = end + 1)
        }.toList()
    }

    /** Adds the scheme for scheme-less `www.` links so ACTION_VIEW can open them. */
    fun normalize(url: String): String =
        if (url.startsWith("www.", ignoreCase = true)) "https://$url" else url
}
