package com.portpilot.app.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TerminalScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val model = remember { TerminalModel(40, 80) }
    val parser = remember { AnsiParser() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val shellOutput by viewModel.shellOutput.collectAsState()
    val screen by model.screen.collectAsState()

    var commandText by remember { mutableStateOf("") }
    var isShellOpen by remember { mutableStateOf(false) }
    var shellStarted by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }

    val connId = connection?.id ?: ""

    // Process incoming shell output through the ANSI parser.
    // Only process when shellOutput changes to avoid recomposition loops.
    LaunchedEffect(shellOutput) {
        val output = shellOutput
        if (output != null && output.isNotEmpty()) {
            output.forEach { ch ->
                parser.feed(ch, model)
            }
        }
    }

    // Start shell once when connection becomes available.
    LaunchedEffect(connId, isConnected) {
        if (isConnected && connection != null && !shellStarted) {
            viewModel.startShell(connId) { output ->
                viewModel.appendShellOutput(output)
            }
            shellStarted = true
            isShellOpen = true
        }
    }

    // Handle search query changes
    LaunchedEffect(searchText) {
        if (showSearch) {
            model.setSearchQuery(searchText)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (connection != null) "${connection.username}@${connection.host}:${connection.port}" else "Terminal",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.weight(1f))
            Row {
                IconButton(onClick = { viewModel.clearTerminal() }) {
                    Icon(painter = painterResource(R.drawable.ic_delete_sweep), contentDescription = "Clear")
                }
                if (showSearch) {
                    IconButton(onClick = { showSearch = false; searchText = ""; model.clearSearch() }) {
                        Icon(painter = painterResource(R.drawable.ic_delete), contentDescription = "Close search")
                    }
                }
                if (isShellOpen) {
                    IconButton(onClick = { viewModel.closeShell(connId); isShellOpen = false; shellStarted = false }) {
                        Icon(painter = painterResource(R.drawable.ic_link_off), contentDescription = "Disconnect shell")
                    }
                }
            }
        }
        Divider()

        // Search overlay
        if (showSearch) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Search",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { })
                )
                Spacer(modifier = Modifier.width(4.dp))
                if (model.searchMatches.isNotEmpty()) {
                    Text(
                        text = "${model.searchCurrentIndex + 1}/${model.searchMatches.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { model.searchPrevious() }) {
                    Icon(painter = painterResource(R.drawable.ic_arrow_upward), contentDescription = "Previous match")
                }
                IconButton(onClick = { model.searchNext() }) {
                    Icon(painter = painterResource(R.drawable.ic_arrow_downward), contentDescription = "Next match")
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .padding(8.dp)
        ) {
            items(
                items = screen,
                key = { row -> row.hashCode() }
            ) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    row.forEachIndexed { index, cell ->
                        Text(
                            text = cell.char.toString(),
                            style = TextStyle(
                                color = cell.foreground ?: Color(0xFF000000),
                                fontWeight = if (cell.bold) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                letterSpacing = 0.2.sp
                            )
                        )
                    }
                }
            }
        }

        // Command input row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .background(MaterialTheme.colorScheme.surface),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "› ",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (commandText.isNotEmpty() && viewModel.isShellOpen(connId)) {
                        viewModel.sendShellInput(connId, commandText + "\n")
                        commandText = ""
                        keyboardController?.hide()
                    }
                }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF1E293B),
                    unfocusedContainerColor = Color(0xFF1E293B),
                    focusedTextColor = Color(0xFFFFFFFF),
                    unfocusedTextColor = Color(0xFFFFFFFF)
                ),
                enabled = viewModel.isShellOpen(connId)
            )
        }

        // Shortcut toolbar
        if (viewModel.isShellOpen(connId)) {
            ShortcutToolbar(
                onSendKey = { key ->
                    viewModel.sendShellInput(connId, key)
                }
            )
        }
    }
}

@Composable
private fun ShortcutToolbar(onSendKey: (String) -> Unit) {
    val keys = listOf(
        "CTRL" to "\u0003",
        "ALT" to "\u001B",
        "ESC" to "\u001B",
        "TAB" to "\t",
        "UP" to "\u001B[A",
        "DOWN" to "\u001B[B",
        "LEFT" to "\u001B[D",
        "RIGHT" to "\u001B[C",
        "CLEAR" to "clear\n"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Text(
            text = "Shortcuts",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            keys.forEach { (label, key) ->
                Button(
                    onClick = { onSendKey(key) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
