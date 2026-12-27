package com.portpilot.app.terminal

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertFalse
import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertTrue

class AnsiParserExtendedTest {

    @Test
    fun `SGR 256-color foreground`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 38;5;196 m = 256-color red foreground
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('3', model)
        parser.feed('8', model)
        parser.feed(';', model)
        parser.feed('5', model)
        parser.feed(';', model)
        parser.feed('1', model)
        parser.feed('9', model)
        parser.feed('6', model)
        parser.feed('m', model)
        parser.feed('R', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(Color(255 / 255f, 55 / 255f, 55 / 255f), cell.foreground) // 256-color 196 = red
    }

    @Test
    fun `SGR 256-color background`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 48;5;21 m = 256-color blue background
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('4', model)
        parser.feed('8', model)
        parser.feed(';', model)
        parser.feed('5', model)
        parser.feed(';', model)
        parser.feed('2', model)
        parser.feed('1', model)
        parser.feed('m', model)
        parser.feed('B', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(Color(55 / 255f, 55 / 255f, 255 / 255f), cell.background) // 256-color 21 = dark blue
    }

    @Test
    fun `SGR true-color foreground RGB`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 38;2;255;128;0 m = true-color orange foreground
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('3', model)
        parser.feed('8', model)
        parser.feed(';', model)
        parser.feed('2', model)
        parser.feed(';', model)
        parser.feed('2', model)
        parser.feed('5', model)
        parser.feed('5', model)
        parser.feed(';', model)
        parser.feed('1', model)
        parser.feed('2', model)
        parser.feed('8', model)
        parser.feed(';', model)
        parser.feed('0', model)
        parser.feed('m', model)
        parser.feed('O', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(Color(255, 128, 0), cell.foreground)
    }

    @Test
    fun `SGR true-color background RGB`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 48;2;0;255;0 m = true-color green background
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('4', model)
        parser.feed('8', model)
        parser.feed(';', model)
        parser.feed('2', model)
        parser.feed(';', model)
        parser.feed('0', model)
        parser.feed(';', model)
        parser.feed('2', model)
        parser.feed('5', model)
        parser.feed('5', model)
        parser.feed(';', model)
        parser.feed('0', model)
        parser.feed('m', model)
        parser.feed('G', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(Color(0, 255, 0), cell.background)
    }

    @Test
    fun `SGR 39 default foreground`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('3', model)
        parser.feed('1', model)
        parser.feed('m', model) // bold red
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('3', model)
        parser.feed('9', model)
        parser.feed('m', model) // default foreground
        parser.feed('R', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(false, cell.bold)
        assertNull(cell.foreground)
    }

    @Test
    fun `SGR 49 default background`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('4', model)
        parser.feed('2', model)
        parser.feed('m', model) // green background
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('4', model)
        parser.feed('9', model)
        parser.feed('m', model) // default background
        parser.feed('B', model)
        val cell = model.getVisibleRows()[0][0]
        assertNull(cell.background)
    }

    @Test
    fun `CSI DECTCEM cursor visibility`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI ? 25 h = show cursor
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('?', model)
        parser.feed('2', model)
        parser.feed('5', model)
        parser.feed('h', model)
        assertFalse(model.cursorHidden)
        // CSI ? 25 l = hide cursor
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('?', model)
        parser.feed('2', model)
        parser.feed('5', model)
        parser.feed('l', model)
        assertTrue(model.cursorHidden)
    }

    @Test
    fun `CSI set scroll region`() {
        val model = TerminalModel(10, 10)
        val parser = AnsiParser()
        // CSI 2;8 r = set scroll region rows 2-8
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('2', model)
        parser.feed(';', model)
        parser.feed('8', model)
        parser.feed('r', model)
        assertEquals(1, model.scrollRegionTop) // 1-indexed to 0-indexed
        assertEquals(7, model.scrollRegionBottom)
    }

    @Test
    fun `cursor forward wraps within region`() {
        val model = TerminalModel(5, 5)
        val parser = AnsiParser()
        model.moveCursorTo(0, 3)
        // CSI 5 C = move forward 5 (wraps to col 4)
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('5', model)
        parser.feed('C', model)
        assertEquals(4, model.cursorCol) // clamped to cols-1
    }

    @Test
    fun `multiple SGR parameters bold+underline`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // CSI 1;4 m = bold + underline
        parser.feed('\u001B', model)
        parser.feed('[', model)
        parser.feed('1', model)
        parser.feed(';', model)
        parser.feed('4', model)
        parser.feed('m', model)
        parser.feed('X', model)
        val cell = model.getVisibleRows()[0][0]
        assertEquals(true, cell.bold)
        assertEquals(true, cell.underline)
    }

    @Test
    fun `carriage return then write overwrites`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        parser.feed('H', model)
        parser.feed('e', model)
        parser.feed('l', model)
        parser.feed('l', model)
        parser.feed('o', model)
        parser.feed('\r', model)
        parser.feed('W', model)
        parser.feed('o', model)
        parser.feed('r', model)
        parser.feed('l', model)
        parser.feed('d', model)
        val row = model.getVisibleRows()[0]
        assertEquals("World", row.subList(0, 5).map { it.char }.joinToString(""))
    }
}
