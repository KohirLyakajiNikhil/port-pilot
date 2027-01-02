package com.portpilot.app.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests for the VT sequences added to make full-screen apps (nano, vim, htop)
 * work: alternate screen buffer, partial erase modes, cursor positioning,
 * line insert/delete, region scroll, and the DSR cursor-position report.
 */
class AnsiParserNewSeqTest {

    private fun feed(parser: AnsiParser, model: TerminalModel, s: String) {
        for (ch in s) parser.feed(ch, model)
    }

    @Test
    fun `alternate screen switches buffer and back`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        // Write on the main screen
        feed(parser, model, "MAIN")
        assertFalse(model.alternateScreen)

        // ESC[?1049h — enter alternate screen
        feed(parser, model, "\u001B[?1049h")
        assertTrue(model.alternateScreen)
        // Alternate screen starts blank
        assertTrue(model.getVisibleRows()[0].all { it.char == ' ' })

        // Write on the alternate screen
        feed(parser, model, "ALT")
        assertEquals("ALT", model.getVisibleRows()[0].subList(0, 3).joinToString("") { it.char.toString() })

        // ESC[?1049l — leave alternate screen, main screen is restored
        feed(parser, model, "\u001B[?1049l")
        assertFalse(model.alternateScreen)
        assertEquals("MAIN", model.getVisibleRows()[0].subList(0, 4).joinToString("") { it.char.toString() })
    }

    @Test
    fun `erase screen mode 0 clears from cursor to end`() {
        val model = TerminalModel(3, 10)
        val parser = AnsiParser()
        feed(parser, model, "AB\r\nCD\r\nEF")
        // Move to row 2 (0-based 1), col 1 and erase to end of screen
        feed(parser, model, "\u001B[2;2H\u001B[0J")
        val rows = model.getVisibleRows()
        // Row 0 fully preserved
        assertEquals("AB", rows[0].subList(0, 2).joinToString("") { it.char.toString() })
        // Row 1: col 0 preserved ("C"), rest cleared
        assertEquals("C", rows[1].subList(0, 1).joinToString("") { it.char.toString() })
        assertTrue(rows[1].subList(1, 10).all { it.char == ' ' })
        // Row 2 fully cleared
        assertTrue(rows[2].all { it.char == ' ' })
    }

    @Test
    fun `erase line mode 1 clears from start to cursor`() {
        val model = TerminalModel(3, 10)
        val parser = AnsiParser()
        feed(parser, model, "HELLO")
        // Cursor is now at col 5. Move back to col 3 and erase from start to cursor.
        feed(parser, model, "\u001B[1;3H\u001B[1K")
        val row = model.getVisibleRows()[0]
        // Cols 0..2 cleared, "LO" remains at cols 3..4
        assertTrue(row.subList(0, 3).all { it.char == ' ' })
        assertEquals("LO", row.subList(3, 5).joinToString("") { it.char.toString() })
    }

    @Test
    fun `cursor column absolute G and row absolute d`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        feed(parser, model, "\u001B[7G") // CHA: column 7 (1-based) -> col 6
        assertEquals(0, model.cursorRow) // row unchanged by G
        assertEquals(6, model.cursorCol)
        feed(parser, model, "\u001B[4d") // VPA: row 4 (1-based) -> row 3
        assertEquals(3, model.cursorRow)
        assertEquals(6, model.cursorCol) // column unchanged by d
    }

    @Test
    fun `cursor next line E and prev line F`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        feed(parser, model, "XYZ\u001B[2E")
        assertEquals(2, model.cursorRow)
        assertEquals(0, model.cursorCol)
        feed(parser, model, "\u001B[F")
        assertEquals(1, model.cursorRow)
        assertEquals(0, model.cursorCol)
    }

    @Test
    fun `erase chars X blanks cells without moving cursor`() {
        val model = TerminalModel(3, 10)
        val parser = AnsiParser()
        feed(parser, model, "ABCDEF")
        feed(parser, model, "\u001B[1;2H\u001B[2X") // cursor to col 1, erase 2 chars (cols 1-2)
        val row = model.getVisibleRows()[0]
        assertEquals("A", row.subList(0, 1).joinToString("") { it.char.toString() })
        assertTrue(row.subList(1, 3).all { it.char == ' ' }) // cols 1-2 erased
        assertEquals("DEF", row.subList(3, 6).joinToString("") { it.char.toString() })
    }

    @Test
    fun `insert and delete lines shift content within region`() {
        val model = TerminalModel(4, 10)
        val parser = AnsiParser()
        feed(parser, model, "L1\r\nL2\r\nL3\r\nL4")
        // Cursor at row 3 (0-based 3). Insert 1 line at row 1.
        feed(parser, model, "\u001B[2;1H\u001B[1L")
        val rows = model.getVisibleRows()
        assertEquals("L1", rows[0].subList(0, 2).joinToString("") { it.char.toString() })
        assertTrue(rows[1].all { it.char == ' ' }) // new blank line
        assertEquals("L2", rows[2].subList(0, 2).joinToString("") { it.char.toString() })
        assertEquals("L3", rows[3].subList(0, 2).joinToString("") { it.char.toString() })
    }

    @Test
    fun `DSR cursor position report invokes callback with 1-based coords`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        var reportedRow = -1
        var reportedCol = -1
        parser.cursorPositionReporter = { row, col ->
            reportedRow = row
            reportedCol = col
        }
        feed(parser, model, "\u001B[3;5H\u001B[6n")
        assertEquals(3, reportedRow)
        assertEquals(5, reportedCol)
    }

    @Test
    fun `ESC M reverse index scrolls region down at top`() {
        val model = TerminalModel(3, 10)
        val parser = AnsiParser()
        feed(parser, model, "A\r\nB\r\nC")
        // Move to row 0 and reverse index — should scroll the region down
        feed(parser, model, "\u001B[1;1H\u001BM")
        val rows = model.getVisibleRows()
        // Top line cleared by the scroll, content shifted down
        assertTrue(rows[0].all { it.char == ' ' })
        assertEquals("A", rows[1].subList(0, 1).joinToString("") { it.char.toString() })
    }

    @Test
    fun `save and restore cursor with ESC 7 and ESC 8`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        feed(parser, model, "\u001B[2;4H\u001B7") // save at row 2 col 4
        feed(parser, model, "\u001B[5;10H") // move away
        feed(parser, model, "\u001B8") // restore
        assertEquals(1, model.cursorRow)
        assertEquals(3, model.cursorCol)
    }

    @Test
    fun `DCH deletes char and shifts the whole tail left (mid-line backspace)`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        // Type "sudo", move left twice (readline echoes \b), then delete 'u'.
        // Bash performs the deletion with DCH (ESC[P) after repositioning.
        feed(parser, model, "sudo")
        feed(parser, model, "\b\b")          // two Left arrows: cursor to col 2
        feed(parser, model, "\b")             // readline repositions onto the deleted char
        feed(parser, model, "\u001B[P")      // DCH at col 1 deletes 'u'
        val row = model.getVisibleRows()[0]
        assertEquals("sdo", row.subList(0, 3).joinToString("") { it.char.toString() })
        // The vacated position at the end of the line must be blanked — the
        // old "extra o" bug left it filled.
        assertTrue(row[3].char == ' ')
        assertTrue(row.subList(4, 20).all { it.char == ' ' })
    }

    @Test
    fun `DCH mid-line shifts full tail not just one cell`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        feed(parser, model, "abcdef")
        feed(parser, model, "\u001B[1;2H\u001B[2P") // delete 2 chars at col 1
        val row = model.getVisibleRows()[0]
        assertEquals("adef", row.subList(0, 4).joinToString("") { it.char.toString() })
        assertTrue(row.subList(4, 20).all { it.char == ' ' })
    }

    @Test
    fun `resize anchors content top-left and does not shift rows down`() {
        val model = TerminalModel(18, 46)
        val parser = AnsiParser()
        // Full-screen app enters alternate screen and draws a dialog at the top.
        feed(parser, model, "\u001B[?1049h\u001B[H\u001B[2J")
        feed(parser, model, "\u001B[1;1HPending kernel upgrade")
        feed(parser, model, "\u001B[2;1H<Ok>")
        // Keyboard hides: terminal grows from 18 to 32 rows.
        model.resize(32, 46)
        // Existing content must stay at rows 0/1, NOT move down to rows 14/15.
        assertEquals("Pending kernel upgrade", rowText(model, 0).trimEnd())
        assertEquals("<Ok>", rowText(model, 1).trimEnd())
        assertTrue(rowText(model, 16).isBlank())
        // The app redraws after SIGWINCH at the same rows; no duplicate remains.
        feed(parser, model, "\u001B[1;1HPending kernel upgrade\u001B[2;1H<Ok>")
        val occurrences = model.getVisibleRows().count { row ->
            row.joinToString("") { it.char.toString() }.contains("Pending kernel upgrade")
        }
        assertEquals(1, occurrences)
    }

    @Test
    fun `resize keeps top-left columns and drops bottom rows when shrinking`() {
        val model = TerminalModel(10, 20)
        val parser = AnsiParser()
        feed(parser, model, "LINE0\r\nLINE1\r\nLINE2\r\nLINE3")
        model.resize(2, 20)
        assertEquals("LINE0", rowText(model, 0).trimEnd())
        assertEquals("LINE1", rowText(model, 1).trimEnd())
    }

    private fun rowText(model: TerminalModel, row: Int): String =
        model.getVisibleRows()[row].joinToString("") { it.char.toString() }

    @Test
    fun `BS control char moves cursor left (readline Left-arrow echo)`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        // User types "sudo" at the prompt, then presses Left twice.
        // Bash echoes two backspaces to move the terminal cursor left.
        feed(parser, model, "sudo")
        assertEquals(4, model.cursorCol)
        feed(parser, model, "\b\b")
        assertEquals(2, model.cursorCol)
        // The visible cursor block must render at the new column.
        val row = model.getVisibleRows()[0]
        assertTrue(model.cursorCol == 2)
        assertEquals('d', row[2].char) // char under the cursor is untouched
    }

    @Test
    fun `application cursor mode DECCKM toggles with CSI 1 h l and ESC equals`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        assertFalse(model.applicationCursor)
        // CSI ? 1 h — ncurses smkx enables application cursor keys
        feed(parser, model, "\u001B[?1h")
        assertTrue(model.applicationCursor)
        // ESC > — numeric keypad mode disables it
        feed(parser, model, "\u001B>")
        assertFalse(model.applicationCursor)
        // ESC = — application keypad mode enables it
        feed(parser, model, "\u001B=")
        assertTrue(model.applicationCursor)
        // CSI ? 1 l — rmkx disables it
        feed(parser, model, "\u001B[?1l")
        assertFalse(model.applicationCursor)
    }

    @Test
    fun `bracketed paste mode toggles with CSI 2004 h l`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        assertFalse(model.bracketedPaste)
        feed(parser, model, "\u001B[?2004h")
        assertTrue(model.bracketedPaste)
        feed(parser, model, "\u001B[?2004l")
        assertFalse(model.bracketedPaste)
    }

    @Test
    fun `autowrap mode toggles with CSI 7 h l`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        assertTrue(model.wrapMode)
        feed(parser, model, "\u001B[?7l")
        assertFalse(model.wrapMode)
        feed(parser, model, "\u001B[?7h")
        assertTrue(model.wrapMode)
    }

    @Test
    fun `ESC c full reset clears screen and modes`() {
        val model = TerminalModel(5, 10)
        val parser = AnsiParser()
        feed(parser, model, "HELLO\u001B[?1049h")
        assertTrue(model.alternateScreen)
        feed(parser, model, "\u001Bc")
        assertFalse(model.alternateScreen)
        assertTrue(model.getVisibleRows()[0].all { it.char == ' ' })
        assertEquals(0, model.cursorRow)
        assertEquals(0, model.cursorCol)
    }

    @Test
    fun `OSC window title with BEL is ignored and prompt stays on one line`() {
        val model = TerminalModel(5, 40)
        val parser = AnsiParser()
        // Typical bash PS1: \[\e]0;user@host: ~\a\]user@host:~$ 
        feed(parser, model, "\u001B]0;user@host: ~\u0007user@host:~$ ")
        val line = model.getVisibleRows()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertEquals("user@host:~$", line)
        assertEquals(0, model.cursorRow)
    }

    @Test
    fun `OSC terminated by ST is ignored`() {
        val model = TerminalModel(5, 40)
        val parser = AnsiParser()
        feed(parser, model, "\u001B]2;my title\u001B\\OK")
        val line = model.getVisibleRows()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertEquals("OK", line)
    }

    @Test
    fun `DCS payload terminated by ST is ignored`() {
        val model = TerminalModel(5, 40)
        val parser = AnsiParser()
        feed(parser, model, "A\u001BP1\$r0m\u001B\\B")
        val line = model.getVisibleRows()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertEquals("AB", line)
    }

    @Test
    fun `charset designator ESC ( B does not leak B as text`() {
        val model = TerminalModel(5, 20)
        val parser = AnsiParser()
        feed(parser, model, "\u001B(Bhi")
        val line = model.getVisibleRows()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertEquals("hi", line)
    }
}
