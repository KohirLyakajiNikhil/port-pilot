package com.portpilot.app.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.util.PortPilotLog

const val TERMINAL_ROWS = 24
const val TERMINAL_COLS = 80

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val model = remember { TerminalModel(rows = TERMINAL_ROWS, cols = TERMINAL_COLS) }
    val parser = remember { AnsiParser() }
    val settings by viewModel.settings.collectAsState()
    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0

    fun fontSizeFor(setting: String): Float = when (setting) {
        "Small" -> 12f
        "Large" -> 18f
        else -> 14f
    }

    var inputText by remember { mutableStateOf("") }
    var fontSize by remember { mutableStateOf(fontSizeFor(settings.terminalFontSize)) }
    var showToolbar by remember { mutableStateOf(true) }
    var isSplitScreen by remember { mutableStateOf(false) }
    var shellStarted by remember { mutableStateOf(false) }

    LaunchedEffect(settings.terminalFontSize) {
        fontSize = fontSizeFor(settings.terminalFontSize)
    }

    LaunchedEffect(connection?.id, isConnected) {
        PortPilotLog.d("TerminalUI", "LaunchedEffect: connectionId=${connection?.id}, isConnected=$isConnected, shellStarted=$shellStarted")
        if (isConnected && connection != null && !shellStarted) {
            viewModel.startShell(
                connectionId = connection.id,
                onOutput = { output ->
                    PortPilotLog.d("TerminalUI", "RX $output.length chars: ${output.replace("\n", "\\n").take(120)}")
                    for (ch in output) {
                        parser.feed(ch, model)
                    }
                    model.updateScreen()
                },
                onStarted = { started ->
                    PortPilotLog.d("TerminalUI", "Shell started=$started for ${connection?.id}")
                    shellStarted = started
                    if (!started) {
                        model.clearScreen()
                        model.writeString("Failed to start interactive shell.\n")
                        model.updateScreen()
                    }
                }
            )
        }
        if (!isConnected) {
            shellStarted = false
            viewModel.closeShell(connection?.id ?: "")
        }
    }

    fun sendInput(text: String) {
        if (!isConnected || connection == null) return
        PortPilotLog.d("TerminalUI", "TX: ${text.replace("\n", "\\n").take(120)}")
        viewModel.sendShellInput(connection.id, text)
        // The remote PTY echoes typed input, so do not mirror it locally.
        inputText = ""
    }

    fun sendKey(key: Key) {
        if (!isConnected || connection == null) return
        when (key) {
            Key.Enter -> sendInput("\r")
            Key.Tab -> sendInput("\t")
            Key.Escape -> sendInput("\u001B")
            Key.Backspace -> sendInput("\u007F")
            Key.Delete -> sendInput("\u001B[3~")
            else -> Unit
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (connection != null) "${connection.username}@${connection.host}:${connection.port}" else "Terminal",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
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
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(onClick = {
                model.clearScreen()
                model.updateScreen()
            }) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete_sweep),
                    contentDescription = "Clear terminal",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider()

        if (isSplitScreen) {
            Row(
                modifier = Modifier.weight(1f).fillMaxSize()
            ) {
                TerminalDisplay(
                    model = model,
                    fontSize = fontSize,
                    showCursor = shellStarted,
                    modifier = Modifier.weight(1f).fillMaxSize()
                )
                TerminalDisplay(
                    model = TerminalModel(rows = TERMINAL_ROWS, cols = TERMINAL_COLS),
                    fontSize = fontSize,
                    showCursor = false,
                    modifier = Modifier.weight(1f).fillMaxSize()
                )
            }
        } else {
            TerminalDisplay(
                model = model,
                fontSize = fontSize,
                showCursor = shellStarted,
                modifier = Modifier.weight(1f).fillMaxSize()
            )
        }

        if (showToolbar && !keyboardVisible) {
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
                .padding(horizontal = 8.dp, vertical = 6.dp)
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
                keyboardActions = KeyboardActions(onSend = {
                    if (inputText.isNotEmpty()) sendInput(inputText + "\r")
                }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().weight(1f),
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
                onClick = { if (inputText.isNotEmpty()) sendInput(inputText + "\r") },
                enabled = shellStarted && inputText.isNotEmpty()
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_send),
                    contentDescription = "Send",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (shellStarted) "● Interactive shell (VT100/${settings.defaultTerminalType})" else "● Not connected",
                style = MaterialTheme.typography.labelSmall,
                color = if (shellStarted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.weight(1f))
            Row(
                modifier = Modifier.wrapContentSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { isSplitScreen = !isSplitScreen }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = "Split screen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${TERMINAL_COLS}×${TERMINAL_ROWS}  •  Font: ${fontSize.toInt()}pt",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = { fontSize = (fontSize + 1).coerceIn(10f, 24f) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = "Increase font",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { fontSize = (fontSize - 1).coerceIn(10f, 24f) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete_sweep),
                        contentDescription = "Decrease font",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
    val screen by model.screen.collectAsState()
    val listState = rememberLazyListState()
    val visibleRows = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)

    // Keep the cursor row visible at the bottom of the viewport as output
    // arrives, instead of pinning it to the top and hiding earlier output.
    LaunchedEffect(screen, visibleRows) {
        if (screen.isNotEmpty()) {
            val target = (model.cursorRow - visibleRows + 1).coerceIn(0, screen.lastIndex)
            if (listState.firstVisibleItemIndex != target) {
                listState.scrollToItem(target)
            }
        }
    }

    Box(
        modifier = modifier.background(Color(0xFF000000))
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(4.dp)
        ) {
            itemsIndexed(
                items = screen,
                key = { index, row -> "$index|${row.hashCode()}" }
            ) { _, row ->
                TerminalRow(
                    cells = row,
                    fg = Color(0xFFE2E8F0),
                    fontSize = fontSize
                )
            }
        }

        if (showCursor && !model.cursorHidden) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = (model.cursorCol * 7.2f).dp,
                        top = (model.cursorRow * (fontSize + 4)).dp
                    )
                    .size(6.dp, (fontSize + 2).dp)
                    .background(Color(0xFF00FF00))
            )
        }
    }
}

