package com.portpilot.app.terminal

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AnsiColor(
    val foreground: Color? = null,
    val background: Color? = null,
    val bold: Boolean = false,
    val underline: Boolean = false,
    val blink: Boolean = false,
    val reverse: Boolean = false
)

data class TerminalCell(
    var char: Char = ' ',
    var foreground: Color? = null,
    var background: Color? = null,
    var bold: Boolean = false,
    var underline: Boolean = false,
    var reverse: Boolean = false
) {
    fun clear() {
        char = ' '
        foreground = null
        background = null
        bold = false
        underline = false
        reverse = false
    }
}

/**
 * Represents a selection range in the terminal buffer.
 */
data class Selection(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int
) {
    fun isEmpty() = startRow == endRow && startCol == endCol
    fun contains(row: Int, col: Int): Boolean {
        if (startRow < endRow || (startRow == endRow && startCol <= endCol)) {
            return (row > startRow || (row == startRow && col >= startCol)) &&
                   (row < endRow || (row == endRow && col <= endCol))
        } else {
            return (row < startRow || (row == startRow && col <= startCol)) &&
                   (row > endRow || (row == endRow && col >= endCol))
        }
    }
}

/**
 * A line in the scrollback buffer.
 */
data class ScrollbackLine(
    val cells: List<TerminalCell>,
    val wrapped: Boolean = false
)

/**
 * One search result: [line] indexes the combined display list (scrollback +
 * visible screen), columns are [startCol] inclusive / [endCol] exclusive.
 */
data class SearchMatch(
    val line: Int,
    val startCol: Int,
    val endCol: Int
)

/** Immutable search state published to the terminal UI. */
data class TerminalSearchState(
    val query: String = "",
    val active: Boolean = false,
    val matches: List<SearchMatch> = emptyList(),
    val currentIndex: Int = -1
) {
    val hasMatches: Boolean get() = matches.isNotEmpty()
}

/**
 * Immutable view of what should be drawn: scrollback lines followed by the
 * visible screen (or only the visible screen while the alternate buffer is
 * active), plus the cursor position in that combined list.
 *
 * Deliberately not a data class: every published snapshot is a fresh instance
 * so StateFlow always emits, without deep-comparing thousands of cells.
 */
class TerminalSnapshot(
    val lines: List<List<TerminalCell>>,
    val cursorLine: Int,
    val cursorCol: Int,
    val cursorHidden: Boolean,
    val scrollbackCount: Int,
    val alternateScreen: Boolean
)

class TerminalModel(rows: Int, cols: Int) {
    var rows: Int = rows
        private set
    var cols: Int = cols
        private set
    var cells = Array(rows) { Array(cols) { TerminalCell() } }
        private set
    var cursorRow: Int = 0
    var cursorCol: Int = 0
    var scrollRegionTop: Int = 0
    var scrollRegionBottom: Int = rows - 1
    var cursorHidden: Boolean = false
    var wrapMode: Boolean = true
    var insertMode: Boolean = false
    var alternateScreen: Boolean = false
    private var altScreen = Array(rows) { Array(cols) { TerminalCell() } }
    var currentAttrs = AnsiColor()

    // Saved cursor position for ESC 7 / ESC 8 and CSI s / CSI u
    private var savedCursorRow: Int = 0
    private var savedCursorCol: Int = 0

    // DEC private mode: bracketed paste (CSI ?2004h). When active, pasted text
    // should be wrapped in ESC[200~ ... ESC[201~ so the app can tell it apart
    // from typed input.
    var bracketedPaste: Boolean = false

    // DECCKM (CSI ?1h/l) and DECPAM/DECPNM (ESC = / ESC >): when true, the app
    // expects Application cursor-key sequences — arrows as ESC O A/B/C/D and
    // Home/End as ESC O H/F — instead of the normal ESC [ A form. nano, vim
    // and less enable this via smkx while they run.
    var applicationCursor: Boolean = false

    // Scrollback buffer — stores immutable copies of lines that scroll off the
    // top of the screen. Kept as snapshots (never mutated in place) so the
    // display list can reference them without copying the whole history on
    // every output chunk.
    private val scrollback = ArrayDeque<ScrollbackLine>()
    var maxScrollback: Int = 5000

    // Text selection
    var selectionStart: Int = -1  // linear index: row * cols + col
    var selectionEnd: Int = -1
    var isSelecting: Boolean = false

    // Search across scrollback + visible screen. Line indices refer to the
    // combined display list (scrollback lines first, then screen rows) so the
    // UI can highlight a match and scroll straight to it.
    private val _searchState = MutableStateFlow(TerminalSearchState())
    val searchState: StateFlow<TerminalSearchState> = _searchState.asStateFlow()

    private fun snapshotScreen(): List<List<TerminalCell>> =
        cells.map { row -> row.map { it.copy() } }

    private val _screen = MutableStateFlow(snapshotScreen())
    val screen: StateFlow<List<List<TerminalCell>>> = _screen.asStateFlow()

    private fun buildSnapshot(): TerminalSnapshot {
        val visible = snapshotScreen()
        val withHistory = !alternateScreen && scrollback.isNotEmpty()
        val lines: List<List<TerminalCell>> = if (withHistory) {
            ArrayList<List<TerminalCell>>(scrollback.size + visible.size).apply {
                for (line in scrollback) add(line.cells)
                addAll(visible)
            }
        } else {
            visible
        }
        return TerminalSnapshot(
            lines = lines,
            cursorLine = (if (withHistory) scrollback.size else 0) + cursorRow,
            cursorCol = cursorCol,
            cursorHidden = cursorHidden,
            scrollbackCount = if (withHistory) scrollback.size else 0,
            alternateScreen = alternateScreen
        )
    }

