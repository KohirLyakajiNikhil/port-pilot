package com.portpilot.app.terminal

import com.portpilot.app.terminal.TerminalModel
import com.portpilot.app.terminal.TerminalCell
import org.junit.jupiter.api.Test
import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class TerminalModelTest {

    @Test
    fun `writeChar places character at cursor`() {
        val model = TerminalModel(5, 10)
        model.writeChar('A')
        val row = model.getVisibleRows()[0]
        assertEquals('A', row[0].char)
        assertEquals(1, model.cursorCol)
        assertEquals(0, model.cursorRow)
    }

    @Test
    fun `writeString advances cursor`() {
        val model = TerminalModel(5, 10)
        model.writeString("Hello")
        assertEquals(5, model.cursorCol)
        val row = model.getVisibleRows()[0]
        assertEquals("Hello", row.map { it.char }.joinToString("").trimEnd())
    }

    @Test
    fun `newline moves cursor to next row`() {
        val model = TerminalModel(5, 10)
        model.writeString("Line1")
        model.writeChar('\n')
        assertEquals(0, model.cursorCol)
        assertEquals(1, model.cursorRow)
    }

    @Test
    fun `carriage_return resets column`() {
        val model = TerminalModel(5, 10)
        model.writeString("Hello")
        model.writeChar('\r')
        assertEquals(0, model.cursorCol)
        assertEquals(0, model.cursorRow)
    }

    @Test
    fun `tab advances to next 8-column boundary`() {
        val model = TerminalModel(5, 10)
        model.writeChar('A') // col 0 -> col 1
        model.writeChar('\t') // col 1 -> col 8
        assertEquals(8, model.cursorCol)
    }

    @Test
    fun `clearScreen resets all cells and cursor`() {
        val model = TerminalModel(5, 10)
        model.writeString("Hello World")
        model.clearScreen()
        val row = model.getVisibleRows()[0]
        assertTrue(row.all { it.char == ' ' })
        assertEquals(0, model.cursorRow)
        assertEquals(0, model.cursorCol)
    }

    @Test
    fun `moveCursorTo positions cursor`() {
        val model = TerminalModel(5, 10)
        model.moveCursorTo(3, 7)
        assertEquals(3, model.cursorRow)
        assertEquals(7, model.cursorCol)
    }

    @Test
    fun `moveCursorTo clamps to bounds`() {
        val model = TerminalModel(5, 10)
        model.moveCursorTo(100, 100)
        assertEquals(4, model.cursorRow)
        assertEquals(9, model.cursorCol)
    }

    @Test
    fun `scrollUp shifts rows within scroll region`() {
        val model = TerminalModel(5, 10)
        model.writeString("Row0")
        model.writeChar('\n')
        model.writeString("Row1")
        model.writeChar('\n')
        model.writeString("Row2")
        model.writeChar('\n')
        model.writeString("Row3")
        model.writeChar('\n')
        model.writeString("Row4")

        model.scrollUp()

        val rows = model.getVisibleRows()
        // Row0 should be gone, Row4's position should be cleared
        assertEquals("Row1", rows[0].map { it.char }.joinToString("").trimEnd())
        assertTrue(rows[4].all { it.char == ' ' })
    }

    @Test
    fun `setScrollRegion defines scrolling area`() {
        val model = TerminalModel(10, 10)
        model.setScrollRegion(2, 7)
        assertEquals(2, model.scrollRegionTop)
        assertEquals(7, model.scrollRegionBottom)
    }

    @Test
    fun `setAttribute changes current attributes`() {
        val model = TerminalModel(5, 10)
        model.setAttribute(com.portpilot.app.terminal.AnsiColor(bold = true))
        model.writeChar('B')
        val cell = model.getVisibleRows()[0][0]
        assertTrue(cell.bold)
    }

    @Test
    fun `getVisibleRows returns copies not live references`() {
        val model = TerminalModel(5, 10)
        model.writeChar('X')
        val rows = model.getVisibleRows()
        // Modifying the returned copy shouldn't affect the model
        rows[0][0].char = 'Y'
        val again = model.getVisibleRows()
        assertEquals('X', again[0][0].char)
    }

    @Test
    fun `writeChar wraps at column boundary`() {
        val model = TerminalModel(2, 3) // 2 rows, 3 cols
        model.writeString("ABCD") // ABC on row 0, D wraps to row 1
        assertEquals(1, model.cursorRow)
        assertEquals(1, model.cursorCol)
        val rows = model.getVisibleRows()
        assertEquals("ABC", rows[0].map { it.char }.joinToString(""))
        assertEquals("D  ", rows[1].map { it.char }.joinToString(""))
    }

    @Test
    fun `TerminalCell copy preserves all fields`() {
        val original = TerminalCell('A', foreground = Color.Black, bold = true)
        val copy = original.copy()
        assertEquals(original.char, copy.char)
        assertEquals(original.bold, copy.bold)
    }

    @Test
    fun `AlternateScreen toggles and restores`() {
        val model = TerminalModel(5, 12) // wide enough for "Main Screen"
        model.writeString("Main Screen")
        model.enableAlternateScreen(true)
        // Alternate screen should be empty initially
        val altRows = model.getVisibleRows()
        assertTrue(altRows[0].all { it.char == ' ' })
        model.enableAlternateScreen(false)
        val mainRows = model.getVisibleRows()
        assertEquals("Main Screen", mainRows[0].map { it.char }.joinToString("").trimEnd())
    }

    @Test
    fun `updateScreen publishes a changed snapshot after in-place write`() {
        val model = TerminalModel(2, 5)
        val before = model.screen.value
        model.writeChar('A')
        model.updateScreen()
        val after = model.screen.value
        assertTrue(before !== after)
        assertEquals(' ', before[0][0].char)
        assertEquals('A', after[0][0].char)
    }
}
