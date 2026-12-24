package com.portpilot.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val history by viewModel.terminalHistory.collectAsState()
    var command by remember { mutableStateOf("") }
    var isCommandSending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    fun sendCommand() {
        if (!isConnected || command.isBlank() || isCommandSending) return
        val cmd = command.trim()
        command = ""
        isCommandSending = true
        viewModel.executeCommand(cmd) {
            isCommandSending = false
        }
        // Keep focus + keyboard so the terminal stays "sticky" while typing.
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // When a connection becomes active, focus the prompt and raise the keyboard once.
    LaunchedEffect(isConnected) {
        if (isConnected) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    // Always keep the latest output in view.
    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) {
            listState.scrollToItem(history.lastIndex)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Terminal output area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F172A))
        ) {
            if (history.isEmpty()) {
                Text(
                    text = if (isConnected) {
                        "Connected. Type a command below and press send."
                    } else {
                        "Not connected. Connect to a server from the Connections tab."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF94A3B8),
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                ) {
                    itemsIndexed(history) { _, line ->
                        val lineColor = when {
                            line.startsWith("\$ ") -> Color(0xFF22D3EE)
                            line.startsWith("—") -> Color(0xFF94A3B8)
                            else -> Color(0xFFE2E8F0)
                        }
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = lineColor,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                        )
                    }
                }
            }
        }

        // Command input area
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Row(
                modifier = Modifier.padding(8.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendCommand() }),
                    placeholder = { Text("Type a command...", color = Color(0xFF94A3B8)) },
                    modifier = Modifier.weight(1f).focusRequester(focusRequester),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color(0xFFF8FAFC)),
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF334155),
                        unfocusedContainerColor = Color(0xFF1E293B),
                        disabledContainerColor = Color(0xFF1E293B),
                        focusedBorderColor = Color(0xFF22D3EE),
                        unfocusedBorderColor = Color(0xFF475569),
                        cursorColor = Color(0xFF22D3EE),
                        focusedTextColor = Color(0xFFF8FAFC),
                        unfocusedTextColor = Color(0xFFF8FAFC)
                    )
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = { sendCommand() },
                    enabled = isConnected && !isCommandSending
                ) {
                    Icon(
                        painter = painterResource(
                            if (isCommandSending) R.drawable.ic_hourglass_empty else R.drawable.ic_send
                        ),
                        contentDescription = "Send",
                        tint = if (isConnected && !isCommandSending) Color(0xFF22D3EE) else Color(0xFF64748B)
                    )
                }
            }
        }

        // Connection status bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isConnected) "● Connected" else "● Disconnected",
                style = MaterialTheme.typography.labelSmall,
                color = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.width(8.dp))
            if (connection != null) {
                Text(
                    text = "${connection.username}@${connection.host}:${connection.port}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            IconButton(
                onClick = { viewModel.clearTerminal() },
                enabled = history.isNotEmpty()
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete_sweep),
                    contentDescription = "Clear terminal",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    if (isConnected) {
                        viewModel.disconnect()
                    } else if (connection != null) {
                        viewModel.connect(connection)
                    }
                },
                enabled = connection != null
            ) {
                Icon(
                    painter = painterResource(
                        if (isConnected) R.drawable.ic_link_off else R.drawable.ic_link
                    ),
                    contentDescription = if (isConnected) "Disconnect" else "Connect",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
