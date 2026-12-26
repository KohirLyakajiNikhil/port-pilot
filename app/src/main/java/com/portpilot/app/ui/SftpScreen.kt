package com.portpilot.app.ui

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.SftpFile
import com.portpilot.app.data.TransferItem
import java.text.DateFormat
import java.util.Date

@Composable
fun SftpScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        // Guard against crashes when opened without an active SSH connection.
        // Use if/else (not early return) for Compose slot-table stability.
        if (connection == null || !isConnected) {
            EmptySftpState("Connect to a server to browse files")
        } else {
            val state by viewModel.sftpState.collectAsState()
            val transfers by viewModel.transferState.collectAsState()
            val currentPath = state.path.ifBlank { "/"}
            var pathDraft by remember { mutableStateOf(currentPath) }
            var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
            var isTransferDrawerOpen by remember { mutableStateOf(false) }
            var renameTarget by remember { mutableStateOf<SftpFile?>(null) }
            var renameDraft by remember { mutableStateOf("") }
            var showNewFolderDialog by remember { mutableStateOf(false) }
            var newFolderName by remember { mutableStateOf("") }

            LaunchedEffect(state.path) {
                pathDraft = state.path.ifBlank { "/"}
            }

            LaunchedEffect(connection?.id, isConnected) {
                if (isConnected && connection != null) {
                    viewModel.refreshSftp(state.path.ifBlank { "/"})
                }
            }

            fun submitPath() {
                viewModel.refreshSftp(pathDraft.ifBlank { "/"})
            }

            fun toggleSelection(file: SftpFile) {
                selectedFiles = if (selectedFiles.contains(file.path)) {
                    selectedFiles - file.path
                } else {
                    selectedFiles + file.path
                }
            }

            fun selectAll() {
                selectedFiles = state.files.map { it.path }.toSet()
            }

            fun clearSelection() {
                selectedFiles = emptySet()
            }

            fun getSelected(): List<SftpFile> {
                return state.files.filter { selectedFiles.contains(it.path) }
            }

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
            Divider()

            if (selectedFiles.isNotEmpty()) {
                Text(
                    text = "${selectedFiles.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = { selectAll() }) {
                    Icon(painter = painterResource(R.drawable.ic_check_circle), contentDescription = "Select all")
                }
                IconButton(onClick = { clearSelection() }) {
                    Icon(painter = painterResource(R.drawable.ic_delete_sweep), contentDescription = "Clear selection")
                }
                IconButton(onClick = {
                    val files = getSelected()
                    viewModel.deleteFiles(files.map { it.path }) { ok ->
                        if (ok) {
                            viewModel.refreshSftp(state.path.ifBlank { "/"})
                            clearSelection()
                        }
                    }
                }) {
                    Icon(painter = painterResource(R.drawable.ic_delete), contentDescription = "Delete selected")
                }
            } else {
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
                    val parent = parentOf(state.path.ifBlank { "/"})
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
                modifier = Modifier.weight(1f).fillMaxSize(),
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
                                val isSelected = selectedFiles.contains(file.path)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = file.isDirectory) {
                                            if (file.isDirectory) {
                                                val p = file.path.ifBlank { "/"}
                                                pathDraft = p
                                                viewModel.refreshSftp(p)
                                                selectedFiles = emptySet()
                                            } else {
                                                toggleSelection(file)
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (!file.isDirectory) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = { toggleSelection(file) },
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = MaterialTheme.colorScheme.primary,
                                                    uncheckedColor = MaterialTheme.colorScheme.surface
                                                )
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.size(24.dp))
                                        }

                                        Icon(
                                            painter = painterResource(
                                                if (file.isDirectory) R.drawable.ic_folder else R.drawable.ic_insert_drive_file
                                            ),
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp),
                                            tint = if (file.isDirectory) MaterialTheme.colorScheme.primary else if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
                                        if (isSelected) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_check_circle),
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        HorizontalDivider()
                                    }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .background(MaterialTheme.colorScheme.surface),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedFiles.isNotEmpty()) {
                        Button(
                            onClick = {
                                val files = state.files.filter { selectedFiles.contains(it.path) }
                                for (file in files) {
                                    val localPath = "/sdcard/Download/${file.name}"
                                    viewModel.downloadFile(file.path, localPath) { ok ->
                                        if (ok) {
                                            // File downloaded successfully
                                        }
                                    }
                                }
                                selectedFiles = emptySet()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text("Download ${selectedFiles.size}")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { showNewFolderDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Text("New Folder")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(onClick = {
                            val files = state.files.filter { selectedFiles.contains(it.path) }
                            if (files.size == 1) {
                                renameTarget = files.first()
                                renameDraft = renameTarget?.name ?: ""
                            }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_edit),
                                contentDescription = "Rename",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            val files = state.files.filter { selectedFiles.contains(it.path) }
                            if (files.isNotEmpty()) {
                                viewModel.deleteFiles(files.map { it.path }) { ok ->
                                    if (ok) {
                                        viewModel.refreshSftp(state.path.ifBlank { "/"})
                                        selectedFiles = emptySet()
                                    }
                                }
                            }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = "Delete selected",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = { submitPath() }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_refresh),
                                contentDescription = "Refresh",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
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
                            val parent = parentOf(state.path.ifBlank { "/"})
                            pathDraft = parent
                            viewModel.refreshSftp(parent)
                        }) {
                            Icon(painter = painterResource(R.drawable.ic_arrow_upward), contentDescription = "Parent directory")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { showNewFolderDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Text("New Folder")
                        }
                    }
                }

                if (showNewFolderDialog) {
                    NewFolderDialog(
                        onDismiss = { showNewFolderDialog = false; newFolderName = "" },
                        onCreate = { name ->
                            if (name.isNotBlank()) {
                                val newPath = "${state.path.ifBlank { "/"}}/$name".replace(Regex("//+"), "/")
                                viewModel.mkdir(newPath) { ok ->
                                    if (ok) {
                                        viewModel.refreshSftp(state.path)
                                        showNewFolderDialog = false
                                        newFolderName = ""
                                    }
                                }
                            }
                        },
                        folderName = newFolderName,
                        onFolderNameChange = { newFolderName = it }
                    )
                }

                if (renameTarget != null) {
                    RenameDialog(
                        file = renameTarget!!,
                        onDismiss = { renameTarget = null; renameDraft = "" },
                        onRename = { newName ->
                            if (newName.isNotBlank() && newName != renameTarget!!.name) {
                                val oldPath = renameTarget!!.path
                                val newPath = parentOf(oldPath) + "/" + newName
                                viewModel.renameFile(oldPath, newPath) { ok ->
                                    if (ok) {
                                        viewModel.refreshSftp(state.path)
                                        renameTarget = null
                                        renameDraft = ""
                                    }
                                }
                            }
                        },
                        newName = renameDraft,
                        onNewNameChange = { renameDraft = it }
                    )
                }

                if (isTransferDrawerOpen) {
                    TransferDrawer(
                        viewModel = viewModel,
                        onDismiss = { isTransferDrawerOpen = false },
                        transfers = transfers
                    )
                }
            }
        }
    }
}