    private val _display = MutableStateFlow(buildSnapshot())
    val display: StateFlow<TerminalSnapshot> = _display.asStateFlow()

    private val _selection = MutableStateFlow<Selection?>(null)
    val selection: StateFlow<Selection?> = _selection.asStateFlow()

    fun updateScreen() {
        // Publish deep copies of the visible rows: TerminalCell is mutated in
        // place, so snapshots that shared cell references would compare equal
        // and StateFlow would never emit, leaving the Compose view frozen.
        // Scrollback rows are already immutable snapshots and are reused as-is.
        _screen.value = snapshotScreen()
        _display.value = buildSnapshot()
    }

    fun clearScrollback() {
        scrollback.clear()
        updateScreen()
    }

    fun clearAll() {
        clearScrollback()
        clearScreen()
    }

    fun clearScreen() {
        for (row in cells) {
            for (cell in row) {
                cell.clear()
            }
        }
        cursorRow = 0
        cursorCol = 0
        clearSelection()
        updateScreen()
    }

    /**
     * Re-sizes the terminal grid to match the on-screen viewport / remote PTY.
     * Content is anchored to the TOP-LEFT like a real VT terminal: existing
     * rows keep their row/column numbers, rows past the new bottom are dropped
     * and newly exposed rows at the bottom are blank. (Anchoring to the bottom
     * instead shifted old content down whenever the keyboard closed, which
     * left ghost copies of full-screen apps like whiptail's "Pending kernel
     * upgrade" dialog underneath the redrawn screen.)
     */
    fun resize(newRows: Int, newCols: Int) {
        val r = newRows.coerceIn(1, 300)
        val c = newCols.coerceIn(1, 400)
        if (r == rows && c == cols) return
        val resized = Array(r) { Array(c) { TerminalCell() } }
        for (oldRow in 0 until minOf(rows, r)) {
            val src = cells[oldRow]
            for (oldCol in 0 until minOf(cols, c)) {
                resized[oldRow][oldCol] = src[oldCol].copy()
            }
        }
        cells = resized
        altScreen = Array(r) { Array(c) { TerminalCell() } }
        rows = r
        cols = c
        cursorRow = cursorRow.coerceIn(0, r - 1)
        cursorCol = cursorCol.coerceIn(0, c - 1)
        scrollRegionTop = 0
        scrollRegionBottom = r - 1
        clearSelection()
        clearSearch()
        updateScreen()
    }

    /** Full transcript (scrollback + visible screen) with trailing blanks trimmed. */
    fun getTranscriptText(): String {
        val all = ArrayList<List<TerminalCell>>()
        if (!alternateScreen) {
            for (line in scrollback) all.add(line.cells)
        }
        all.addAll(snapshotScreen())
        val rendered = all.map { row ->
            var end = row.size
            while (end > 0 && row[end - 1].char == ' ' && row[end - 1].background == null) end--
            row.subList(0, end).joinToString("") { it.char.toString() }
        }
        return rendered.dropLastWhile { it.isEmpty() }.joinToString("\n")
    }

    fun clearLine(row: Int) {
        if (row in cells.indices) {
            for (cell in cells[row]) {
                cell.clear()
            }
        }
        updateScreen()
    }

    fun writeChar(char: Char) {
        // Control characters are handled here so that direct callers
        // (writeString, error messages, tests) get proper cursor behavior
        // instead of writing a literal control-character glyph. The parser
        // handles these too for its own path and only forwards printable
        // chars (code >= 32) to writeChar, so there is no double handling.
        when (char) {
            '\n' -> {
                cursorCol = 0
                cursorRow++
                if (cursorRow > scrollRegionBottom) {
                    scrollUp()
                    cursorRow = scrollRegionBottom
                }
                return
            }
            '\r' -> {
                cursorCol = 0
                return
            }
            '\t' -> {
                cursorCol = ((cursorCol / 8) + 1) * 8
                if (cursorCol >= cols) {
                    cursorCol = 0
                    cursorRow++
                    if (cursorRow > scrollRegionBottom) {
                        scrollUp()
                        cursorRow = scrollRegionBottom
                    }
                }
                return
            }
            '\b' -> {
                cursorCol = (cursorCol - 1).coerceAtLeast(0)
                return
            }
        }

        if (cursorRow < 0 || cursorRow >= rows || cursorCol < 0 || cursorCol >= cols) return

        val cell = cells[cursorRow][cursorCol]
        cell.char = char
        cell.foreground = currentAttrs.foreground
        cell.background = currentAttrs.background
        cell.bold = currentAttrs.bold
        cell.underline = currentAttrs.underline
        cell.reverse = currentAttrs.reverse

        cursorCol++
        if (cursorCol >= cols) {
            if (wrapMode) {
                cursorCol = 0
                cursorRow++
                if (cursorRow > scrollRegionBottom) {
                    scrollUp()
                    cursorRow = scrollRegionBottom
                }
            } else {
                cursorCol = cols - 1
            }
        }
    }

    fun writeString(text: String) {
        for (ch in text) {
            writeChar(ch)
        }
    }

    fun moveCursorUp(n: Int) {
        cursorRow = (cursorRow - n).coerceAtLeast(0)
    }

