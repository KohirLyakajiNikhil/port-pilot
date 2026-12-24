package com.zeropc.portpilot.ssh

/**
 * A compact VT100/xterm-compatible screen buffer: enough of the escape
 * sequence protocol for bash, zsh, tmux, vim, htop, less and friends.
 *
 * It is intentionally dependency-free and not thread-safe; SshManager guards
 * every access with a lock. The Compose canvas renders immutable snapshots.
 */
data class TermCell(
    val ch: String = " ",
    val fg: Int = 0,
    val bg: Int = 0,
    val bold: Boolean = false,
    val underline: Boolean = false,
    val inverse: Boolean = false,
)

data class TerminalFrame(
    val cols: Int,
    val rows: Int,
    val lines: List<List<TermCell>>,
    val cursorRow: Int,
    val cursorCol: Int,
    val cursorVisible: Boolean,
    val title: String,
    val scrollOffset: Int,
    val scrollbackSize: Int,
    val revision: Long,
)

object TerminalPalette {
    val BG = 0xFF0A0F1C.toInt()
    val FG = 0xFFDCE6FF.toInt()
    val CURSOR = 0xFF5EEAD4.toInt()

    val ANSI = intArrayOf(
        0xFF1B2233.toInt(), // black
        0xFFFF6B7A.toInt(), // red
        0xFF5BE49B.toInt(), // green
        0xFFFFD166.toInt(), // yellow
        0xFF6EA8FF.toInt(), // blue
        0xFFC792EA.toInt(), // magenta
        0xFF5AD1E6.toInt(), // cyan
        0xFFD7DEEA.toInt(), // white
        0xFF4B5670.toInt(), // bright black
        0xFFFF8E99.toInt(), // bright red
        0xFF8AF0BC.toInt(), // bright green
        0xFFFFE08A.toInt(), // bright yellow
        0xFF9CC2FF.toInt(), // bright blue
        0xFFDDB4F7.toInt(), // bright magenta
        0xFF8FE4F2.toInt(), // bright cyan
        0xFFFFFFFF.toInt(), // bright white
    )

    fun color256(index: Int): Int {
        if (index < 16) return ANSI[index.coerceAtLeast(0)]
        if (index < 232) {
            val i = index - 16
            val r = i / 36
            val g = (i % 36) / 6
            val b = i % 6
            fun v(x: Int) = if (x == 0) 0 else 55 + x * 40
            return (0xFF shl 24) or (v(r) shl 16) or (v(g) shl 8) or v(b)
        }
        val level = 8 + (index - 232) * 10
        return (0xFF shl 24) or (level shl 16) or (level shl 8) or level
    }

    fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}

class TerminalBuffer(initialCols: Int, initialRows: Int) {
    var cols: Int = initialCols.coerceAtLeast(20)
        private set
    var rows: Int = initialRows.coerceAtLeast(5)
        private set

    private var screen: Array<Array<TermCell>> = blankScreen(cols, rows)
    private val scrollback = ArrayDeque<Array<TermCell>>()
    private val maxScrollback = 800

    var cursorRow: Int = 0
        private set
    var cursorCol: Int = 0
        private set
    private var savedRow = 0
    private var savedCol = 0
    private var wrapPending = false

    var cursorVisible: Boolean = true
        private set
    var title: String = ""
        private set
    var altScreen: Boolean = false
        private set
    private var savedMain: Array<Array<TermCell>>? = null
    private var savedMainRow = 0
    private var savedMainCol = 0

    private var scrollTop = 0
    private var scrollBottom = rows - 1

    var scrollOffset: Int = 0
        private set
    var revision: Long = 0L
        private set

    // Current SGR attributes
    private var curFg = 0
    private var curBg = 0
    private var curBold = false
    private var curUnderline = false
    private var curInverse = false

    // Parser state
    private var state = ST_GROUND
    private val csi = StringBuilder()
    private var csiPrefix = ""
    private val osc = StringBuilder()
    private var oscEsc = false

