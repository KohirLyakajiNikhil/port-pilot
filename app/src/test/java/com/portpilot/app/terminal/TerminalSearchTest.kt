package com.portpilot.app.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TerminalSearchTest {

    private fun screenText(model: TerminalModel, row: Int): String =
        model.cells[row].joinToString("") { it.char.toString() }.trimEnd()

    @Test
    fun `search finds matches on the visible screen`() {
        val model = TerminalModel(5, 40)
        model.writeString("deploy ERROR alpha\n")
        model.writeString("build OK beta\n")
        model.writeString("test ERROR gamma")

        model.setSearchQuery("ERROR")

        val state = model.searchState.value
        assertTrue(state.active)
        assertEquals(2, state.matches.size)
        // First match on line 0, second on line 2
        assertEquals(0, state.matches[0].line)
        assertEquals(2, state.matches[1].line)
        val line0 = screenText(model, 0)
        assertEquals(line0.indexOf("ERROR"), state.matches[0].startCol)
        assertEquals(line0.indexOf("ERROR") + 5, state.matches[0].endCol)
    }

    @Test
    fun `search finds matches in scrollback`() {
        val model = TerminalModel(3, 40)
        // Fill more lines than fit: the needle scrolls into scrollback
        model.writeString("needle one\n")
        model.writeString("filler a\n")
        model.writeString("filler b\n")
        model.writeString("filler c\n")
        model.writeString("needle two")

        model.setSearchQuery("needle")

        // The parser publishes snapshots after every output chunk; tests must
        // do the same before reading display.value.
        model.updateScreen()

        val state = model.searchState.value
        assertTrue(state.active)
        assertEquals(2, state.matches.size)

        // Combined display = scrollback lines + screen rows; both needles are
        // reachable in that coordinate space.
        val displayText = model.display.value.lines.map { row ->
            row.joinToString("") { it.char.toString() }
        }
        state.matches.forEach { match ->
            val line = displayText[match.line]
            assertEquals("needle", line.substring(match.startCol, match.endCol), "line=$line")
        }
        assertTrue(state.matches[0].line < state.matches[1].line)
    }

    @Test
    fun `search is case-insensitive and non-overlapping`() {
        val model = TerminalModel(2, 40)
        model.writeString("abcABC abc")
        model.setSearchQuery("abc")
        val state = model.searchState.value
        assertEquals(3, state.matches.size)
        state.matches.zipWithNext { a, b ->
            assertTrue(b.startCol >= a.endCol)
        }
    }

    @Test
    fun `next and previous wrap around`() {
        val model = TerminalModel(2, 40)
        model.writeString("x hit y hit z")
        model.setSearchQuery("hit")
        val state = model.searchState.value
        assertEquals(2, state.matches.size)
        assertEquals(0, state.currentIndex)

        model.searchNext()
        assertEquals(1, model.searchState.value.currentIndex)
        model.searchNext()
        assertEquals(0, model.searchState.value.currentIndex, "wraps forward")
        model.searchPrevious()
        assertEquals(1, model.searchState.value.currentIndex, "wraps backward")
    }

    @Test
    fun `blank query clears search`() {
        val model = TerminalModel(2, 40)
        model.writeString("find me")
        model.setSearchQuery("find")
        assertTrue(model.searchState.value.active)
        model.setSearchQuery("   ")
        assertFalse(model.searchState.value.active)
        assertTrue(model.searchState.value.matches.isEmpty())
        assertEquals(-1, model.searchState.value.currentIndex)
    }

    @Test
    fun `clearSearch resets state`() {
        val model = TerminalModel(2, 40)
        model.writeString("find me")
        model.setSearchQuery("find")
        model.clearSearch()
        val state = model.searchState.value
        assertFalse(state.active)
        assertEquals("", state.query)
        assertTrue(state.matches.isEmpty())
    }

    @Test
    fun `no match yields empty state with zero index`() {
        val model = TerminalModel(2, 40)
        model.writeString("nothing here")
        model.setSearchQuery("absent")
        val state = model.searchState.value
        assertTrue(state.active)
        assertTrue(state.matches.isEmpty())
        assertEquals(-1, state.currentIndex)
        assertFalse(state.hasMatches)
    }

    @Test
    fun `resize clears the search`() {
        val model = TerminalModel(4, 40)
        model.writeString("find me")
        model.setSearchQuery("find")
        assertTrue(model.searchState.value.active)
        model.resize(3, 30)
        assertFalse(model.searchState.value.active)
    }

    @Test
    fun `search skips alternate screen scrollback`() {
        val model = TerminalModel(3, 40)
        model.writeString("needle in main")
        model.enableAlternateScreen(true)
        model.writeString("needle on alt")
        model.updateScreen()
        model.setSearchQuery("needle")

        val state = model.searchState.value
        // Only the alternate-screen rows are searched; the main-screen content
        // is not part of the visible buffer.
        assertEquals(1, state.matches.size)
        val altText = model.display.value.lines.first().joinToString("") { it.char.toString() }
        assertEquals("needle on alt".indexOf("needle"), state.matches[0].startCol)
        assertTrue(altText.contains("needle"))
    }
}