    fun moveCursorDown(n: Int) {
        cursorRow = (cursorRow + n).coerceAtMost(rows - 1)
    }

    fun moveCursorForward(n: Int) {
        cursorCol = (cursorCol + n).coerceAtMost(cols - 1)
    }

    fun moveCursorBackward(n: Int) {
        cursorCol = (cursorCol - n).coerceAtLeast(0)
    }

    fun moveCursorTo(row: Int, col: Int) {
        cursorRow = row.coerceIn(0, rows - 1)
        cursorCol = col.coerceIn(0, cols - 1)
    }

    fun setScrollRegion(top: Int, bottom: Int) {
        scrollRegionTop = top.coerceIn(0, rows - 1)
        scrollRegionBottom = bottom.coerceIn(scrollRegionTop, rows - 1)
    }

    fun scrollUp() {
        // Push the top line into scrollback before it disappears. Only capture
        // real screen history: not while a full-screen alternate buffer (vim,
        // htop, less) is active, and not for sub-region scrolls.
        if (!alternateScreen && scrollRegionTop == 0) {
            val line = cells[scrollRegionTop].map { it.copy() }.toList()
            scrollback.addLast(ScrollbackLine(line))
            while (scrollback.size > maxScrollback) {
                scrollback.removeFirst()
            }
        }

        for (i in scrollRegionTop until scrollRegionBottom) {
            cells[i] = cells[i + 1].copyOf()
        }
        val lastRow = cells[scrollRegionBottom]
        for (cell in lastRow) {
            cell.clear()
        }
    }

    fun scrollDown() {
        if (scrollback.isEmpty()) return
        // Pull the last scrollback line back into the top of the scroll region.
        val line = scrollback.removeLast()
        for (i in scrollRegionBottom downTo scrollRegionTop + 1) {
            cells[i] = cells[i - 1].copyOf()
        }
        for (i in cells[scrollRegionTop].indices) {
            val src = line.cells.getOrNull(i)
            cells[scrollRegionTop][i] = if (src != null) src.copy() else TerminalCell()
        }
        updateScreen()
    }

    fun insertChars(count: Int) {
        if (cursorCol >= cols) return
        val endCol = (cursorCol + count).coerceAtMost(cols)
        val row = cells[cursorRow]
        for (i in cols - 1 downTo endCol) {
            if (i - count >= 0) {
                row[i] = row[i - count].copy()
            } else {
                row[i].clear()
            }
        }
        updateScreen()
    }

    fun deleteChars(count: Int) {
        // DCH: delete `count` characters starting at the cursor and shift the
        // ENTIRE remainder of the line left to fill the gap, blanking the vacated
        // positions at the end of the line. The previous implementation only
        // shifted `count` cells at the cursor and left the tail in place, which
        // duplicated the next character and never shortened the line — visible
        // as "a new character added at the end" when deleting mid-line in bash.
        if (cursorCol >= cols) return
        val c = count.coerceAtLeast(1)
        val row = cells[cursorRow]
        for (i in cursorCol until cols - c) {
            row[i] = row[i + c].copy()
        }
        for (i in maxOf(cursorCol, cols - c) until cols) {
            row[i].clear()
        }
        updateScreen()
    }

    fun setCursorVisibility(visible: Boolean) {
        cursorHidden = !visible
    }

    // ------------------------------------------------------------------ cursor save/restore

    fun saveCursor() {
        savedCursorRow = cursorRow
        savedCursorCol = cursorCol
    }

    fun restoreCursor() {
        cursorRow = savedCursorRow.coerceIn(0, rows - 1)
        cursorCol = savedCursorCol.coerceIn(0, cols - 1)
    }

    // ------------------------------------------------------------------ erase modes

    /** CSI 0 J / ESC[ J — clear from cursor to end of screen. */
    fun clearScreenToEnd() {
        for (c in cursorCol until cols) {
            cells[cursorRow][c].clear()
        }
        for (r in (cursorRow + 1) until rows) {
            for (cell in cells[r]) cell.clear()
        }
        updateScreen()
    }

    /** CSI 1 J — clear from start of screen to cursor. */
    fun clearScreenToStart() {
        for (r in 0 until cursorRow) {
            for (cell in cells[r]) cell.clear()
        }
        for (c in 0..cursorCol) {
            cells[cursorRow][c].clear()
        }
        updateScreen()
    }

    /** CSI 0 K / ESC[ K — clear from cursor to end of line. */
    fun clearLineToEnd() {
        for (c in cursorCol until cols) {
            cells[cursorRow][c].clear()
        }
        updateScreen()
    }

    /** CSI 1 K — clear from start of line to cursor. */
    fun clearLineToStart() {
        for (c in 0..cursorCol) {
            cells[cursorRow][c].clear()
        }
        updateScreen()
    }

    /** CSI n X — erase n characters from the cursor (replace with blanks). */
    fun eraseChars(count: Int) {
        val end = (cursorCol + count).coerceAtMost(cols)
        for (c in cursorCol until end) {
            cells[cursorRow][c].clear()
        }
        updateScreen()
    }

    // ------------------------------------------------------------------ cursor positioning

    /** CSI n G — move cursor to column n (1-based). */
    fun cursorToColumn(col: Int) {
        cursorCol = (col - 1).coerceIn(0, cols - 1)
    }

