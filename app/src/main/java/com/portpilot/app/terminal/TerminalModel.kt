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

    // Search
    var searchQueryText: String = ""
    var searchMatches: MutableList<Int> = mutableListOf()  // linear indices
    var searchCurrentIndex: Int = -1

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
     * Existing rows are kept anchored to the bottom so the prompt stays visible
     * when the keyboard opens or closes; columns are left-aligned and truncated
     * or padded as needed (the remote shell redraws the prompt on SIGWINCH).
     */
    fun resize(newRows: Int, newCols: Int) {
        val r = newRows.coerceIn(1, 300)
        val c = newCols.coerceIn(1, 400)
        if (r == rows && c == cols) return
        val resized = Array(r) { Array(c) { TerminalCell() } }
        val rowOffset = r - rows
        for (oldRow in 0 until rows) {
            val targetRow = oldRow + rowOffset
            if (targetRow !in 0 until r) continue
            val src = cells[oldRow]
            for (oldCol in 0 until minOf(cols, c)) {
                resized[targetRow][oldCol] = src[oldCol].copy()
            }
        }
        cells = resized
        altScreen = Array(r) { Array(c) { TerminalCell() } }
        rows = r
        cols = c
        cursorRow = (cursorRow + rowOffset).coerceIn(0, r - 1)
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
        if (cursorCol >= cols) return
        val endCol = (cursorCol + count).coerceAtMost(cols)
        val row = cells[cursorRow]
        for (i in cursorCol until endCol) {
            if (i + count < cols) {
                row[i] = row[i + count].copy()
            } else {
                row[i].clear()
            }
        }
        updateScreen()
    }

    fun setCursorVisibility(visible: Boolean) {
        cursorHidden = !visible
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

    fun setSearchQuery(query: String) {
        searchQueryText = query
        searchMatches.clear()
        searchCurrentIndex = -1
        if (query.isNotBlank()) {
            val q = query.lowercase()
            for (r in cells.indices) {
                for (c in cells[r].indices) {
                    val cell = cells[r][c]
                    if (cell.char.toString().lowercase().contains(q)) {
                        searchMatches.add(r * cols + c)
                    }
                }
            }
            if (searchMatches.isNotEmpty()) {
                searchCurrentIndex = 0
            }
        }
    }

    fun searchNext() {
        if (searchMatches.isEmpty()) return
        searchCurrentIndex = (searchCurrentIndex + 1) % searchMatches.size
    }

    fun searchPrevious() {
        if (searchMatches.isEmpty()) return
        searchCurrentIndex = (searchCurrentIndex - 1 + searchMatches.size) % searchMatches.size
    }

    fun getSearchMatchAt(index: Int): Int? {
        return searchMatches.getOrNull(index)
    }

    fun clearSearch() {
        searchQueryText = ""
        searchMatches.clear()
        searchCurrentIndex = -1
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
    CSI,
    CSI_PARAM,
    CSI_INTERMEDIATE
}

class AnsiParser {
    private var state: AnsiState = AnsiState.NORMAL
    private val params = mutableListOf<Int>()
    private val intermediate = mutableListOf<Char>()

    fun feed(char: Char, model: TerminalModel) {
        when (state) {
            AnsiState.NORMAL -> {
                if (char == '\u001B') {
                    state = AnsiState.ESCAPE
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
                } else if (char.code >= 32) {
                    model.writeChar(char)
                }
            }
            AnsiState.ESCAPE -> {
                when (char) {
                    '[' -> state = AnsiState.CSI
                    'c' -> model.clearScreen()
                    'H' -> model.moveCursorTo(0, 0)
                    'M' -> model.clearLine(model.cursorRow)
                    'L' -> {
                        for (i in model.scrollRegionBottom downTo model.cursorRow + 1) {
                            model.cells[i] = model.cells[i - 1].copyOf()
                        }
                        model.clearLine(model.cursorRow)
                        model.updateScreen()
                    }
                    else -> state = AnsiState.NORMAL
                }
                params.clear()
                intermediate.clear()
            }
            AnsiState.CSI -> {
                when (char) {
                    '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> state = AnsiState.CSI_PARAM
                    '?' -> state = AnsiState.CSI_PARAM
                    ';' -> state = AnsiState.CSI_PARAM
                    'A' -> { model.moveCursorUp(1); state = AnsiState.NORMAL }
                    'B' -> { model.moveCursorDown(1); state = AnsiState.NORMAL }
                    'C' -> { model.moveCursorForward(1); state = AnsiState.NORMAL }
                    'D' -> { model.moveCursorBackward(1); state = AnsiState.NORMAL }
                    'H' -> { model.moveCursorTo(0, 0); state = AnsiState.NORMAL }
                    'J' -> { model.clearScreen(); state = AnsiState.NORMAL }
                    'K' -> { model.clearLine(model.cursorRow); state = AnsiState.NORMAL }
                    'm' -> { state = AnsiState.NORMAL }
                    'f' -> state = AnsiState.NORMAL
                    'c' -> { state = AnsiState.NORMAL }
                    'n' -> { state = AnsiState.NORMAL }
                    'l', 'h' -> state = AnsiState.NORMAL
                    's' -> { state = AnsiState.NORMAL }
                    'u' -> { state = AnsiState.NORMAL }
                    else -> state = AnsiState.NORMAL
                }
                intermediate.clear()
            }
            AnsiState.CSI_PARAM -> {
                when (char) {
                    '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> {
                        if (params.isNotEmpty()) {
                            val last = params.removeLast()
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
                    'J' -> {
                        val n = params.lastOrNull() ?: 0
                        when (n) {
                            0 -> model.clearScreen()
                            1 -> model.clearScreen()
                            2 -> model.clearScreen()
                        }
                        state = AnsiState.NORMAL
                    }
                    'K' -> {
                        val n = params.lastOrNull() ?: 0
                        when (n) {
                            0 -> model.clearLine(model.cursorRow)
                            1 -> model.clearLine(model.cursorRow)
                            2 -> model.clearLine(model.cursorRow)
                        }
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
                    'h', 'l' -> {
                        if (params.contains(25)) {
                            model.setCursorVisibility(char == 'h')
                        }
                        state = AnsiState.NORMAL
                    }
                    else -> state = AnsiState.NORMAL
                }
                intermediate.clear()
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