@Composable
private fun NewFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    folderName: String,
    onFolderNameChange: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Folder") },
        text = {
            TextField(
                value = folderName,
                onValueChange = onFolderNameChange,
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onCreate(folderName) }) {
                Text("Create")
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
private fun RenameDialog(
    file: SftpFile,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    newName: String,
    onNewNameChange: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            Column {
                Text(
                    text = "Current: ${file.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = newName,
                    onValueChange = onNewNameChange,
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onRename(newName) }) {
                Text("Rename")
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
private fun TransferDrawer(
    viewModel: AppViewModel,
    onDismiss: () -> Unit,
    transfers: List<TransferItem>
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x80000000))
            .clickable(onClick = { onDismiss() })
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(24.dp)
                .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
                .width(320.dp)
                .clickable(onClick = { /* consume click to prevent dismiss */ })
        ) {
            Text(
                text = "Transfers",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (transfers.isEmpty()) {
                Text(
                    text = "No active transfers",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(transfers) { transfer ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = transfer.fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${transfer.direction} · ${transfer.progress}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            CircularProgressIndicator(
                                progress = transfer.progress / 100f,
                                modifier = Modifier.size(24.dp)
                            )
                            IconButton(onClick = { viewModel.cancelTransfer(transfer.id) }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = "Cancel",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onDismiss) {
                Text("Close")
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