    /** CSI n d — move cursor to row n (1-based), column unchanged. */
    fun cursorToRow(row: Int) {
        cursorRow = (row - 1).coerceIn(0, rows - 1)
    }

    /** CSI n E — move to the beginning of the line n rows down. */
    fun cursorNextLine(n: Int) {
        cursorCol = 0
        cursorRow = (cursorRow + n).coerceAtMost(rows - 1)
    }

    /** CSI n F — move to the beginning of the line n rows up. */
    fun cursorPrevLine(n: Int) {
        cursorCol = 0
        cursorRow = (cursorRow - n).coerceAtLeast(0)
    }

    // ------------------------------------------------------------------ line insert/delete

    /** CSI n L — insert n blank lines at the cursor row, shifting down within the scroll region. */
    fun insertLines(n: Int) {
        val row = cursorRow.coerceIn(scrollRegionTop, scrollRegionBottom)
        for (i in 0 until n) {
            for (j in scrollRegionBottom downTo row + 1) {
                cells[j] = cells[j - 1].copyOf()
            }
            for (cell in cells[row]) cell.clear()
        }
        updateScreen()
    }

    /** CSI n M — delete n lines at the cursor row, shifting up within the scroll region. */
    fun deleteLines(n: Int) {
        val row = cursorRow.coerceIn(scrollRegionTop, scrollRegionBottom)
        for (i in 0 until n) {
            for (j in row until scrollRegionBottom) {
                cells[j] = cells[j + 1].copyOf()
            }
            for (cell in cells[scrollRegionBottom]) cell.clear()
        }
        updateScreen()
    }

    // ------------------------------------------------------------------ region scroll (SU/SD)

    /** CSI n S — scroll the region up n lines (top lines are lost, no scrollback capture). */
    fun scrollRegionUp(n: Int) {
        for (i in 0 until n) {
            for (j in scrollRegionTop until scrollRegionBottom) {
                cells[j] = cells[j + 1].copyOf()
            }
            for (cell in cells[scrollRegionBottom]) cell.clear()
        }
        updateScreen()
    }

    /** CSI n T — scroll the region down n lines (bottom lines are lost). */
    fun scrollRegionDown(n: Int) {
        for (i in 0 until n) {
            for (j in scrollRegionBottom downTo scrollRegionTop + 1) {
                cells[j] = cells[j - 1].copyOf()
            }
            for (cell in cells[scrollRegionTop]) cell.clear()
        }
        updateScreen()
    }

    // ------------------------------------------------------------------ line/screen control

    /** ESC D (Index) — move cursor down one line; scroll the region if at the bottom. */
    fun index() {
        if (cursorRow == scrollRegionBottom) {
            scrollUp()
        } else {
            cursorRow++
        }
    }

    /** ESC M (Reverse Index) — move cursor up one line; scroll the region down if at the top. */
    fun reverseIndex() {
        if (cursorRow == scrollRegionTop) {
            scrollRegionDown(1)
        } else {
            cursorRow--
        }
    }

    /** ESC E (Next Line) — carriage return + index. */
    fun nextLine() {
        cursorCol = 0
        index()
    }

    /** ESC c (Full Reset) — restore power-on state. */
    fun reset() {
        if (alternateScreen) enableAlternateScreen(false)
        clearScrollback()
        for (row in cells) {
            for (cell in row) cell.clear()
        }
        cursorRow = 0
        cursorCol = 0
        scrollRegionTop = 0
        scrollRegionBottom = rows - 1
        wrapMode = true
        insertMode = false
        cursorHidden = false
        bracketedPaste = false
        applicationCursor = false
        currentAttrs = AnsiColor()
        clearSelection()
        clearSearch()
        updateScreen()
    }

    fun enableAlternateScreen(enable: Boolean) {
        alternateScreen = enable
        if (enable) {
            val temp = cells.map { row -> row.map { cell -> cell.copy() }.toTypedArray() }.toTypedArray()
            for (i in cells.indices) {
                cells[i] = altScreen[i].map { cell -> cell.copy() }.toTypedArray()
            }
            for (i in altScreen.indices) {
                altScreen[i] = temp[i]
            }
        } else {
            val temp = cells.map { row -> row.map { cell -> cell.copy() }.toTypedArray() }.toTypedArray()
            for (i in cells.indices) {
                cells[i] = altScreen[i].map { cell -> cell.copy() }.toTypedArray()
            }
            for (i in altScreen.indices) {
                altScreen[i] = temp[i]
            }
        }
        cursorRow = 0
        cursorCol = 0
        clearSelection()
        updateScreen()
    }

    fun setAttribute(attr: AnsiColor) {
        currentAttrs = attr
    }

    // ------------------------------------------------------------------ Selection

    fun startSelection(row: Int, col: Int) {
        selectionStart = row * cols + col
        selectionEnd = row * cols + col
        isSelecting = true
        updateSelectionState()
    }

    fun updateSelection(row: Int, col: Int) {
        if (!isSelecting) return
        selectionEnd = row * cols + col
        updateSelectionState()
    }

    fun endSelection() {
        isSelecting = false
        updateSelectionState()
    }

    fun clearSelection() {
        selectionStart = -1
        selectionEnd = -1
        isSelecting = false
        _selection.value = null
    }

    private fun updateSelectionState() {
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        _selection.value = Selection(
            startRow = start / cols,
            startCol = start % cols,
            endRow = end / cols,
            endCol = end % cols
        )
    }

