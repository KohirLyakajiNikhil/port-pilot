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

    val connId = connection?.id ?: ""

    // Feed incoming SSH output through the ANSI parser into the terminal model.
    LaunchedEffect(shellOutput) {
        val output = shellOutput
        if (output != null) {
            output.forEach { ch ->
                parser.feed(ch, model)
            }
            viewModel.appendShellOutput(null) // consume
        }
    }

    // Start shell when a connection becomes available.
    LaunchedEffect(connId, isConnected) {
        if (isConnected && connection != null && !viewModel.isShellOpen(connId)) {
            viewModel.startShell(connId) { output ->
                viewModel.appendShellOutput(output)
            }
            isShellOpen = true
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
                if (isShellOpen) {
                    IconButton(onClick = { viewModel.closeShell(connId); isShellOpen = false }) {
                        Icon(painter = painterResource(R.drawable.ic_link_off), contentDescription = "Disconnect shell")
                    }
                }
            }
        }
        Divider()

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
                    row.forEach { cell ->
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
    }
}
