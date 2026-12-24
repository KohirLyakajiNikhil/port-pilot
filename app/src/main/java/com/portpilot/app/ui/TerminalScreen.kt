package com.portpilot.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.Connection
import kotlinx.coroutines.launch

@Composable
fun TerminalScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    var output by remember { mutableStateOf(listOf<String>()) }
    var command by remember { mutableStateOf("") }
    var isCommandSending by remember { mutableStateOf(false) }
    val scrollState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // Show keyboard automatically when terminal opens
    LaunchedEffect(Unit, isConnected) {
        if (isConnected && keyboardController != null) {
            keyboardController.show()
        }
        focusRequester.requestFocus()
    }

    // Auto-scroll to bottom when new output arrives
    LaunchedEffect(output.size) {
        scrollState.scrollToItem(output.lastIndex)
    }

    // Send command function
    fun sendCommand() {
        if (!isConnected || command.isBlank() || isCommandSending) return

        val cmd = command.trim()
        command = ""  // Clear input but keep focus

        isCommandSending = true
        viewModel.executeCommand(cmd) { result ->
            output = output + listOf("$ ", cmd, result)
            isCommandSending = false
            // Keep keyboard open and focus on input after sending
            if (keyboardController != null) {
                keyboardController.show()
            }
            focusRequester.requestFocus()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Terminal output area
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(16.dp)
                .background(Color(0xFF0F172A))
                .clip(RoundedCornerShape(12.dp)),
            state = scrollState
        ) {
            itemsIndexed(items = output) { index, line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFE2E8F0),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Command input area - keyboard stays detached/always visible
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .background(Color(0xFF1E293B))
                .clip(RoundedCornerShape(12.dp)),
            elevation = 2.dp
        ) {
            Row(modifier = Modifier.padding(8.dp).fillMaxWidth()) {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    onImeActionPerformed = { sendCommand() },
                    label = { Text("Command") },
                    placeholder = { Text("Type a command...") },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color(0xFFF8FAFC)),
                    colors = TextFieldDefaults.outlinedTextFieldColors(
                        focusedContainerColor = Color(0xFF334155),
                        unfocusedContainerColor = Color(0xFF1E293B),
                        cursorColor = Color(0xFF22D3EE)
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = { sendCommand() },
                    enabled = isConnected && !isCommandSending
                ) {
                    Icon(
                        imageVector = if (isCommandSending) Icons.Default.HourglassEmpty else Icons.Default.Send,
                        contentDescription = "Send",
                        tint = if (isConnected && !isCommandSending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Connection status bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val statusColor = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.error
            val statusText = if (isConnected) "● Connected" else "● Disconnected"
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor
            )
            Spacer(modifier = Modifier.weight(1f))
            if (connection != null) {
                Text(
                    text = "${connection.username}@${connection.host}:${connection.port}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(onClick = {
                if (isConnected) {
                    viewModel.disconnect()
                }
            }) {
                Icon(
                    imageVector = if (isConnected) Icons.Default.LinkOff else Icons.Default.Link,
                    contentDescription = "Toggle connection",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
