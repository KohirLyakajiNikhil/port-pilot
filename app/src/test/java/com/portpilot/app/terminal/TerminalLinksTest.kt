package com.portpilot.app.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TerminalLinksTest {

    @Test
    fun `detects plain https link`() {
        val links = TerminalLinks.detect("see https://example.com/page for info")
        assertEquals(1, links.size)
        assertEquals("https://example.com/page", links[0].url)
        assertEquals(4, links[0].start)
        assertEquals(4 + "https://example.com/page".length, links[0].end)
    }

    @Test
    fun `trims trailing sentence punctuation`() {
        val links = TerminalLinks.detect("visit https://example.com.")
        assertEquals("https://example.com", links[0].url)

        val links2 = TerminalLinks.detect("(open https://example.com/x), then")
        assertEquals("https://example.com/x", links2[0].url)
    }

    @Test
    fun `detects www links without scheme`() {
        val links = TerminalLinks.detect("docs: www.example.com/docs")
        assertEquals(1, links.size)
        assertEquals("www.example.com/docs", links[0].url)
        assertEquals("https://www.example.com/docs", TerminalLinks.normalize(links[0].url))
    }

    @Test
    fun `normalize keeps full urls unchanged`() {
        assertEquals("http://a.b/c", TerminalLinks.normalize("http://a.b/c"))
        assertEquals("https://a.b/c", TerminalLinks.normalize("https://a.b/c"))
    }

    @Test
    fun `multiple links in one line`() {
        val links = TerminalLinks.detect("https://a.io and www.b.io")
        assertEquals(2, links.size)
        assertTrue(links[0].end <= links[1].start)
    }

    @Test
    fun `no false positives in ordinary text`() {
        assertTrue(TerminalLinks.detect("no links here, just words").isEmpty())
        assertTrue(TerminalLinks.detect("").isEmpty())
        assertTrue(TerminalLinks.detect("http not a url wwwdotcom").isEmpty())
    }

    @Test
    fun `path characters are preserved`() {
        val links = TerminalLinks.detect("https://example.com/a/b?x=1&y=2#frag")
        assertEquals("https://example.com/a/b?x=1&y=2#frag", links[0].url)
    }
}