    fun getSelectedText(): String {
        if (selectionStart < 0 || selectionEnd < 0 || selectionStart == selectionEnd) return ""
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        val sb = StringBuilder()
        var current = start
        while (current <= end) {
            val row = current / cols
            val col = current % cols
            if (row >= rows) break
            val cell = cells[row][col]
            sb.append(cell.char)
            if (col == cols - 1) sb.append('\n')
            current++
        }
        return sb.toString()
    }

    fun isSelected(row: Int, col: Int): Boolean {
        if (selectionStart < 0 || selectionEnd < 0) return false
        val idx = row * cols + col
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        return idx >= start && idx <= end
    }

    // ------------------------------------------------------------------ Search

    /**
     * Sets the search query and recomputes matches over scrollback + visible
     * screen (case-insensitive). An empty/blank query clears the search.
     */
    fun setSearchQuery(query: String) {
        if (query.isBlank()) {
            clearSearch()
            return
        }
        val matches = computeMatches(query)
        val current = if (matches.isEmpty()) -1 else 0
        _searchState.value = TerminalSearchState(
            query = query,
            active = true,
            matches = matches,
            currentIndex = current
        )
    }

    /** Moves to the next match (wrapping around). */
    fun searchNext() {
        val state = _searchState.value
        if (state.matches.isEmpty()) return
        val next = (state.currentIndex + 1) % state.matches.size
        _searchState.value = state.copy(currentIndex = next)
    }

    /** Moves to the previous match (wrapping around). */
    fun searchPrevious() {
        val state = _searchState.value
        if (state.matches.isEmpty()) return
        val previous = (state.currentIndex - 1 + state.matches.size) % state.matches.size
        _searchState.value = state.copy(currentIndex = previous)
    }

    fun clearSearch() {
        _searchState.value = TerminalSearchState()
    }

    private fun computeMatches(query: String): List<SearchMatch> {
        val result = mutableListOf<SearchMatch>()
        val q = query.lowercase()
        val qLength = q.length
        if (qLength == 0) return result

        val lines = ArrayList<List<TerminalCell>>(
            (if (alternateScreen) 0 else scrollback.size) + rows
        )
        if (!alternateScreen) {
            for (line in scrollback) lines.add(line.cells)
        }
        for (row in cells) lines.add(row.toList())

        val textBuilder = StringBuilder()
        lines.forEachIndexed { lineIndex, line ->
            textBuilder.setLength(0)
            for (cell in line) textBuilder.append(cell.char)
            val text = textBuilder.toString()
            val lowered = text.lowercase()
            var from = 0
            while (from <= lowered.length - qLength) {
                val found = lowered.indexOf(q, from)
                if (found < 0) break
                result.add(SearchMatch(line = lineIndex, startCol = found, endCol = found + qLength))
                from = found + qLength
            }
        }
        return result
    }

    // ------------------------------------------------------------------ Accessors

    fun getVisibleRows(): List<List<TerminalCell>> {
        return cells.map { row ->
            row.map { cell ->
                TerminalCell(
                    char = cell.char,
                    foreground = cell.foreground,
                    background = cell.background,
                    bold = cell.bold,
                    underline = cell.underline,
                    reverse = cell.reverse
                )
            }
        }
    }

    fun getScrollbackLines(): List<ScrollbackLine> = scrollback.toList()
}

private fun Array<TerminalCell>.copyOf(): Array<TerminalCell> {
    return this.map { cell -> cell.copy() }.toTypedArray()
}

private fun TerminalCell.copy(): TerminalCell {
    return TerminalCell(char, foreground, background, bold, underline, reverse)
}

enum class AnsiState {
    NORMAL,
    ESCAPE,
    ESCAPE_SKIP_ONE,
    OSC,
    OSC_ESCAPE,
    STRING,
    STRING_ESCAPE,
    CSI,
    CSI_PARAM,
    CSI_INTERMEDIATE
}

class AnsiParser {
    private var state: AnsiState = AnsiState.NORMAL
    private val params = mutableListOf<Int>()
    private val intermediate = mutableListOf<Char>()

    /** True while parsing a DEC private sequence (after '?'), e.g. ESC[?1049h. */
    private var privateMode = false

    /**
     * Optional callback for Device Status Report (CSI 6 n): invoked with the
     * 1-based cursor row/col so the caller can send back ESC[{row};{col}R.
     * Vim and other apps wait for this response and can hang without it.
     */
    var cursorPositionReporter: ((row: Int, col: Int) -> Unit)? = null

