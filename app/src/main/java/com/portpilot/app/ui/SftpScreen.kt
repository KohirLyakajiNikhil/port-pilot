package com.portpilot.app.ui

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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import java.text.DateFormat
import java.util.Date

@Composable
fun SftpScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.sftpState.collectAsState()
    var pathDraft by remember { mutableStateOf(state.path) }

    // Keep the draft in sync with the ViewModel path.
    LaunchedEffect(state.path) {
        pathDraft = state.path
    }

    // Only auto-refresh when there is a live connection. When disconnected,
    // we show a clean empty state and never call refreshSftp.
    LaunchedEffect(connection?.id, isConnected) {
        if (isConnected && connection != null) {
            viewModel.refreshSftp(state.path)
        }
    }

    fun submitPath() {
        viewModel.refreshSftp(pathDraft.ifBlank { "/"})
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SFTP File Browser",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider()

        // --- Not connected: show a clean empty state, never attempt SFTP ---
        if (connection == null || !isConnected) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                EmptySftpState("Connect to a server to browse files")
            }
            return@Column
        }

        // --- Connected: show the file browser ---
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = pathDraft,
                onValueChange = { pathDraft = it },
                singleLine = true,
                label = { Text("Path") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submitPath() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(onClick = { submitPath() }) {
                Icon(painter = painterResource(R.drawable.ic_refresh), contentDescription = "Refresh")
            }
            IconButton(onClick = {
                val parent = parentOf(state.path)
                pathDraft = parent
                viewModel.refreshSftp(parent)
            }) {
                Icon(painter = painterResource(R.drawable.ic_arrow_upward), contentDescription = "Parent directory")
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            when {
                state.isLoading && state.files.isEmpty() -> {
                    CircularProgressIndicator()
                }

                state.error != null -> {
                    SftpErrorState(
                        message = state.error ?: "Could not list files",
                        onRetry = {
                            val p = state.path.ifBlank { "/"}
                            viewModel.refreshSftp(p)
                        }
                    )
                }

                state.files.isEmpty() -> {
                    EmptySftpState("No files in ${state.path.ifBlank { "/" }}")
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = state.files,
                            key = { file -> "${file.path}|${file.name}" }
                        ) { file ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = file.isDirectory) {
                                        if (file.isDirectory) {
                                            val p = file.path.ifBlank { "/"}
                                            pathDraft = p
                                            viewModel.refreshSftp(p)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (file.isDirectory) R.drawable.ic_folder else R.drawable.ic_insert_drive_file
                                    ),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    tint = if (file.isDirectory) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val details = buildString {
                                        append(if (file.isDirectory) "Folder" else formatSize(file.size))
                                        if (file.modifiedAt > 0) {
                                            append(" · ")
                                            append(formatTimestamp(file.modifiedAt))
                                        }
                                    }
                                    Text(
                                        text = details,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySftpState(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_folder_off),
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SftpErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_error_outline),
            contentDescription = "SFTP error",
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) {
            Text("Retry")
        }
    }
}

private fun parentOf(path: String): String {
    val normalized = path.trim().trimEnd('/').ifBlank { "/" }
    if (normalized == "/") return "/"
    val index = normalized.lastIndexOf('/')
    return if (index <= 0) "/" else normalized.substring(0, index)
}

private fun formatTimestamp(millis: Long): String =
    runCatching { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis)) }
        .getOrDefault("")

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}