    /** Called for terminal replies such as cursor position reports (DSR). */
    var onResponse: ((String) -> Unit)? = null

    private fun blankScreen(c: Int, r: Int): Array<Array<TermCell>> =
        Array(r) { Array(c) { TermCell() } }

    private fun blankLine(): Array<TermCell> = Array(cols) { TermCell() }

    private fun resetAttributes() {
        curFg = 0
        curBg = 0
        curBold = false
        curUnderline = false
        curInverse = false
    }

    private fun cell(ch: String, bgOverride: Int? = null): TermCell = TermCell(
        ch = ch,
        fg = curFg,
        bg = bgOverride ?: curBg,
        bold = curBold,
        underline = curUnderline,
        inverse = curInverse,
    )

    private fun touch() {
        revision++
    }

    fun feed(text: CharSequence) {
        for (ch in text) {
            when (state) {
                ST_GROUND -> ground(ch)
                ST_ESC -> esc(ch)
                ST_CSI -> csiChar(ch)
                ST_OSC -> oscChar(ch)
                ST_OSC_ESC -> {
                    if (ch == '\\') finishOsc() else osc.append(ch)
                    state = ST_GROUND
                }
                ST_CHARSET -> state = ST_GROUND
            }
        }
        touch()
    }

    private fun ground(c: Char) {
        when (c) {
            '\u001b' -> {
                state = ST_ESC
                csi.setLength(0)
                csiPrefix = ""
            }
            '\r' -> {
                cursorCol = 0
                wrapPending = false
            }
            '\n', '\u000b', '\u000c' -> {
                wrapPending = false
                lineFeed()
            }
            '\b' -> {
                wrapPending = false
                if (cursorCol > 0) cursorCol--
            }
            '\t' -> {
                wrapPending = false
                cursorCol = minOf(cols - 1, (cursorCol / 8 + 1) * 8)
            }
            '\u0007' -> Unit // bell
            '\u000e', '\u000f' -> Unit // shift out / in
            else -> {
                if (c < ' ') return
                // Skip combining marks and variation selectors (not rendered separately).
                val code = c.code
                if (code in 0x0300..0x036F || code in 0xFE00..0xFE0F || code == 0x200D) return
                putChar(c)
            }
        }
    }

    private fun putChar(c: Char) {
        if (wrapPending) {
            cursorCol = 0
            wrapPending = false
            lineFeed()
        }
        if (cursorRow !in 0 until rows) cursorRow = rows - 1
        if (cursorCol !in 0 until cols) cursorCol = cols - 1
        screen[cursorRow][cursorCol] = cell(c.toString())
        if (cursorCol >= cols - 1) {
            cursorCol = cols - 1
            wrapPending = true
        } else {
            cursorCol++
        }
    }

