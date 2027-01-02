package com.portpilot.app.terminal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.util.DebugFileLog
import com.portpilot.app.util.PortPilotLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val TERMINAL_ROWS = 24
const val TERMINAL_COLS = 80

/**
 * Computes what to send for an input-field change: added text and/or DEL
 * (backspace) counts. The input field accumulates text invisibly and is
 * diffed between consecutive states, so the IME is never programmatically
 * disturbed while the user types — backspace, autocorrect-free input and
 * paste all behave naturally.
 */
private fun computeInputDelta(old: String, new: String): String {
    if (old == new) return ""
    var p = 0
    val minLen = minOf(old.length, new.length)
    while (p < minLen && old[p] == new[p]) p++
    var s = 0
    while (s < minLen - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
    val removed = old.length - p - s
    val added = new.substring(p, new.length - s)
    val dels = if (removed > 0) "\u007F".repeat(removed) else ""
    return dels + added
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val sessions by viewModel.terminalSessionsState.collectAsState()
    val activeSession by viewModel.activeTerminalSession.collectAsState()
    val allConnections by viewModel.connections.collectAsState()
    val connectingIds by viewModel.connectingIds.collectAsState()
    val reconnectingIds by viewModel.reconnectingIds.collectAsState()
    val connectionErrors by viewModel.connectionErrors.collectAsState()
    val selectedConnection by viewModel.selectedConnection.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val commandHistoryEntries by viewModel.commandHistory.collectAsState()
    val snippetList by viewModel.snippets.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    // Tail of the invisible input buffer, kept in a plain state so suggestion
    // matching recomposes as the user types. The authoritative buffer lives
    // with the BasicTextField below.
    var inputBufferHint by remember { mutableStateOf("") }

    val fallbackModel = remember { TerminalModel(rows = TERMINAL_ROWS, cols = TERMINAL_COLS) }
    val noSessionStarted = remember { MutableStateFlow(false) }
    val session = activeSession ?: sessions.firstOrNull()
    val model = session?.model ?: fallbackModel
    val shellStarted by (session?.started ?: noSessionStarted).collectAsState()
    val sessionConnection = session?.connectionId?.let { id -> allConnections.firstOrNull { it.id == id } }
    val currentConnection = sessionConnection ?: connection
    val sessionConnected = session != null && viewModel.isConnected(session.connectionId)

    // The host whose status the bottom-left indicator should reflect: the
    // displayed terminal's host if there is a session, otherwise the host the
    // user just tapped Connect on (which is still connecting).
    val statusConnectionId = session?.connectionId ?: connection?.id ?: selectedConnection?.id
    val statusConnection = when {
        statusConnectionId == null -> null
        currentConnection?.id == statusConnectionId -> currentConnection
        connection?.id == statusConnectionId -> connection
        else -> allConnections.firstOrNull { it.id == statusConnectionId }
            ?: selectedConnection?.takeIf { it.id == statusConnectionId }
    }
    val statusConnecting = statusConnectionId != null && statusConnectionId in connectingIds
    val statusReconnecting = statusConnectionId != null && !statusConnecting &&
        statusConnectionId in reconnectingIds
    val statusBusy = statusConnecting || statusReconnecting
    val statusError = if (statusConnectionId != null && !sessionConnected && !statusBusy) {
        connectionErrors[statusConnectionId]
    } else {
        null
    }
    val shellStarting = session != null && sessionConnected && !shellStarted

    // Local, rule-based command suggestions from history + snippets. Hidden in
    // full-screen apps (alternate screen: vim, htop, less…) so it can never
    // interfere with them; disable entirely in Settings → Appearance.
    val suggestions = if (settings.terminalSuggestions && shellStarted && sessionConnected &&
        !model.alternateScreen
    ) {
        TerminalSuggestions.suggest(
            current = inputBufferHint,
            history = commandHistoryEntries.map { it.command },
            snippets = snippetList.map { it.command }
        )
    } else {
        emptyList()
    }

    fun fontSizeFor(setting: String): Float = when (setting) {
        "Small" -> 12f
        "Large" -> 18f
        else -> 14f
    }

    // Per-connection font override wins over the global setting.
    val resolvedFontSizeSetting = currentConnection?.terminalFontSize ?: settings.terminalFontSize
    var fontSize by remember { mutableStateOf(fontSizeFor(resolvedFontSizeSetting)) }
    var showToolbar by remember { mutableStateOf(true) }
    var isSplitScreen by remember { mutableStateOf(false) }
    var gridLabel by remember { mutableStateOf("${model.cols}×${model.rows}") }
    val splitModel = remember { TerminalModel(rows = TERMINAL_ROWS, cols = TERMINAL_COLS) }

    LaunchedEffect(resolvedFontSizeSetting) {
        fontSize = fontSizeFor(resolvedFontSizeSetting)
    }

    LaunchedEffect(session?.connectionId) {
        gridLabel = "${model.cols}×${model.rows}"
    }

    // Keep the screen awake while the terminal is visible when the user
    // enabled the setting. The flag is removed as soon as we leave.
    val localView = LocalView.current
    DisposableEffect(settings.keepScreenOn, localView) {
        val window = localView.context.findActivity()?.window
        if (settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (settings.keepScreenOn) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // The shell is owned by the ViewModel, so returning to the Terminal tab
    // re-attaches to the existing session instead of restarting it and losing
    // output produced while the tab was in the background. A connection opened
    // from Hosts becomes the active terminal tab; other tabs stay alive.
    LaunchedEffect(connection?.id, isConnected) {
        if (isConnected && connection != null) {
            viewModel.ensureTerminalShell(connection.id)
        }
    }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    // Active terminal color scheme — the connection's override wins over the
    // global setting (Settings → Appearance → Terminal color scheme).
    val resolvedSchemeName = currentConnection?.terminalColorScheme ?: settings.terminalColorScheme
    val scheme = remember(resolvedSchemeName) {
        TerminalSchemes.forName(resolvedSchemeName)
    }

    // ---- Transcript export / share -------------------------------------
    var pendingTranscript by remember { mutableStateOf<String?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingTranscript
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        pendingTranscript = null
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open the selected file")
        }
        Toast.makeText(
            context,
            if (result.isSuccess) "Transcript saved"
            else "Save failed: ${result.exceptionOrNull()?.message ?: "unknown error"}",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun transcriptFileName(): String {
        val host = (currentConnection?.name ?: "terminal")
            .replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-').take(40)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "port-pilot-$host-$stamp.txt"
    }

    fun saveTranscript() {
        val text = model.getTranscriptText()
        if (text.isBlank()) {
            Toast.makeText(context, "Terminal is empty", Toast.LENGTH_SHORT).show()
            return
        }
        pendingTranscript = text
        runCatching { saveLauncher.launch(transcriptFileName()) }
            .onFailure { Toast.makeText(context, "No file picker available", Toast.LENGTH_SHORT).show() }
    }

    fun shareTranscript() {
        val text = model.getTranscriptText()
        if (text.isBlank()) {
            Toast.makeText(context, "Terminal is empty", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, transcriptFileName())
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "Share terminal transcript"))
        }.onFailure {
            Toast.makeText(context, "No app available to share with", Toast.LENGTH_SHORT).show()
        }
    }

    // ---- Scrollback search ----------------------------------------------
    var showSearch by remember { mutableStateOf(false) }
    fun closeSearch() {
        showSearch = false
        model.clearSearch()
    }

    // ---- Tap-to-open links ------------------------------------------------
    var pendingLink by remember { mutableStateOf<String?>(null) }

    // ---- Snippets quick access ---------------------------------------------
    val snippets by viewModel.snippets.collectAsState()
    var showSnippetPicker by remember { mutableStateOf(false) }

    // ---- Command history palette --------------------------------------------
    val commandHistory by viewModel.commandHistory.collectAsState()
    var showHistoryPicker by remember { mutableStateOf(false) }

    // requestFocus alone does not re-open a keyboard the user dismissed with
    // back — an explicit show() is required on Android, and a stale focus
    // must be cleared first or requestFocus is a no-op.
    fun showTerminalKeyboard() {
        DebugFileLog.log("KB showTerminalKeyboard requested")
        runCatching { focusManager.clearFocus() }
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    fun hideTerminalKeyboard() {
        DebugFileLog.log("KB hideTerminalKeyboard requested")
        keyboard?.hide()
    }

    // Focus the direct-input field as soon as the shell is live so the
    // keyboard opens and every keystroke goes straight to the terminal.
    LaunchedEffect(shellStarted, session?.connectionId) {
        if (shellStarted) {
            delay(250)
            showTerminalKeyboard()
        }
    }

    /**
     * Reads the prompt line under the cursor (e.g. "user@host:~$ ls -la") and
     * stores the typed command in the local history palette.
     */
    fun captureCommandHistory() {
        val snapshot = model.display.value
        val line = snapshot.lines.getOrNull(snapshot.cursorLine) ?: return
        val text = line.joinToString("") { it.char.toString() }.trimEnd()
        val command = TerminalPrompt.extractCommand(text) ?: return
        viewModel.recordCommandHistory(command, currentConnection?.name)
    }

    fun sendInput(text: String) {
        val targetId = session?.connectionId ?: return
        if (!sessionConnected) return
        // An ENTER sent on its own (toolbar key or IME newline) means the user
        // just executed a command: capture the prompt line into the history.
        if (text == "\r" || text == "\n") captureCommandHistory()
        PortPilotLog.d("TerminalUI", "TX: ${text.replace("\n", "\\n").take(120)}")
        val printable = text
            .replace("\u001B", "<ESC>")
            .replace("\r", "<CR>")
            .replace("\u007F", "<DEL>")
            .take(80)
        DebugFileLog.log("TX appCursor=${model.applicationCursor} data=$printable")
        // A PTY expects CR for Enter; convert LF from text input/paste.
        viewModel.sendShellInput(targetId, text.replace("\n", "\r"))
    }

    /**
     * Builds a cursor-key sequence in the form the remote app currently
     * expects. Full-screen apps (nano, vim, less) enable Application cursor
     * mode (DECCKM) and then require ESC O A/B/C/D for arrows and ESC O H/F
     * for Home/End; the plain shell expects ESC [ A/B/C/D. Sending the wrong
     * form makes the app see garbage instead of cursor movement.
     */
    fun cursorSeq(final: Char): String =
        if (model.applicationCursor) "\u001BO$final" else "\u001B[$final"

    fun sendKey(key: Key) {
        if (session == null || !sessionConnected) return
        when (key) {
            Key.Enter -> sendInput("\r")
            Key.Tab -> sendInput("\t")
            Key.Escape -> sendInput("\u001B")
            Key.Backspace -> sendInput("\u007F")
            Key.Delete -> sendInput("\u001B[3~")
            Key.DirectionUp -> sendInput(cursorSeq('A'))
            Key.DirectionDown -> sendInput(cursorSeq('B'))
            Key.DirectionRight -> sendInput(cursorSeq('C'))
            Key.DirectionLeft -> sendInput(cursorSeq('D'))
            Key.Home -> sendInput(cursorSeq('H'))
            Key.MoveEnd -> sendInput(cursorSeq('F'))
            Key.PageUp -> sendInput("\u001B[5~")
            Key.PageDown -> sendInput("\u001B[6~")
            else -> Unit
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Scrollable tab strip with every live terminal session. Switching tabs
        // only changes the visible model/PTY; background shells keep running.
        if (sessions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                sessions.forEach { item ->
                    val selected = item.connectionId == session?.connectionId
                    val itemConnected = viewModel.isConnected(item.connectionId)
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable {
                            viewModel.activateTerminalSession(item.connectionId)
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(
                                        if (itemConnected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline,
                                        RoundedCornerShape(50)
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = item.displayName.take(18),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                            IconButton(
                                onClick = { viewModel.closeTerminalSession(item.connectionId) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text(
                                    text = "×",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (currentConnection != null) "${currentConnection.username}@${currentConnection.host}:${currentConnection.port}"
                else session?.displayName ?: "Terminal",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(6.dp))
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
                    if (session != null) {
                        model.clearAll()
                        model.updateScreen()
                    }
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
                    if (session != null && sessionConnected) {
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
            IconButton(
                onClick = {
                    if (showSearch) closeSearch() else showSearch = true
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = if (showSearch) "Close search" else "Search scrollback",
                    tint = if (showSearch) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                var showTranscriptMenu by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { showTranscriptMenu = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Text(
                        text = "⋮",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = showTranscriptMenu,
                    onDismissRequest = { showTranscriptMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Save transcript…") },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_insert_drive_file),
                                contentDescription = null
                            )
                        },
                        onClick = {
                            showTranscriptMenu = false
                            saveTranscript()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Share transcript") },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_send),
                                contentDescription = null
                            )
                        },
                        onClick = {
                            showTranscriptMenu = false
                            shareTranscript()
                        }
                    )
                }
            }
        }
        HorizontalDivider()

        // The terminal viewport is measured so the terminal grid and the remote
        // PTY match the actual area on the phone (including while the keyboard
        // is open), instead of forcing every line to wrap at 80 columns.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(scheme.background)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = shellStarted
                ) { showTerminalKeyboard() }
                // Pinch to zoom (same bounds as the A−/A+ buttons). Handled on
                // the Initial pass so the LazyColumn's scroll never gets a
                // chance to consume two-finger gestures first.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var zooming = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f) {
                                    fontSize = (fontSize * zoom).coerceIn(10f, 24f)
                                    zooming = true
                                }
                                if (zooming) {
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) change.consume()
                                    }
                                }
                            }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                }
        ) {
            val paneWidthDp = if (isSplitScreen) maxWidth.value / 2f else maxWidth.value
            val viewportHeightDp = maxHeight.value
            val charWidthDp = (fontSize * 0.62f).coerceAtLeast(1f)
            val lineHeightDp = (fontSize * 1.25f).coerceAtLeast(1f)
            val desiredCols = ((paneWidthDp - 8f) / charWidthDp).toInt().coerceIn(20, 200)
            val desiredRows = ((viewportHeightDp - 8f) / lineHeightDp).toInt().coerceIn(6, 80)

            LaunchedEffect(session?.connectionId, desiredCols, desiredRows) {
                val target = session ?: return@LaunchedEffect
                if (target.model.cols != desiredCols || target.model.rows != desiredRows) {
                    // Coalesce rapid size changes (pinch zoom frames, keyboard
                    // animations) into a single PTY resize once they settle.
                    delay(150)
                    viewModel.resizeTerminal(target.connectionId, desiredCols, desiredRows)
                }
                gridLabel = "${target.model.cols}×${target.model.rows}"
            }

            if (session == null) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    when {
                        statusBusy -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(36.dp),
                                strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = if (statusReconnecting) {
                                    "Reconnecting…"
                                } else {
                                    "Connecting to ${statusConnection?.name ?: statusConnection?.host ?: "host"}…"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = statusConnection?.let { "${it.username}@${it.host}:${it.port}" }.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                        statusError != null -> {
                            Text(
                                text = "Connection failed",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = statusError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                        connection != null && isConnected -> {
                            Text(
                                text = "No open terminal session",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = { viewModel.ensureTerminalShell(connection.id) }) {
                                Text("Open terminal")
                            }
                        }
                        else -> {
                            Text(
                                text = "No open terminal session",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Connect to a host to start a shell",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (session != null && isSplitScreen) {
                Row(modifier = Modifier.fillMaxSize()) {
                    TerminalDisplay(
                        model = model,
                        fontSize = fontSize,
                        showCursor = shellStarted,
                        scheme = scheme,
                        onLinkTap = { pendingLink = TerminalLinks.normalize(it) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    TerminalDisplay(
                        model = splitModel,
                        fontSize = fontSize,
                        showCursor = false,
                        scheme = scheme,
                        onLinkTap = { pendingLink = TerminalLinks.normalize(it) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            } else if (session != null) {
                TerminalDisplay(
                    model = model,
                    fontSize = fontSize,
                    showCursor = shellStarted,
                    scheme = scheme,
                    onLinkTap = { pendingLink = TerminalLinks.normalize(it) },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // ---- Direct terminal input (Termux-style) ---------------------------
            // The whole terminal surface is the keyboard target: tapping it
            // focuses an invisible accumulating field, and every user edit is
            // forwarded to the PTY as a delta. The remote app echoes what you
            // type, so there is no visible local text box — backspace, paste,
            // arrows and Ctrl keys act on the app running in the terminal
            // (nano, vim, htop…). The field is never reset while the user is
            // typing (that desyncs IMEs); its head is trimmed occasionally to
            // bound memory, which is invisible to the delta computation.
            var inputBuffer by remember(session?.connectionId) { mutableStateOf("") }
            Column(
                modifier = Modifier.align(Alignment.BottomStart)
            ) {
            if (suggestions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    suggestions.forEach { suggestion ->
                        TextButton(
                            onClick = {
                                if (shellStarted && session != null && sessionConnected) {
                                    sendInput(suggestion.insert)
                                    inputBuffer += suggestion.insert
                                    inputBufferHint = inputBuffer
                                    focusRequester.requestFocus()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(
                                text = suggestion.display,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            BasicTextField(
                value = inputBuffer,
                onValueChange = { new ->
                    if (!shellStarted || session == null) {
                        inputBuffer = new
                        inputBufferHint = new
                        return@BasicTextField
                    }
                    val delta = computeInputDelta(inputBuffer, new)
                    if (delta.isNotEmpty()) {
                        DebugFileLog.log("IN delta len=${delta.length} back=${delta.any { it == '\u007F' }}")
                        sendInput(delta)
                    }
                    // Trim the invisible head once it grows; only the tail is
                    // needed for diffing the next edit (users edit at the end).
                    inputBuffer = if (new.length > 300) new.takeLast(100) else new
                    inputBufferHint = inputBuffer
                },
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 1.sp,
                    color = Color.Transparent
                ),
                cursorBrush = SolidColor(Color.Transparent),
                keyboardOptions = KeyboardOptions(
                    autoCorrect = false,
                    capitalization = KeyboardCapitalization.None,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.None
                ),
                modifier = Modifier
                    .size(1.dp)
                    .focusRequester(focusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            // Printable chars and backspace flow through
                            // onValueChange; everything the IME does not
                            // insert as text is intercepted here.
                            Key.DirectionUp -> { sendKey(Key.DirectionUp); true }
                            Key.DirectionDown -> { sendKey(Key.DirectionDown); true }
                            Key.DirectionLeft -> { sendKey(Key.DirectionLeft); true }
                            Key.DirectionRight -> { sendKey(Key.DirectionRight); true }
                            Key.PageUp -> { sendInput("\u001B[5~"); true }
                            Key.PageDown -> { sendInput("\u001B[6~"); true }
                            Key.MoveHome -> { sendInput("\u001B[H"); true }
                            Key.MoveEnd -> { sendInput("\u001B[F"); true }
                            Key.Escape -> { sendInput("\u001B"); true }
                            Key.Backspace -> {
                                // Some IMEs deliver backspace as a key event
                                // instead of a field edit; consume it and send
                                // one DEL. The field content is untouched, so
                                // no duplicate DEL can come from onValueChange.
                                DebugFileLog.log("IN backspace key event")
                                sendInput("\u007F")
                                true
                            }
                            else -> {
                                // Hardware keyboard Ctrl+letter -> control char
                                if (event.isCtrlPressed) {
                                    val letter = when (event.key) {
                                        Key.A -> 'a'; Key.B -> 'b'; Key.C -> 'c'; Key.D -> 'd'
                                        Key.E -> 'e'; Key.F -> 'f'; Key.G -> 'g'; Key.H -> 'h'
                                        Key.K -> 'k'; Key.L -> 'l'; Key.N -> 'n'; Key.O -> 'o'
                                        Key.P -> 'p'; Key.Q -> 'q'; Key.R -> 'r'; Key.S -> 's'
                                        Key.T -> 't'; Key.U -> 'u'; Key.V -> 'v'; Key.W -> 'w'
                                        Key.X -> 'x'; Key.Y -> 'y'; Key.Z -> 'z'
                                        else -> null
                                    }
                                    if (letter != null) {
                                        sendInput((letter.code - 'a'.code + 1).toChar().toString())
                                        true
                                    } else false
                                } else false
                            }
                        }
                    },
                enabled = shellStarted
            )
            }

            // ---- Scrollback search bar (overlay, does not shift the grid) ----
            if (showSearch && session != null) {
                val searchState by model.searchState.collectAsState()
                var searchQuery by remember(session?.connectionId) { mutableStateOf(searchState.query) }
                val searchFocus = remember { FocusRequester() }
                LaunchedEffect(showSearch) {
                    if (showSearch) {
                        delay(80)
                        searchFocus.requestFocus()
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { new ->
                                searchQuery = new
                                model.setSearchQuery(new)
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { model.searchNext() }),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(searchFocus)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (searchState.hasMatches)
                                "${searchState.currentIndex + 1}/${searchState.matches.size}"
                            else if (searchQuery.isBlank()) "" else "0/0",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(onClick = { model.searchPrevious() }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_upward),
                                contentDescription = "Previous match",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = { model.searchNext() }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_downward),
                                contentDescription = "Next match",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                closeSearch()
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Text(
                                text = "×",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (showToolbar) {
            ShortcutToolbar(
                onKey = { key -> sendKey(key) },
                onSequence = { seq -> sendInput(seq) }
            )
        }



        // Info row (status + grid/font size) and a separate scrollable
        // action row: on narrow phones a single row pushed SNIP/HIST/keyboard
        // off-screen where they could not be tapped.
        Column(modifier = Modifier.fillMaxWidth()) {
            val statusText: String
            val statusColor: androidx.compose.ui.graphics.Color
            val statusSpinner: Boolean
            when {
                statusReconnecting -> {
                    statusText = "Reconnecting…"
                    statusColor = MaterialTheme.colorScheme.tertiary
                    statusSpinner = true
                }
                statusConnecting -> {
                    statusText = "Connecting…"
                    statusColor = MaterialTheme.colorScheme.primary
                    statusSpinner = true
                }
                shellStarting -> {
                    statusText = "Starting shell…"
                    statusColor = MaterialTheme.colorScheme.primary
                    statusSpinner = true
                }
                shellStarted -> {
                    statusText = "● ${settings.defaultTerminalType}"
                    statusColor = MaterialTheme.colorScheme.primary
                    statusSpinner = false
                }
                statusError != null -> {
                    statusText = "● Connection failed — $statusError"
                    statusColor = MaterialTheme.colorScheme.error
                    statusSpinner = false
                }
                else -> {
                    statusText = "● Not connected"
                    statusColor = MaterialTheme.colorScheme.error
                    statusSpinner = false
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (statusSpinner) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.5.dp,
                            color = statusColor
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$gridLabel  •  ${fontSize.toInt()}pt",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { fontSize = (fontSize - 1).coerceIn(10f, 24f) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("A−", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(
                    onClick = { fontSize = (fontSize + 1).coerceIn(10f, 24f) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("A+", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(
                    onClick = { showToolbar = !showToolbar },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(if (showToolbar) "Hide keys" else "Keys", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(
                    onClick = { showSnippetPicker = true },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("SNIP", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(
                    onClick = { showHistoryPicker = true },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("HIST", style = MaterialTheme.typography.labelSmall)
                }
                IconButton(
                    onClick = {
                        // Reliable way to bring the keyboard back, independent
                        // of terminal tap handling.
                        showTerminalKeyboard()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyboard),
                        contentDescription = "Show keyboard",
                        tint = MaterialTheme.colorScheme.primary
                    )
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

    // Tap a URL in the terminal → confirm before opening / copying.
    pendingLink?.let { url ->
        AlertDialog(
            onDismissRequest = { pendingLink = null },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_link),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Open link?") },
            text = {
                SelectionContainer {
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace
                        )
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingLink = null
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        )
                    }.onFailure {
                        Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("Open")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(url))
                    pendingLink = null
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                }) {
                    Text("Copy")
                }
            }
        )
    }

    // Snippet quick access: insert at the prompt (nothing runs until the user
    // presses ENTER, so destructive commands are always reviewed first).
    if (showSnippetPicker) {
        SnippetQuickDialog(
            snippets = snippets,
            enabled = sessionConnected,
            onInsert = { command ->
                showSnippetPicker = false
                sendInput(command)
                Toast.makeText(context, "Inserted — press ENTER to run", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showSnippetPicker = false }
        )
    }

    // Command history palette: searchable, most-recent-first; inserts without
    // executing.
    if (showHistoryPicker) {
        HistoryQuickDialog(
            history = commandHistory,
            enabled = sessionConnected,
            onInsert = { command ->
                showHistoryPicker = false
                sendInput(command)
                Toast.makeText(context, "Inserted — press ENTER to run", Toast.LENGTH_SHORT).show()
            },
            onClear = {
                viewModel.clearCommandHistory()
                Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showHistoryPicker = false }
        )
    }
}

@Composable
private fun HistoryQuickDialog(
    history: List<com.portpilot.app.data.CommandHistoryEntry>,
    enabled: Boolean,
    onInsert: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, history) {
        if (query.isBlank()) history
        else history.filter { it.command.contains(query, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_history),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Command history") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search commands") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(
                        text = if (history.isEmpty())
                            "No history yet — commands you run in the terminal or via snippets appear here."
                        else "No commands match \"$query\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(filtered.size) { index ->
                            val entry = filtered[index]
                            TextButton(
                                onClick = {
                                    onInsert(entry.command)
                                },
                                enabled = enabled,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.Start
                                ) {
                                    Text(
                                        text = entry.command,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (entry.host.isNotBlank()) {
                                        Text(
                                            text = entry.host,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onClear,
                enabled = history.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Clear")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SnippetQuickDialog(
    snippets: List<com.portpilot.app.data.Snippet>,
    enabled: Boolean,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    // Variable values keyed by "{{name}}" placeholder.
    var selected by remember { mutableStateOf<com.portpilot.app.data.Snippet?>(null) }
    var values by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    fun substitute(snippet: com.portpilot.app.data.Snippet): String {
        var command = snippet.command
        snippet.variables.forEach { variable ->
            command = command.replace("{{$variable}}", values[variable].orEmpty())
        }
        return command
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_terminal),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Snippets") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (snippets.isEmpty()) {
                    Text(
                        text = "No snippets yet. Create them in Settings → Tools → Command Library.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                selected?.let { snippet ->
                    Text(
                        text = snippet.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    snippet.variables.forEach { variable ->
                        OutlinedTextField(
                            value = values[variable].orEmpty(),
                            onValueChange = { new -> values = values + (variable to new) },
                            label = { Text(variable) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        )
                    }
                    Text(
                        text = substitute(snippet),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "The command is typed at the prompt but NOT executed — review it, then press ENTER.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (selected == null) {
                    snippets.forEach { snippet ->
                        TextButton(
                            onClick = {
                                selected = snippet
                                values = emptyMap()
                            },
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Text(
                                    text = snippet.name,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = snippet.command,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    selected?.let { snippet -> onInsert(substitute(snippet)) }
                    selected = null
                },
                enabled = enabled && selected != null
            ) {
                Text("Insert")
            }
        },
        dismissButton = {
            Row {
                if (selected != null) {
                    TextButton(onClick = { selected = null }) {
                        Text("Back")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
private fun TerminalDisplay(
    model: TerminalModel,
    fontSize: Float,
    showCursor: Boolean,
    scheme: TerminalScheme,
    onLinkTap: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val snapshot by model.display.collectAsState()
    val searchState by model.searchState.collectAsState()
    val listState = rememberLazyListState()
    var followOutput by remember { mutableStateOf(true) }
    val matchesByLine = remember(searchState) {
        searchState.matches.groupBy { it.line }
    }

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
        modifier = Modifier.fillMaxWidth().background(scheme.background)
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

        // Jump to the active search match whenever the user navigates matches.
        LaunchedEffect(searchState.currentIndex, searchState.matches.size) {
            if (!searchState.active) return@LaunchedEffect
            val match = searchState.matches.getOrNull(searchState.currentIndex) ?: return@LaunchedEffect
            if (snapshot.alternateScreen) return@LaunchedEffect
            if (snapshot.lines.isEmpty()) return@LaunchedEffect
            val target = (match.line - visibleRows / 3).coerceIn(0, snapshot.lines.lastIndex)
            listState.scrollToItem(target)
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
                    val rowMatches = if (searchState.active) {
                        matchesByLine[index].orEmpty().map { m ->
                            Triple(m.startCol, m.endCol, searchState.matches.getOrNull(searchState.currentIndex) == m)
                        }
                    } else {
                        emptyList()
                    }
                    TerminalRow(
                        cells = row,
                        fontSize = fontSize,
                        cursorCol = if (isCursorRow) snapshot.cursorCol else null,
                        scheme = scheme,
                        highlights = rowMatches,
                        onLinkTap = onLinkTap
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

/**
 * Maps a cell color through the active scheme's palette at render time. The
 * parser stores classic ANSI colors; each scheme translates them to its own
 * palette. Colors outside the canonical set (256-cube, truecolor, and for the
 * classic scheme the bright/basic ramp) pass through untouched.
 */
private fun schemeForeground(color: Color?, scheme: TerminalScheme): Color? {
    if (color == null) return null
    return scheme.remap[color.toArgb()] ?: color
}

@Composable
private fun TerminalRow(
    cells: List<TerminalCell>,
    fontSize: Float,
    cursorCol: Int?,
    scheme: TerminalScheme,
    highlights: List<Triple<Int, Int, Boolean>> = emptyList(),
    onLinkTap: (String) -> Unit = {}
) {
    var layoutResult by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val plainText = cells.joinToString("") { it.char.toString() }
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

            val fgColor = schemeForeground(cell.foreground, scheme) ?: scheme.foreground
            val bgColor = if (scheme.remapBackground) schemeForeground(cell.background, scheme) else cell.background
            val displayColor = if (cell.reverse) bgColor ?: scheme.background else fgColor
            val displayBg = if (cell.reverse) fgColor else bgColor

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
                SpanStyle(color = scheme.cursorForeground, background = scheme.cursorBackground),
                cursorCol,
                cursorCol + 1
            )
        }

        // Search highlights drawn on top: every match gets a tinted
        // background, the active one is stronger and underlined.
        for ((start, end, isCurrent) in highlights) {
            if (start >= end) continue
            addStyle(
                SpanStyle(
                    background = if (isCurrent) scheme.searchMatchCurrent else scheme.searchMatch,
                    textDecoration = if (isCurrent) TextDecoration.Underline else null
                ),
                start.coerceIn(0, cells.size),
                end.coerceIn(0, cells.size)
            )
        }

        // URLs become tappable: annotation carries the link, subtle underline
        // marks it. Terminal colors are left untouched. (Links are detected on
        // the plain text, which is exactly what the builder appends.)
        for (link in TerminalLinks.detect(plainText)) {
            addStringAnnotation("URL", link.url, link.start, link.end)
            addStyle(
                SpanStyle(textDecoration = TextDecoration.Underline),
                link.start,
                link.end
            )
        }
    }

    Text(
        text = annotated,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.25f).sp,
            color = scheme.foreground
        ),
        onTextLayout = { layoutResult = it },
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(annotated) {
                // Consume the tap ONLY when a URL was hit — ordinary taps fall
                // through to the terminal area so they still reopen the
                // keyboard (the parent's tap handler).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val up = waitForUpOrCancellation()
                    if (up != null) {
                        layoutResult?.let { layout ->
                            val offset = layout.getOffsetForPosition(up.position)
                            annotated.getStringAnnotations("URL", offset, offset)
                                .firstOrNull()
                                ?.let { annotation ->
                                    onLinkTap(annotation.item)
                                    up.consume()
                                }
                        }
                    }
                }
            }
    )
}

@Composable
private fun ShortcutToolbar(
    onKey: (Key) -> Unit,
    onSequence: (String) -> Unit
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
            ShortcutButton(label = "↑", onClick = { onKey(Key.DirectionUp) })
            ShortcutButton(label = "↓", onClick = { onKey(Key.DirectionDown) })
            ShortcutButton(label = "←", onClick = { onKey(Key.DirectionLeft) })
            ShortcutButton(label = "→", onClick = { onKey(Key.DirectionRight) })
            ShortcutButton(label = "ENTER", onClick = { onKey(Key.Enter) })
            ShortcutButton(label = "TAB", onClick = { onKey(Key.Tab) })
            ShortcutButton(label = "SPACE", onClick = { onSequence(" ") })
            ShortcutButton(label = "ESC", onClick = { onKey(Key.Escape) })
            ShortcutButton(label = "CTRL+C", onClick = { onSequence("\u0003") })
            ShortcutButton(label = "CTRL+X", onClick = { onSequence("\u0018") }) // nano: exit
            ShortcutButton(label = "CTRL+O", onClick = { onSequence("\u000F") }) // nano: save
            ShortcutButton(label = "CTRL+W", onClick = { onSequence("\u0017") }) // nano: search
            ShortcutButton(label = "CTRL+K", onClick = { onSequence("\u000B") }) // nano: cut line
            ShortcutButton(label = "CTRL+U", onClick = { onSequence("\u0015") }) // nano: uncut
            ShortcutButton(label = "CTRL+G", onClick = { onSequence("\u0007") }) // nano: help
            ShortcutButton(label = "PGUP", onClick = { onSequence("\u001B[5~") })
            ShortcutButton(label = "PGDN", onClick = { onSequence("\u001B[6~") })
            ShortcutButton(label = "HOME", onClick = { onSequence("\u001B[H") })
            ShortcutButton(label = "END", onClick = { onSequence("\u001B[F") })
            ShortcutButton(label = "CTRL+A", onClick = { onSequence("\u0001") })
            ShortcutButton(label = "CTRL+E", onClick = { onSequence("\u0005") })
            ShortcutButton(label = "CTRL+D", onClick = { onSequence("\u0004") })
            ShortcutButton(label = "CTRL+L", onClick = { onSequence("\u000C") })
            ShortcutButton(label = "CTRL+Z", onClick = { onSequence("\u001A") })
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
