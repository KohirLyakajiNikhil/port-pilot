package com.portpilot.app.terminal

import com.portpilot.app.terminal.AnsiParser
import com.portpilot.app.terminal.TerminalModel
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

class AnsiParserTest {

    @Test
    fun `plain text is written to model`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        "Hello".forEach { parser.feed(it, model) }
        val row = model.getVisibleRows()[0]
        assertEquals("Hello", row.map { it.char }.joinToString("").trimEnd())
    }

    @Test
    fun `CSI cursor_up moves cursor up`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        model.moveCursorTo(3, 0)
        // CSI 2 A = move up 2
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('2', model)
        parser.feed('A', model)
        assertEquals(1, model.cursorRow)
    }

    @Test
    fun `CSI cursor_down moves cursor down`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('2', model)
        parser.feed('B', model)
        assertEquals(2, model.cursorRow)
    }

    @Test
    fun `CSI cursor_right moves cursor right`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('3', model)
        parser.feed('C', model)
        assertEquals(3, model.cursorCol)
    }

    @Test
    fun `CSI cursor_left moves cursor left`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        model.moveCursorTo(0, 5)
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('2', model)
        parser.feed('D', model)
        assertEquals(3, model.cursorCol)
    }

    @Test
    fun `CSI cursor_position moves to row col`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 5;10H = row 5, col 10 (1-indexed)
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('5', model)
        parser.feed(';', model)
        parser.feed('1', model)
        parser.feed('0', model)
        parser.feed('H', model)
        assertEquals(4, model.cursorRow) // 1-indexed -> 0-indexed
        assertEquals(9, model.cursorCol) // 1-indexed -> 0-indexed
    }

    @Test
    fun `CSI erase_screen clears screen`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        model.writeString("Some text")
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('2', model)
        parser.feed('J', model)
        val row = model.getVisibleRows()[0]
        assertTrue(row.all { it.char == ' ' })
    }

    @Test
    fun `CSI erase_line clears line`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        model.writeString("Some text")
        model.moveCursorTo(0, 0) // ESC[K clears from cursor to end of line
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('K', model)
        val row = model.getVisibleRows()[0]
        assertTrue(row.all { it.char == ' ' })
    }

    @Test
    fun `SGR bold sets bold attribute`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 1 m = bold
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('1', model)
        parser.feed('m', model)
        parser.feed('B', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(true, cell.bold)
    }

    @Test
    fun `SGR reset clears all attributes`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('1', model)
        parser.feed('m', model)
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('0', model)
        parser.feed('m', model)
        parser.feed('R', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(false, cell.bold)
    }

    @Test
    fun `SGR foreground_red sets red color`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 31 m = red foreground
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('3', model)
        parser.feed('1', model)
        parser.feed('m', model)
        parser.feed('R', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(Color(0xFF800000), cell.foreground)
    }

    @Test
    fun `SGR background_green sets green background`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 42 m = green background
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('4', model)
        parser.feed('2', model)
        parser.feed('m', model)
        parser.feed('G', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(Color(0xFF008000), cell.background)
    }

    @Test
    fun `ESC c resets screen`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        model.writeString("Hello")
        parser.feed('\u001B', model)
        parser.feed('c', model)
        val row = model.getVisibleRows()[0]
        assertTrue(row.all { it.char == ' ' })
    }

    @Test
    fun `ESC H moves cursor home`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        model.moveCursorTo(3, 5)
        parser.feed('\u001B', model)
        parser.feed('H', model)
        assertEquals(0, model.cursorRow)
        assertEquals(0, model.cursorCol)
    }

    @Test
    fun `unknown_escape_sequence_is_ignored`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('?', model)
        parser.feed('2', model)
        parser.feed('5', model)
        parser.feed('h', model) // DECTCEM - show cursor, should be ignored by parser
        // Model should be unchanged
        val row = model.getVisibleRows()[0]
        assertTrue(row.all { it.char == ' ' })
    }

    @Test
    fun `carriage_return_and_newline_combined`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CRLF sequence
        parser.feed('A', model)
        parser.feed('\r', model)
        parser.feed('\n', model)
        assertEquals(0, model.cursorCol)
        assertEquals(1, model.cursorRow)
    }

    @Test
    fun `multiple_SGR_parameters`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 1;31m = bold + red
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('1', model)
        parser.feed(';', model)
        parser.feed('3', model)
        parser.feed('1', model)
        parser.feed('m', model)
        parser.feed('X', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(true, cell.bold)
        assertEquals(Color(0xFF800000), cell.foreground)
    }
}