    fun feed(char: Char, model: TerminalModel) {
        when (state) {
            AnsiState.NORMAL -> {
                if (char == '\u001B') {
                    state = AnsiState.ESCAPE
                    privateMode = false
                } else if (char == '\n') {
                    model.cursorRow++
                    if (model.cursorRow > model.scrollRegionBottom) {
                        model.scrollUp()
                        model.cursorRow = model.scrollRegionBottom
                    }
                    model.cursorCol = 0
                } else if (char == '\r') {
                    model.cursorCol = 0
                } else if (char == '\t') {
                    model.cursorCol = ((model.cursorCol / 8) + 1) * 8
                    if (model.cursorCol >= model.cols) {
                        model.cursorCol = 0
                        model.cursorRow++
                        if (model.cursorRow > model.scrollRegionBottom) {
                            model.scrollUp()
                            model.cursorRow = model.scrollRegionBottom
                        }
                    }
                } else if (char == '\b') {
                    // BS (0x08): move the cursor left one position without
                    // erasing. Readline sends this for every Left-arrow press
                    // at the shell prompt — dropping it made the visible
                    // cursor stay at the end of the line.
                    model.cursorCol = (model.cursorCol - 1).coerceAtLeast(0)
                } else if (char.code >= 32) {
                    model.writeChar(char)
                }
            }
            AnsiState.ESCAPE -> {
                when (char) {
                    '[' -> state = AnsiState.CSI
                    // OSC: ESC ] <payload> BEL or ESC \\. Shell prompts set
                    // the window title this way (PS1 `\[\e]0;\u@\h: \w\a\]`);
                    // without this handler the payload leaked onto the screen
                    // as literal text ("0;user@host: ~") and pushed the real
                    // prompt onto the next line.
                    ']' -> state = AnsiState.OSC
                    // DCS (ESC P), SOS (ESC X), PM (ESC ^), APC (ESC _):
                    // terminated by ST (ESC \\). Ignore their payloads.
                    'P', 'X', '^', '_' -> state = AnsiState.STRING
                    // Charset designators / line attributes carry one extra
                    // byte after the intermediate, e.g. ESC ( B or ESC # 8.
                    '(', ')', '*', '+', '#', '%' -> state = AnsiState.ESCAPE_SKIP_ONE
                    // Every other two-character escape sequence is complete
                    // once this final byte is processed — the state MUST
                    // return to NORMAL, otherwise the parser stays stuck in
                    // ESCAPE and the following output is misread as escape
                    // codes (this produced the "gibberish" after nano's
                    // ESC 7 / ESC M sequences).
                    'c' -> { model.reset(); state = AnsiState.NORMAL }
                    'D' -> { model.index(); state = AnsiState.NORMAL }
                    'E' -> { model.nextLine(); state = AnsiState.NORMAL }
                    'H' -> { model.moveCursorTo(0, 0); state = AnsiState.NORMAL }
                    'M' -> { model.reverseIndex(); state = AnsiState.NORMAL }
                    '7' -> { model.saveCursor(); state = AnsiState.NORMAL }
                    '8' -> { model.restoreCursor(); state = AnsiState.NORMAL }
                    '=' -> { model.applicationCursor = true; state = AnsiState.NORMAL } // DECPAM
                    '>' -> { model.applicationCursor = false; state = AnsiState.NORMAL } // DECPNM
                    else -> state = AnsiState.NORMAL
                }
                params.clear()
                intermediate.clear()
                privateMode = false
            }
            AnsiState.ESCAPE_SKIP_ONE -> {
                // Consume the single designator byte, e.g. 'B' of ESC ( B.
                state = AnsiState.NORMAL
                params.clear()
                intermediate.clear()
                privateMode = false
            }
            AnsiState.OSC -> {
                when (char) {
                    '\u0007' -> state = AnsiState.NORMAL // BEL terminator
                    '\u001B' -> state = AnsiState.OSC_ESCAPE
                    else -> Unit // payload ignored
                }
            }
            AnsiState.OSC_ESCAPE -> {
                state = if (char == '\\') AnsiState.NORMAL else AnsiState.OSC
            }
            AnsiState.STRING -> {
                if (char == '\u001B') state = AnsiState.STRING_ESCAPE
            }
            AnsiState.STRING_ESCAPE -> {
                state = if (char == '\\') AnsiState.NORMAL else AnsiState.STRING
            }
            AnsiState.CSI -> {
                when (char) {
                    // The first digit/semicolon of a parameter sequence must be
                    // recorded here — otherwise ESC[2A would lose the "2" and
                    // every parameterized sequence (cursor moves, SGR colors,
                    // erase modes, cursor positioning) would silently use the
                    // default value instead.
                    '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> {
                        params.add(char.code - '0'.code)
                        state = AnsiState.CSI_PARAM
                    }
                    '?', '>', '<', '=', '!' -> { privateMode = true; state = AnsiState.CSI_PARAM }
                    ';' -> {
                        params.add(0)
                        state = AnsiState.CSI_PARAM
                    }
                    'A' -> { model.moveCursorUp(1); state = AnsiState.NORMAL }
                    'B' -> { model.moveCursorDown(1); state = AnsiState.NORMAL }
                    'C' -> { model.moveCursorForward(1); state = AnsiState.NORMAL }
                    'D' -> { model.moveCursorBackward(1); state = AnsiState.NORMAL }
                    'E' -> { model.cursorNextLine(1); state = AnsiState.NORMAL }
                    'F' -> { model.cursorPrevLine(1); state = AnsiState.NORMAL }
                    'G' -> { model.cursorToColumn(1); state = AnsiState.NORMAL }
                    'H' -> { model.moveCursorTo(0, 0); state = AnsiState.NORMAL }
                    'J' -> { model.clearScreenToEnd(); state = AnsiState.NORMAL }
                    'K' -> { model.clearLineToEnd(); state = AnsiState.NORMAL }
                    'L' -> { model.insertLines(1); state = AnsiState.NORMAL }
                    'M' -> { model.deleteLines(1); state = AnsiState.NORMAL }
                    'P' -> { model.deleteChars(1); state = AnsiState.NORMAL }
                    '@' -> { model.insertChars(1); state = AnsiState.NORMAL }
                    'X' -> { model.eraseChars(1); state = AnsiState.NORMAL }
                    'S' -> { model.scrollRegionUp(1); state = AnsiState.NORMAL }
                    'T' -> { model.scrollRegionDown(1); state = AnsiState.NORMAL }
                    'm' -> { state = AnsiState.NORMAL }
                    'f' -> state = AnsiState.NORMAL
                    'd' -> { model.cursorToRow(1); state = AnsiState.NORMAL }
                    'c' -> { state = AnsiState.NORMAL }
                    'n' -> { state = AnsiState.NORMAL }
                    'l', 'h' -> state = AnsiState.NORMAL
                    's' -> { model.saveCursor(); state = AnsiState.NORMAL }
                    'u' -> { model.restoreCursor(); state = AnsiState.NORMAL }
                    else -> state = AnsiState.NORMAL
                }
                intermediate.clear()
            }
            AnsiState.CSI_PARAM -> {
                when (char) {
                    '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> {
                        if (params.isNotEmpty()) {
                            // MutableList.removeLast() maps to java.util.List's
                            // Java-21 method under compileSdk 35 and crashes on
                            // JVM 17 unit tests and older devices — index instead.
                            val last = params.removeAt(params.lastIndex)
                            params.add(last * 10 + (char.code - '0'.code))
                        } else {
                            params.add(char.code - '0'.code)
                        }
                    }
                    ';' -> params.add(0)
                    'A' -> {
                        val n = params.lastOrNull() ?: 1
                        model.moveCursorUp(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'B' -> {
                        val n = params.lastOrNull() ?: 1
                        model.moveCursorDown(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'C' -> {
                        val n = params.lastOrNull() ?: 1
                        model.moveCursorForward(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'D' -> {
                        val n = params.lastOrNull() ?: 1
                        model.moveCursorBackward(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'E' -> {
                        val n = params.lastOrNull() ?: 1
                        model.cursorNextLine(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'F' -> {
                        val n = params.lastOrNull() ?: 1
                        model.cursorPrevLine(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'G' -> {
                        val n = params.lastOrNull() ?: 1
                        model.cursorToColumn(n)
                        state = AnsiState.NORMAL
                    }
                    'H' -> {
                        val row = params.getOrNull(0) ?: 0
                        val col = params.getOrNull(1) ?: 0
                        model.moveCursorTo(row.coerceAtLeast(1) - 1, col.coerceAtLeast(1) - 1)
                        state = AnsiState.NORMAL
                    }
                    'f' -> {
                        val row = params.getOrNull(0) ?: 0
                        val col = params.getOrNull(1) ?: 0
                        model.moveCursorTo(row.coerceAtLeast(1) - 1, col.coerceAtLeast(1) - 1)
                        state = AnsiState.NORMAL
                    }
                    'd' -> {
                        val n = params.lastOrNull() ?: 1
                        model.cursorToRow(n)
                        state = AnsiState.NORMAL
                    }
                    'J' -> {
                        val n = params.lastOrNull() ?: 0
                        when (n) {
                            0 -> model.clearScreenToEnd()
                            1 -> model.clearScreenToStart()
                            2 -> model.clearScreen()
                            3 -> model.clearScrollback()
                        }
                        state = AnsiState.NORMAL
                    }
                    'K' -> {
                        val n = params.lastOrNull() ?: 0
                        when (n) {
                            0 -> model.clearLineToEnd()
                            1 -> model.clearLineToStart()
                            2 -> model.clearLine(model.cursorRow)
                        }
                        state = AnsiState.NORMAL
                    }
                    'L' -> {
                        val n = params.lastOrNull() ?: 1
                        model.insertLines(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'M' -> {
                        val n = params.lastOrNull() ?: 1
                        model.deleteLines(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'P' -> {
                        val n = params.lastOrNull() ?: 1
                        model.deleteChars(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    '@' -> {
                        val n = params.lastOrNull() ?: 1
                        model.insertChars(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'X' -> {
                        val n = params.lastOrNull() ?: 1
                        model.eraseChars(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'S' -> {
                        val n = params.lastOrNull() ?: 1
                        model.scrollRegionUp(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'T' -> {
                        val n = params.lastOrNull() ?: 1
                        model.scrollRegionDown(n.coerceAtLeast(1))
                        state = AnsiState.NORMAL
                    }
                    'm' -> {
                        handleSGR(params, model)
                        state = AnsiState.NORMAL
                    }
                    'r' -> {
                        val top = params.getOrNull(0) ?: 0
                        val bottom = params.getOrNull(1) ?: model.rows - 1
                        model.setScrollRegion(top.coerceAtLeast(1) - 1, bottom.coerceAtLeast(1) - 1)
                        state = AnsiState.NORMAL
                    }
                    'n' -> {
                        // Device Status Report. CSI 6 n = report cursor position;
                        // the caller answers with ESC[{row};{col}R.
                        val n = params.lastOrNull() ?: 0
                        if (n == 6) {
                            cursorPositionReporter?.invoke(model.cursorRow + 1, model.cursorCol + 1)
                        }
                        state = AnsiState.NORMAL
                    }
                    'h', 'l' -> {
                        val enabled = char == 'h'
                        if (privateMode) {
                            for (p in params) {
                                when (p) {
                                    1 -> model.applicationCursor = enabled // DECCKM
                                    6 -> Unit // origin mode: relative/absolute — ignored
                                    7 -> model.wrapMode = enabled // DECAWM auto-wrap
                                    12 -> Unit // cursor blink — ignored
                                    25 -> model.setCursorVisibility(enabled) // DECTCEM
                                    47, 1047, 1049 -> {
                                        // Alternate screen buffer. 1049 also clears it.
                                        model.enableAlternateScreen(enabled)
                                        if (enabled && p == 1049) model.clearScreen()
                                    }
                                    2004 -> model.bracketedPaste = enabled
                                    else -> Unit
                                }
                            }
                        } else {
                            // ANSI modes (no '?'): 4 = insert mode, 7 = auto-wrap
                            if (params.contains(4)) model.insertMode = enabled
                            if (params.contains(7)) model.wrapMode = enabled
                        }
                        state = AnsiState.NORMAL
                    }
                    else -> state = AnsiState.NORMAL
                }
                intermediate.clear()
                // NOTE: privateMode is intentionally NOT reset here — it must
                // survive across parameter digits until the final byte ('h',
                // 'l', etc.). It is reset when the next sequence starts (ESC).
            }
            AnsiState.CSI_INTERMEDIATE -> {
                intermediate.add(char)
                state = AnsiState.CSI
            }
        }
    }

    private fun handleSGR(params: List<Int>, model: TerminalModel) {
        val effectiveParams = if (params.isEmpty()) listOf(0) else params
        var i = 0
        while (i < effectiveParams.size) {
            val p = effectiveParams[i]
            when (p) {
                0 -> model.setAttribute(AnsiColor())
                1 -> model.setAttribute(model.currentAttrs.copy(bold = true))
                4 -> model.setAttribute(model.currentAttrs.copy(underline = true))
                5 -> model.setAttribute(model.currentAttrs.copy(blink = true))
                7 -> model.setAttribute(model.currentAttrs.copy(reverse = true))
                22 -> model.setAttribute(model.currentAttrs.copy(bold = false))
                24 -> model.setAttribute(model.currentAttrs.copy(underline = false))
                25 -> model.setAttribute(model.currentAttrs.copy(blink = false))
                27 -> model.setAttribute(model.currentAttrs.copy(reverse = false))
                // 256-color foreground: 38 5 <n>
                38 -> {
                    if (i + 2 < effectiveParams.size && effectiveParams[i + 1] == 5) {
                        val n = effectiveParams[i + 2]
                        model.setAttribute(model.currentAttrs.copy(foreground = colorFrom256(n)))
                        i += 2
                    } else if (i + 4 < effectiveParams.size && effectiveParams[i + 1] == 2) {
                        val r = effectiveParams[i + 2]
                        val g = effectiveParams[i + 3]
                        val b = effectiveParams[i + 4]
                        model.setAttribute(model.currentAttrs.copy(foreground = Color(r, g, b)))
                        i += 4
                    }
                }
                // 256-color background: 48 5 <n>
                48 -> {
                    if (i + 2 < effectiveParams.size && effectiveParams[i + 1] == 5) {
                        val n = effectiveParams[i + 2]
                        model.setAttribute(model.currentAttrs.copy(background = colorFrom256(n)))
                        i += 2
                    } else if (i + 4 < effectiveParams.size && effectiveParams[i + 1] == 2) {
                        val r = effectiveParams[i + 2]
                        val g = effectiveParams[i + 3]
                        val b = effectiveParams[i + 4]
                        model.setAttribute(model.currentAttrs.copy(background = Color(r, g, b)))
                        i += 4
                    }
                }
                39 -> model.setAttribute(model.currentAttrs.copy(foreground = null))
                49 -> model.setAttribute(model.currentAttrs.copy(background = null))
                30 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF000000)))
                31 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF800000)))
                32 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF008000)))
                33 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF808000)))
                34 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF000080)))
                35 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF800080)))
                36 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF008080)))
                37 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFFC0C0C0)))
                90 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF808080)))
                91 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFFFF0000)))
                92 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF00FF00)))
                93 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFFFFFF00)))
                94 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF0000FF)))
                95 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFFFF00FF)))
                96 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFF00FFFF)))
                97 -> model.setAttribute(model.currentAttrs.copy(foreground = Color(0xFFFFFFFF)))
                40 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF000000)))
                41 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF800000)))
                42 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF008000)))
                43 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF808000)))
                44 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF000080)))
                45 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF800080)))
                46 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF008080)))
                47 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFFC0C0C0)))
                100 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF808080)))
                101 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFFFF0000)))
                102 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF00FF00)))
                103 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFFFFFF00)))
                104 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF0000FF)))
                105 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFFFF00FF)))
                106 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFF00FFFF)))
                107 -> model.setAttribute(model.currentAttrs.copy(background = Color(0xFFFFFFFF)))
                else -> { /* Unknown SGR, ignore */ }
            }
            i++
        }
    }

    private fun colorFrom256(index: Int): Color {
        return when {
            index < 16 -> {
                val basic = intArrayOf(
                    -16777216, -134217728, -16711936, -8388608,
                    -16776961, -8388352, -16711680, -3355444,
                    -8388608, -65536, -256, -65536,
                    -16711936, -65281, -256, -1
                )
                Color(basic[index])
            }
            index < 232 -> {
                // 6x6x6 color cube
                val n = index - 16
                val r = (n / 36) * 40 + 55
                val g = ((n % 36) / 6) * 40 + 55
                val b = (n % 6) * 40 + 55
                Color(r / 255f, g / 255f, b / 255f)
            }
            else -> {
                // Grayscale ramp
                val n = index - 232
                val v = n * 10 + 8
                Color(v / 255f, v / 255f, v / 255f)
            }
        }
    }
}