@Composable
private fun TerminalRow(
    cells: List<TerminalCell>,
    fg: Color,
    fontSize: Float
) {
    val annotated = buildAnnotatedString {
        var i = 0
        while (i < cells.size) {
            val cell = cells[i]
            val cellColor = cell.foreground ?: fg
            val cellBg = cell.background
            val reverse = cell.reverse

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

            val text = cells.subList(i, end).joinToString("") { it.char.toString() }
            val displayColor = if (reverse) cellBg ?: fg else cellColor
            val bgColor = if (reverse) cellColor else cellBg

            val style = SpanStyle(
                color = displayColor,
                background = bgColor ?: Color.Transparent,
                fontWeight = if (cell.bold) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                textDecoration = if (cell.underline) TextDecoration.Underline else null,
                fontFamily = FontFamily.Monospace,
                fontSize = fontSize.sp
            )
            // Build each styled run in its own scope (pushStyle without popStyle is OK here)
            val styledRun = buildAnnotatedString {
                pushStyle(style)
                append(text)
            }
            append(styledRun)
            i = end
        }
    }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium,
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
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ShortcutButton(label = "ESC", onClick = { onKey(Key.Escape) })
            ShortcutButton(label = "TAB", onClick = { onKey(Key.Tab) })
            ShortcutButton(label = "BS", onClick = { onKey(Key.Backspace) })
            ShortcutButton(label = "DEL", onClick = { onKey(Key.Delete) })
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ShortcutButton(label = "CTRL+C", onClick = onCtrlC)
            ShortcutButton(label = "CTRL+D", onClick = onCtrlD)
            ShortcutButton(label = "CTRL+L", onClick = onCtrlL)
            ShortcutButton(label = "CTRL+Z", onClick = onCtrlZ)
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
        modifier = Modifier.padding(2.dp)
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
