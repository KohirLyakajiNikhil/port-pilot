package com.portpilot.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.MultiServerExecution
import com.portpilot.app.data.MultiServerResult

@Composable
fun MultiServerScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val connections by viewModel.connections.collectAsState()
    val executions by viewModel.multiServerExecutions.collectAsState()
    var commandText by remember { mutableStateOf("") }
    var selectedServers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showExecutionDialog by remember { mutableStateOf(false) }
    var execTarget by remember { mutableStateOf<MultiServerExecution?>(null) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Multi-Server Execution",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(16.dp))

        // Command input
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Command to execute on all selected servers") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (commandText.isNotBlank() && selectedServers.isNotEmpty()) {
                        viewModel.executeMultiServer(commandText, selectedServers.toList())
                        commandText = ""
                        selectedServers = emptySet()
                    }
                }),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    if (commandText.isNotBlank() && selectedServers.isNotEmpty()) {
                        viewModel.executeMultiServer(commandText, selectedServers.toList())
                        commandText = ""
                        selectedServers = emptySet()
                    }
                },
                enabled = commandText.isNotBlank() && selectedServers.isNotEmpty()
            ) {
                Text("Execute on Selected")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Server selection
        Text(
            text = "Select Servers (${selectedServers.size} of ${connections.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxWidth().height(200.dp)
        ) {
            items(connections) { conn ->
                val isSelected = selectedServers.contains(conn.id)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedServers = if (selectedServers.contains(conn.id)) {
                                selectedServers - conn.id
                            } else {
                                selectedServers + conn.id
                            }
                        }
                        .padding(vertical = 8.dp, horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { checked ->
                            selectedServers = if (checked) {
                                selectedServers + conn.id
                            } else {
                                selectedServers - conn.id
                            }
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = conn.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${conn.username}@${conn.host}:${conn.port}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        painter = painterResource(
                            if (connectionManagerIsConnected(viewModel, conn.id)) R.drawable.ic_check_circle else R.drawable.ic_circle
                        ),
                        contentDescription = null,
                        tint = if (connectionManagerIsConnected(viewModel, conn.id)) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Execution history
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Execution History",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (executions.isNotEmpty()) {
                TextButton(onClick = { showClearHistoryDialog = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete_sweep),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (executions.isEmpty()) {
            Text(
                text = "No executions yet. Run a command on selected servers.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                items(executions) { exec ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = exec.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = exec.status.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when (exec.status) {
                                        MultiServerExecution.MultiServerStatus.COMPLETED -> MaterialTheme.colorScheme.success
                                        MultiServerExecution.MultiServerStatus.FAILED -> MaterialTheme.colorScheme.error
                                        MultiServerExecution.MultiServerStatus.RUNNING -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Text(
                                text = exec.command,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (exec.results.isEmpty() && exec.status == MultiServerExecution.MultiServerStatus.RUNNING) {
                                Text(
                                    text = "Running…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(modifier = Modifier.fillMaxWidth()) {
                                exec.results.forEachIndexed { index, result ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = result.serverName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.width(120.dp)
                                        )
                                        Text(
                                            text = if (result.success) "✓ Exit: ${result.exitCode}" else "✗ Exit: ${result.exitCode}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                            ),
                                            color = if (result.success) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        text = result.output.take(4000),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                                    )
                                    if (index < exec.results.lastIndex) {
                                        HorizontalDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Execution dialog
        if (showExecutionDialog && execTarget != null) {
            ExecutionDialog(
                exec = execTarget!!,
                onDismiss = { showExecutionDialog = false; execTarget = null }
            )
        }

        if (showClearHistoryDialog) {
            AlertDialog(
                onDismissRequest = { showClearHistoryDialog = false },
                title = { Text("Clear execution history?") },
                text = {
                    Text(
                        "This removes all ${executions.size} saved multi-server run(s) from this device. " +
                            "Running commands are not stopped."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.clearMultiServerExecutions()
                            showClearHistoryDialog = false
                            Toast.makeText(context, "Execution history cleared", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Clear all", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearHistoryDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun connectionManagerIsConnected(viewModel: AppViewModel, connectionId: String): Boolean {
    return viewModel.isConnected(connectionId)
}

@Composable
private fun ExecutionDialog(
    exec: MultiServerExecution,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Execution: ${exec.name}") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Status: ${exec.status.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Command: ${exec.command}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                exec.results.forEach { result ->
                    Text(
                        text = "${result.serverName}: ${if (result.success) "✓" else "✗"} Exit: ${result.exitCode}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
