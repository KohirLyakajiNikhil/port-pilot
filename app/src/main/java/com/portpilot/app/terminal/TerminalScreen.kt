package com.portpilot.app.terminal

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.util.PortPilotLog
import kotlinx.coroutines.flow.collect

const val TERMINAL_ROWS = 24
const val TERMINAL_COLS = 80

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val model = viewModel.terminalModel
    val shellStarted by viewModel.terminalShellStarted.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    fun fontSizeFor(setting: String): Float = when (setting) {
        "Small" -> 12f
        "Large" -> 18f
        else -> 14f
    }

    var inputText by remember { mutableStateOf("") }
    var fontSize by remember { mutableStateOf(fontSizeFor(settings.terminalFontSize)) }
    var showToolbar by remember { mutableStateOf(true) }
    var isSplitScreen by remember { mutableStateOf(false) }
    var gridLabel by remember { mutableStateOf("${model.cols}×${model.rows}") }
    val splitModel = remember { TerminalModel(rows = TERMINAL_ROWS, cols = TERMINAL_COLS) }

    LaunchedEffect(settings.terminalFontSize) {
        fontSize = fontSizeFor(settings.terminalFontSize)
    }

    // The shell is owned by the ViewModel, so returning to the Terminal tab
    // re-attaches to the existing session instead of restarting it and losing
    // output produced while the tab was in the background.
    LaunchedEffect(connection?.id, isConnected) {
        if (isConnected && connection != null) {
            viewModel.ensureTerminalShell(connection.id)
        }
    }

    fun sendInput(text: String) {
        if (!isConnected || connection == null) return
        PortPilotLog.d("TerminalUI", "TX: ${text.replace("\n", "\\n").take(120)}")
        viewModel.sendShellInput(connection.id, text)
        // The remote PTY echoes typed input, so do not mirror it locally.
        inputText = ""
    }

    fun submitInput() {
        if (inputText.isNotEmpty()) {
            sendInput(inputText + "\r")
        }
    }

    fun sendKey(key: Key) {
        if (!isConnected || connection == null) return
        when (key) {
            Key.Enter -> sendInput("\r")
            Key.Tab -> sendInput("\t")
            Key.Escape -> sendInput("\u001B")
            Key.Backspace -> sendInput("\u007F")
            Key.Delete -> sendInput("\u001B[3~")
            Key.DirectionUp -> sendInput("\u001B[A")
            Key.DirectionDown -> sendInput("\u001B[B")
            Key.DirectionRight -> sendInput("\u001B[C")
            Key.DirectionLeft -> sendInput("\u001B[D")
            Key.Home -> sendInput("\u001B[H")
            Key.MoveEnd -> sendInput("\u001B[F")
            else -> Unit
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (connection != null) "${connection.username}@${connection.host}:${connection.port}" else "Terminal",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Spacer(modifier = Modifier.weight(1f))
            if (shellStarted) {
                Icon(
                    painter = painterResource(R.drawable.ic_link),
                    contentDescription = "Shell connected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_link_off),
                    contentDescription = "Shell not connected",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = {
                    val text = model.getTranscriptText()
                    if (text.isNotEmpty()) {
                        clipboard.setText(AnnotatedString(text))
                        Toast.makeText(context, "Terminal copied", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_content_copy),
                    contentDescription = "Copy terminal",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    model.clearAll()
                    model.updateScreen()
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete_sweep),
                    contentDescription = "Clear terminal",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    // Paste clipboard content directly to the SSH shell.
                    // If the remote app enabled bracketed paste (CSI ?2004h),
                    // wrap the text in ESC[200~ ... ESC[201~ so it is delivered
                    // as a paste rather than a stream of keystrokes.
                    if (isConnected && connection != null) {
                        val clip = clipboard.getText()
                        if (clip != null) {
                            val text = clip.text
                            if (model.bracketedPaste) {
                                sendInput("\u001B[200~$text\u001B[201~")
                            } else {
                                sendInput(text)
                            }
                        }
                    }
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_content_paste),
                    contentDescription = "Paste",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        HorizontalDivider()

        // The terminal viewport is measured so the terminal grid and the remote
        // PTY match the actual area on the phone (including while the keyboard
        // is open), instead of forcing every line to wrap at 80 columns.
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF000000))
        ) {
            val paneWidthDp = if (isSplitScreen) maxWidth.value / 2f else maxWidth.value
            val viewportHeightDp = maxHeight.value
            val charWidthDp = (fontSize * 0.62f).coerceAtLeast(1f)
            val lineHeightDp = (fontSize * 1.25f).coerceAtLeast(1f)
            val desiredCols = ((paneWidthDp - 8f) / charWidthDp).toInt().coerceIn(20, 200)
            val desiredRows = ((viewportHeightDp - 8f) / lineHeightDp).toInt().coerceIn(6, 80)

            LaunchedEffect(desiredCols, desiredRows) {
                if (model.cols != desiredCols || model.rows != desiredRows) {
                    viewModel.resizeTerminal(desiredCols, desiredRows)
                    gridLabel = "${model.cols}×${model.rows}"
                }
            }

            if (isSplitScreen) {
                Row(modifier = Modifier.fillMaxSize()) {
                    TerminalDisplay(
                        model = model,
                        fontSize = fontSize,
                        showCursor = shellStarted,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    TerminalDisplay(
                        model = splitModel,
                        fontSize = fontSize,
                        showCursor = false,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            } else {
                TerminalDisplay(
                    model = model,
                    fontSize = fontSize,
                    showCursor = shellStarted,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (showToolbar) {
            ShortcutToolbar(
                onKey = { key -> sendKey(key) },
                onCtrlC = { sendInput("\u0003") },
                onCtrlD = { sendInput("\u0004") },
                onCtrlL = { sendInput("\u000C") },
                onCtrlZ = { sendInput("\u001A") }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .background(MaterialTheme.colorScheme.surface),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = ">",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp
                ),
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = { submitInput() },
                    onDone = { submitInput() },
                    onGo = { submitInput() }
                ),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                            submitInput()
                            true
                        } else {
                            false
                        }
                    },
                enabled = shellStarted,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF1E293B),
                    unfocusedContainerColor = Color(0xFF0F172A),
                    focusedTextColor = Color(0xFFFFFFFF),
                    unfocusedTextColor = Color(0xFFFFFFFF),
                    disabledContainerColor = Color(0xFF0F172A),
                    disabledTextColor = Color(0xFF64748B)
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = { submitInput() },
                enabled = shellStarted && inputText.isNotEmpty(),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_send),
                    contentDescription = "Send",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (shellStarted) "● ${settings.defaultTerminalType}" else "● Not connected",
                style = MaterialTheme.typography.labelSmall,
                color = if (shellStarted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                maxLines = 1
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "$gridLabel  •  ${fontSize.toInt()}pt",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            TextButton(
                onClick = { fontSize = (fontSize - 1).coerceIn(10f, 24f) },
                contentPadding = PaddingValues(horizontal = 5.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("A−", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(
                onClick = { fontSize = (fontSize + 1).coerceIn(10f, 24f) },
                contentPadding = PaddingValues(horizontal = 5.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("A+", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(
                onClick = { showToolbar = !showToolbar },
                contentPadding = PaddingValues(horizontal = 5.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text(if (showToolbar) "Hide keys" else "Keys", style = MaterialTheme.typography.labelSmall)
            }
            IconButton(
                onClick = { isSplitScreen = !isSplitScreen },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = "Split screen",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TerminalDisplay(
    model: TerminalModel,
    fontSize: Float,
    showCursor: Boolean,
    modifier: Modifier = Modifier
) {
    val snapshot by model.display.collectAsState()
    val listState = rememberLazyListState()
    var followOutput by remember { mutableStateOf(true) }

    // While the user is reading history, do not yank the view back to the
    // prompt on new output. Follow the tail again once they scroll to the end.
    // Full-screen apps (nano/vim/htop) use the alternate screen buffer, which
    // is a fixed viewport: never auto-scroll or follow it there.
    LaunchedEffect(listState, snapshot.alternateScreen) {
        if (snapshot.alternateScreen) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                followOutput = last == null || last.index >= info.totalItemsCount - 1
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().background(Color(0xFF000000))
    ) {
        val viewportHeight = maxHeight.value.toInt()
        // Approximate number of rows that fit in the terminal viewport so we
        // can anchor the cursor at the bottom when following output.
        val approxLineHeightDp = (fontSize * 1.25f).coerceAtLeast(1f)
        val visibleRows =
            ((viewportHeight - 8f) / approxLineHeightDp).toInt().coerceAtLeast(1)

        // Keep the cursor at the bottom of the viewport when following output.
        // Re-runs whenever the viewport size changes (keyboard open/close,
        // rotation, font size) so the terminal re-fills the screen instead of
        // leaving empty space at the top. Skipped entirely while a full-screen
        // app is active — its screen must stay fixed at the top.
        LaunchedEffect(
            viewportHeight,
            snapshot.lines.size,
            snapshot.cursorLine,
            followOutput,
            visibleRows,
            snapshot.alternateScreen
        ) {
            if (snapshot.alternateScreen) {
                // Fixed viewport: always show the top of the alternate screen.
                if (listState.firstVisibleItemIndex != 0) {
                    listState.scrollToItem(0)
                }
                return@LaunchedEffect
            }
            if (followOutput && snapshot.lines.isNotEmpty()) {
                val target =
                    (snapshot.cursorLine - visibleRows + 1).coerceIn(0, snapshot.lines.lastIndex)
                if (listState.firstVisibleItemIndex != target) {
                    listState.scrollToItem(target)
                }
            }
        }

        SelectionContainer {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(4.dp)
            ) {
                itemsIndexed(
                    items = snapshot.lines,
                    key = { index, row -> "$index|${row.hashCode()}" }
                ) { index, row ->
                    val isCursorRow = showCursor && !snapshot.cursorHidden && index == snapshot.cursorLine
                    TerminalRow(
                        cells = row,
                        fontSize = fontSize,
                        cursorCol = if (isCursorRow) snapshot.cursorCol else null
                    )
                }
            }
        }

        if (!followOutput && snapshot.lines.size > 8 && !snapshot.alternateScreen) {
            SmallFloatingActionButton(
                onClick = { followOutput = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_downward),
                    contentDescription = "Jump to latest output"
                )
            }
        }
    }
}

private val DefaultTerminalFg = Color(0xFFE2E8F0)
private val DefaultTerminalBg = Color(0xFF000000)

// The parser keeps the classic dim ANSI 30-37 palette (asserted by tests),
// which is nearly illegible on a black phone screen (dark blue, dark green,
// pure black, ...). Remap those exact colors to brighter equivalents at render
// time only, leaving 256-color / truecolor output untouched.
private val DimAnsiToReadable = mapOf(
    0xFF000000.toInt() to Color(0xFF94A3B8),
    0xFF800000.toInt() to Color(0xFFF87171),
    0xFF008000.toInt() to Color(0xFF4ADE80),
    0xFF808000.toInt() to Color(0xFFFACC15),
    0xFF000080.toInt() to Color(0xFF60A5FA),
    0xFF800080.toInt() to Color(0xFFC084FC),
    0xFF008080.toInt() to Color(0xFF2DD4BF),
    0xFFC0C0C0.toInt() to Color(0xFFE2E8F0)
)

private fun readableForeground(color: Color?): Color? {
    if (color == null) return null
    return DimAnsiToReadable[color.toArgb()] ?: color
}

@Composable
private fun TerminalRow(
    cells: List<TerminalCell>,
    fontSize: Float,
    cursorCol: Int?
) {
    val annotated = buildAnnotatedString {
        var i = 0
        while (i < cells.size) {
            val cell = cells[i]

            var end = i + 1
            while (end < cells.size) {
                val next = cells[end]
                if (next.foreground == cell.foreground &&
                    next.background == cell.background &&
                    next.bold == cell.bold &&
                    next.underline == cell.underline &&
                    next.reverse == cell.reverse) {
                    end++
                } else {
                    break
                }
            }

            val fgColor = readableForeground(cell.foreground) ?: DefaultTerminalFg
            val bgColor = cell.background ?: DefaultTerminalBg
            val displayColor = if (cell.reverse) bgColor else fgColor
            val displayBg = if (cell.reverse) fgColor else cell.background

            val text = cells.subList(i, end).joinToString("") { it.char.toString() }
            pushStyle(
                SpanStyle(
                    color = displayColor,
                    background = displayBg ?: Color.Transparent,
                    fontWeight = if (cell.bold) FontWeight.Bold else FontWeight.Normal,
                    textDecoration = if (cell.underline) TextDecoration.Underline else null
                )
            )
            append(text)
            pop()
            i = end
        }

        // Draw the cursor as an inverted block on the cursor cell so it lines
        // up with the row regardless of scrollback/wrapping.
        if (cursorCol != null && cursorCol in cells.indices) {
            addStyle(
                SpanStyle(color = Color(0xFF0F172A), background = DefaultTerminalFg),
                cursorCol,
                cursorCol + 1
            )
        }
    }

    Text(
        text = annotated,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.25f).sp,
            color = DefaultTerminalFg
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ShortcutToolbar(
    onKey: (Key) -> Unit,
    onCtrlC: () -> Unit,
    onCtrlD: () -> Unit,
    onCtrlL: () -> Unit,
    onCtrlZ: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ShortcutButton(label = "ESC", onClick = { onKey(Key.Escape) })
            ShortcutButton(label = "CTRL+C", onClick = onCtrlC)
            ShortcutButton(label = "TAB", onClick = { onKey(Key.Tab) })
            ShortcutButton(label = "↑", onClick = { onKey(Key.DirectionUp) })
            ShortcutButton(label = "↓", onClick = { onKey(Key.DirectionDown) })
            ShortcutButton(label = "←", onClick = { onKey(Key.DirectionLeft) })
            ShortcutButton(label = "→", onClick = { onKey(Key.DirectionRight) })
            ShortcutButton(label = "CTRL+D", onClick = onCtrlD)
            ShortcutButton(label = "CTRL+L", onClick = onCtrlL)
            ShortcutButton(label = "CTRL+Z", onClick = onCtrlZ)
            ShortcutButton(label = "BS", onClick = { onKey(Key.Backspace) })
            ShortcutButton(label = "DEL", onClick = { onKey(Key.Delete) })
        }
    }
}

@Composable
private fun ShortcutButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = Modifier.height(32.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