    private fun lineFeed() {
        if (cursorRow == scrollBottom) {
            scrollUp(1)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        if (cursorRow == scrollTop) {
            scrollDown(1)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun scrollUp(n: Int) {
        val count = n.coerceIn(1, scrollBottom - scrollTop + 1)
        repeat(count) {
            val top = scrollTop
            if (top == 0 && scrollBottom == rows - 1 && !altScreen) {
                scrollback.addLast(screen[0].copyOf())
                while (scrollback.size > maxScrollback) scrollback.removeFirst()
                if (scrollOffset > 0) scrollOffset = minOf(scrollOffset + 1, scrollback.size)
            }
            for (r in scrollTop until scrollBottom) {
                screen[r] = screen[r + 1]
            }
            screen[scrollBottom] = blankLine()
        }
    }

    private fun scrollDown(n: Int) {
        val count = n.coerceIn(1, scrollBottom - scrollTop + 1)
        repeat(count) {
            for (r in scrollBottom downTo scrollTop + 1) {
                screen[r] = screen[r - 1]
            }
            screen[scrollTop] = blankLine()
        }
    }

    private fun insertLines(n: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val count = n.coerceAtLeast(1)
        for (r in scrollBottom downTo cursorRow + count) {
            screen[r] = screen[r - count]
        }
        for (r in cursorRow until minOf(cursorRow + count, scrollBottom + 1)) {
            screen[r] = blankLine()
        }
    }

    private fun deleteLines(n: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val count = n.coerceAtLeast(1)
        for (r in cursorRow..scrollBottom) {
            screen[r] = if (r + count <= scrollBottom) screen[r + count] else blankLine()
        }
    }

    private fun eraseLine(mode: Int) {
        if (cursorRow !in 0 until rows) return
        when (mode) {
            0 -> for (c in cursorCol until cols) screen[cursorRow][c] = TermCell()
            1 -> for (c in 0..minOf(cursorCol, cols - 1)) screen[cursorRow][c] = TermCell()
            else -> for (c in 0 until cols) screen[cursorRow][c] = TermCell()
        }
    }

    private fun eraseDisplay(mode: Int) {
        when (mode) {
            0 -> {
                eraseLine(0)
                for (r in cursorRow + 1 until rows) screen[r] = blankLine()
            }
            1 -> {
                for (r in 0 until cursorRow) screen[r] = blankLine()
                eraseLine(1)
            }
            else -> {
                for (r in 0 until rows) screen[r] = blankLine()
            }
        }
    }

    private fun eraseChars(n: Int) {
        if (cursorRow !in 0 until rows) return
        for (c in cursorCol until minOf(cursorCol + n, cols)) {
            screen[cursorRow][c] = TermCell()
        }
    }

    private fun insertChars(n: Int) {
        if (cursorRow !in 0 until rows) return
        val count = n.coerceAtLeast(1)
        for (c in cols - 1 downTo cursorCol + count) {
            screen[cursorRow][c] = screen[cursorRow][c - count]
        }
        for (c in cursorCol until minOf(cursorCol + count, cols)) {
            screen[cursorRow][c] = TermCell()
        }
    }

    private fun deleteChars(n: Int) {
        if (cursorRow !in 0 until rows) return
        val count = n.coerceAtLeast(1)
        for (c in cursorCol until cols) {
            screen[cursorRow][c] = if (c + count < cols) screen[cursorRow][c + count] else TermCell()
        }
    }

    private fun esc(c: Char) {
        state = ST_GROUND
        when (c) {
            '[' -> {
                state = ST_CSI
                csi.setLength(0)
                csiPrefix = ""
            }
            ']' -> {
                state = ST_OSC
                osc.setLength(0)
                oscEsc = false
            }
            '(', ')', '*', '+', '#', '%' -> state = ST_CHARSET
            '7' -> {
                savedRow = cursorRow
                savedCol = cursorCol
            }
            '8' -> {
                cursorRow = savedRow.coerceIn(0, rows - 1)
                cursorCol = savedCol.coerceIn(0, cols - 1)
                wrapPending = false
            }
            'M' -> reverseIndex()
            'D' -> lineFeed()
            'E' -> {
                cursorCol = 0
                lineFeed()
            }
            'c' -> reset()
            '=', '>', '\\' -> Unit
        }
    }

    private fun csiChar(c: Char) {
        if (c in '@'..'~') {
            state = ST_GROUND
            handleCsi(c)
        } else {
            if (c == '?' || c == '>' || c == '<' || c == '=' || c == '!') {
                if (csi.isEmpty()) csiPrefix += c else csi.append(c)
            } else {
                csi.append(c)
            }
            if (csi.length > 256) {
                state = ST_GROUND
                csi.setLength(0)
            }
        }
    }

    private fun parseParams(raw: String): List<Int> {
        if (raw.isEmpty()) return emptyList()
        return raw.split(';').map { part ->
            part.substringBefore(':').toIntOrNull() ?: 0
        }
    }

    private fun handleCsi(final: Char) {
        val params = parseParams(csi.toString())
        val p0 = params.getOrNull(0) ?: 0
        val count = if (p0 > 0) p0 else 1

        when (final) {
            'A' -> {
                cursorRow = (cursorRow - count).coerceAtLeast(scrollTop)
                wrapPending = false
            }
            'B' -> {
                cursorRow = (cursorRow + count).coerceAtMost(scrollBottom)
                wrapPending = false
            }
            'C' -> {
                cursorCol = (cursorCol + count).coerceAtMost(cols - 1)
                wrapPending = false
            }
            'D' -> {
                cursorCol = (cursorCol - count).coerceAtLeast(0)
                wrapPending = false
            }
            'E' -> {
                cursorRow = (cursorRow + count).coerceAtMost(rows - 1)
                cursorCol = 0
                wrapPending = false
            }
            'F' -> {
                cursorRow = (cursorRow - count).coerceAtLeast(0)
                cursorCol = 0
                wrapPending = false
            }
            'G', '`' -> {
                cursorCol = (count - 1).coerceIn(0, cols - 1)
                wrapPending = false
            }
            'd' -> {
                cursorRow = (count - 1).coerceIn(0, rows - 1)
                wrapPending = false
            }
            'H', 'f' -> {
                val r = (params.getOrNull(0)?.takeIf { it > 0 } ?: 1) - 1
                val c = (params.getOrNull(1)?.takeIf { it > 0 } ?: 1) - 1
                cursorRow = r.coerceIn(0, rows - 1)
                cursorCol = c.coerceIn(0, cols - 1)
                wrapPending = false
            }
            'J' -> eraseDisplay(p0)
            'K' -> eraseLine(p0)
            'L' -> insertLines(count)
            'M' -> deleteLines(count)
            'P' -> deleteChars(count)
            '@' -> insertChars(count)
            'X' -> eraseChars(count)
            'S' -> scrollUp(count)
            'T' -> scrollDown(count)
            'b' -> {
                // REP: repeat the previous character
                if (cursorRow in 0 until rows && cursorCol > 0) {
                    val prev = screen[cursorRow][(cursorCol - 1).coerceAtLeast(0)].ch
                    repeat(count.coerceAtMost(cols)) { putChar(prev.firstOrNull() ?: ' ') }
                }
            }
            'Z' -> {
                var c = cursorCol
                val step = count
                repeat(step) {
                    if (c > 0) {
                        c--
                        while (c > 0 && c % 8 != 0) c--
                    }
                }
                cursorCol = c.coerceIn(0, cols - 1)
                wrapPending = false
            }
            'm' -> applySgr(params)
            'h' -> setModes(params, true)
            'l' -> setModes(params, false)
            'r' -> {
                val top = (params.getOrNull(0)?.takeIf { it > 0 } ?: 1) - 1
                val bottom = (params.getOrNull(1)?.takeIf { it > 0 } ?: rows) - 1
                if (top in 0 until rows && bottom in 0 until rows && top < bottom) {
                    scrollTop = top
                    scrollBottom = bottom
                    cursorRow = 0
                    cursorCol = 0
                    wrapPending = false
                }
            }
            's' -> {
                savedRow = cursorRow
                savedCol = cursorCol
            }
            'u' -> {
                cursorRow = savedRow.coerceIn(0, rows - 1)
                cursorCol = savedCol.coerceIn(0, cols - 1)
                wrapPending = false
            }
            'n' -> {
                when (p0) {
                    5 -> onResponse?.invoke("\u001b[0n")
                    6 -> onResponse?.invoke("\u001b[${cursorRow + 1};${cursorCol + 1}R")
                }
            }
            'c' -> if (csiPrefix != ">") onResponse?.invoke("\u001b[?1;2c")
            't' -> Unit // window manipulation ignored
        }
    }

    private fun setModes(params: List<Int>, enable: Boolean) {
        val private = csiPrefix == "?"
        if (!private) return
        params.forEach { mode ->
            when (mode) {
                25 -> cursorVisible = enable
                1049, 1047, 47 -> {
                    if (enable && !altScreen) enterAltScreen()
                    else if (!enable && altScreen) exitAltScreen()
                }
            }
        }
    }

    private fun enterAltScreen() {
        savedMain = Array(rows) { screen[it].copyOf() }
        savedMainRow = cursorRow
        savedMainCol = cursorCol
        altScreen = true
        screen = blankScreen(cols, rows)
        cursorRow = 0
        cursorCol = 0
        scrollTop = 0
        scrollBottom = rows - 1
        wrapPending = false
        scrollOffset = 0
    }

    private fun exitAltScreen() {
        val saved = savedMain
        if (saved != null && saved.size == rows) {
            screen = Array(rows) { saved[it].copyOf() }
            cursorRow = savedMainRow.coerceIn(0, rows - 1)
            cursorCol = savedMainCol.coerceIn(0, cols - 1)
        } else {
            screen = blankScreen(cols, rows)
            cursorRow = 0
            cursorCol = 0
        }
        altScreen = false
        savedMain = null
        scrollTop = 0
        scrollBottom = rows - 1
        wrapPending = false
        scrollOffset = 0
    }

    private fun applySgr(paramsIn: List<Int>) {
        val params = if (paramsIn.isEmpty()) listOf(0) else paramsIn
        var i = 0
        while (i < params.size) {
            val p = params[i]
            when {
                p == 0 -> resetAttributes()
                p == 1 -> curBold = true
                p == 2 -> Unit // faint
                p == 3 -> Unit // italic (not rendered separately)
                p == 4 -> curUnderline = true
                p == 7 -> curInverse = true
                p == 21 -> curBold = true
                p == 22 -> curBold = false
                p == 24 -> curUnderline = false
                p == 27 -> curInverse = false
                p in 30..37 -> curFg = TerminalPalette.ANSI[p - 30]
                p == 38 -> {
                    val next = params.getOrNull(i + 1)
                    if (next == 5) {
                        val idx = params.getOrNull(i + 2)
                        if (idx != null) {
                            curFg = TerminalPalette.color256(idx)
                            i += 2
                        }
                    } else if (next == 2) {
                        val r = params.getOrNull(i + 2)
                        val g = params.getOrNull(i + 3)
                        val b = params.getOrNull(i + 4)
                        if (r != null && g != null && b != null) {
                            curFg = TerminalPalette.rgb(r, g, b)
                            i += 4
                        }
                    }
                }
                p == 39 -> curFg = 0
                p in 40..47 -> curBg = TerminalPalette.ANSI[p - 40]
                p == 48 -> {
                    val next = params.getOrNull(i + 1)
                    if (next == 5) {
                        val idx = params.getOrNull(i + 2)
                        if (idx != null) {
                            curBg = TerminalPalette.color256(idx)
                            i += 2
                        }
                    } else if (next == 2) {
                        val r = params.getOrNull(i + 2)
                        val g = params.getOrNull(i + 3)
                        val b = params.getOrNull(i + 4)
                        if (r != null && g != null && b != null) {
                            curBg = TerminalPalette.rgb(r, g, b)
                            i += 4
                        }
                    }
                }
                p == 49 -> curBg = 0
                p in 90..97 -> curFg = TerminalPalette.ANSI[8 + (p - 90)]
                p in 100..107 -> curBg = TerminalPalette.ANSI[8 + (p - 100)]
            }
            i++
        }
    }

    private fun oscChar(c: Char) {
        if (oscEsc) {
            if (c == '\\') {
                finishOsc()
                state = ST_GROUND
            } else {
                osc.append('\u001b').append(c)
                oscEsc = false
            }
            return
        }
        when (c) {
            '\u0007' -> {
                finishOsc()
                state = ST_GROUND
            }
            '\u001b' -> oscEsc = true
            else -> {
                if (osc.length < 512) osc.append(c)
            }
        }
    }

    private fun finishOsc() {
        val text = osc.toString()
        if (text.startsWith("0;") || text.startsWith("2;")) {
            title = text.substringAfter(';').take(120)
        }
    }

    private fun reset() {
        screen = blankScreen(cols, rows)
        scrollback.clear()
        cursorRow = 0
        cursorCol = 0
        savedRow = 0
        savedCol = 0
        wrapPending = false
        cursorVisible = true
        title = ""
        altScreen = false
        savedMain = null
        scrollTop = 0
        scrollBottom = rows - 1
        scrollOffset = 0
        resetAttributes()
    }

    fun resize(newCols: Int, newRows: Int) {
        val c = newCols.coerceAtLeast(20)
        val r = newRows.coerceAtLeast(5)
        if (c == cols && r == rows) return
        if (altScreen) {
            val next = blankScreen(c, r)
            for (row in 0 until minOf(rows, r)) {
                for (col in 0 until minOf(cols, c)) next[row][col] = screen[row][col]
            }
            screen = next
            cursorRow = cursorRow.coerceIn(0, r - 1)
            cursorCol = cursorCol.coerceIn(0, c - 1)
        } else {
            val next = blankScreen(c, r)
            val keep = minOf(rows, r)
            // When height shrinks, keep the rows around the cursor visible.
            val start = if (r < rows) (cursorRow - r + 1).coerceIn(0, rows - r) else 0
            for (row in 0 until keep) {
                val src = start + row
                if (src !in 0 until rows) continue
                for (col in 0 until minOf(cols, c)) next[row][col] = screen[src][col]
            }
            screen = next
            cursorRow = (cursorRow - start).coerceIn(0, r - 1)
            cursorCol = cursorCol.coerceIn(0, c - 1)
        }
        cols = c
        rows = r
        scrollTop = 0
        scrollBottom = r - 1
        wrapPending = false
        scrollOffset = scrollOffset.coerceIn(0, scrollback.size)
        touch()
    }

    fun scrollBy(delta: Int) {
        if (delta == 0) return
        val next = (scrollOffset + delta).coerceIn(0, scrollback.size)
        if (next != scrollOffset) {
            scrollOffset = next
            touch()
        }
    }

    fun scrollToBottom() {
        if (scrollOffset != 0) {
            scrollOffset = 0
            touch()
        }
    }

    fun snapshot(): TerminalFrame {
        val offset = scrollOffset.coerceIn(0, scrollback.size)
        val historySize = scrollback.size
        val first = historySize - offset
        val lines = ArrayList<List<TermCell>>(rows)
        for (r in 0 until rows) {
            val logical = first + r
            lines.add(
                if (logical < historySize) scrollback[logical].toList()
                else screen[(logical - historySize).coerceIn(0, rows - 1)].toList()
            )
        }
        return TerminalFrame(
            cols = cols,
            rows = rows,
            lines = lines,
            cursorRow = cursorRow,
            cursorCol = cursorCol,
            cursorVisible = cursorVisible && offset == 0,
            title = title,
            scrollOffset = offset,
            scrollbackSize = historySize,
            revision = revision,
        )
    }

    fun allText(): String {
        val out = ArrayList<String>(scrollback.size + rows)
        scrollback.forEach { line -> out.add(line.joinToString("") { it.ch }.trimEnd()) }
        screen.forEach { line -> out.add(line.joinToString("") { it.ch }.trimEnd()) }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.size - 1)
        return out.joinToString("\n")
    }

    private companion object {
        const val ST_GROUND = 0
        const val ST_ESC = 1
        const val ST_CSI = 2
        const val ST_OSC = 3
        const val ST_OSC_ESC = 4
        const val ST_CHARSET = 5
    }
}
