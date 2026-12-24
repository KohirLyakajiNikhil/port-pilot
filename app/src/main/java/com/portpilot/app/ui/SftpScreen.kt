package com.portpilot.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.Connection
import com.portpilot.app.data.SftpFile

@Composable
fun SftpScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    var currentPath by remember { mutableStateOf("/") }
    var files by remember { mutableStateOf(listOf<SftpFile>()) }
    var isLoading by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SFTP File Browser",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextField(
                value = currentPath,
                onValueChange = { currentPath = it },
                singleLine = true,
                modifier = Modifier.width(200.dp),
                label = { Text("Path") }
            )
        }

        Divider()

        if (connection == null || !isConnected) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOff,
                    contentDescription = "Not connected",
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Connect to a server to browse files",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }

        // File list
        if (files.isEmpty() && !isLoading) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = "Empty",
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "No files in ${currentPath}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(8.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        IconButton(onClick = { currentPath = currentPath.let { if (it == "/") "/" else it.substringBeforeLast("/").let { if (it.isEmpty()) "/" else it } } }) {
                            Icon(imageVector = Icons.Default.ArrowUpward, contentDescription = "Parent")
                        }
                        Text(
                            text = currentPath,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Divider()
                }
                items(items = files) { file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { /* navigate into directory */ }
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (file.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (file.isDirectory) "Folder" else "${file.size} bytes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5)
                        )
                    }
                    Divider()
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Action buttons
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.End
        ) {
            Button(onClick = { /* Upload */ }) {
                Text("Upload")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = { /* Download */ }) {
                Text("Download")
            }
        }
    }
}
