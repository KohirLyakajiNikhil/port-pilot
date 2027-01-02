package com.portpilot.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontFamily
import com.portpilot.app.data.DockerContainer
import com.portpilot.app.data.DockerImage
import com.portpilot.app.data.DockerOperationResult

/**
 * Docker containers/images on the currently selected (connected) server.
 *
 * Note: no early returns from composable lambdas here — an early
 * `return@Column` corrupts Compose group accounting on recomposition and
 * crashes with IndexOutOfBoundsException. Structure is plain if/else.
 */
@Composable
fun DockerScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val selectedState = viewModel.selectedConnection.collectAsState()
    val connections by viewModel.connections.collectAsState()
    val selected = selectedState.value
    val isConnected = selected != null && connections.any { it.id == selected.id && it.isConnected }
    val containers by viewModel.dockerContainers.collectAsState()
    val images by viewModel.dockerImages.collectAsState()
    val dockerBusy by viewModel.dockerBusy.collectAsState()
    val dockerResult by viewModel.dockerResult.collectAsState()

    // Auto-dismiss the last operation banner after a while.
    LaunchedEffect(dockerResult) {
        if (dockerResult != null) {
            delay(8000)
            viewModel.clearDockerResult()
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Docker",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(16.dp))

        val conn = selected
        if (conn == null || !isConnected) {
            Text(
                text = "Connect to a server to manage Docker containers",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            var confirmTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
            confirmTarget?.let { (command, label) ->
                AlertDialog(
                    onDismissRequest = { confirmTarget = null },
                    title = { Text(label) },
                    text = { Text("This runs `$command` on ${conn.host}. This cannot be undone.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmTarget = null
                                viewModel.executeDockerCommand(conn.id, command)
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Run") }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmTarget = null }) { Text("Cancel") }
                    }
                )
            }
            DockerContent(
                viewModel = viewModel,
                connectionId = conn.id,
                containers = containers,
                images = images,
                busy = dockerBusy,
                result = dockerResult,
                onConfirmDestructive = { command, label -> confirmTarget = command to label }
            )
        }
    }
}

@Composable
private fun DockerContent(
    viewModel: AppViewModel,
    connectionId: String,
    containers: List<DockerContainer>,
    images: List<DockerImage>,
    busy: Boolean,
    result: DockerOperationResult?,
    onConfirmDestructive: (command: String, label: String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Running command on the server…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        result?.let { res ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (res.success) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (res.success) "Success" else "Command failed",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (res.success) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                    if (res.output.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = res.output,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (res.success) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { viewModel.refreshDockerContainers(connectionId) },
                enabled = true
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = "Refresh containers"
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { viewModel.refreshDockerImages(connectionId) },
                enabled = true
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = "Refresh images"
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Button(
                onClick = { viewModel.executeDockerCommand(connectionId, "docker ps -a && docker images") },
                enabled = true
            ) {
                Text("Refresh All")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Containers section
        Text(
            text = "Containers (${containers.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (containers.isEmpty()) {
            Text(
                text = "No containers found",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false)
            ) {
                items(containers) { container ->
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
                                    text = container.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = container.status,
                                    style = MaterialTheme.typography.bodySmall,
                                    // docker's Status column says "Up 2 minutes" for
                                    // running containers — it never says "running".
                                    color = if (container.status.startsWith("Up")) {
                                        MaterialTheme.colorScheme.success
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Text(
                                text = container.image,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isRunning = container.status.startsWith("Up")
                                Button(
                                    onClick = { viewModel.executeDockerCommand(connectionId, "docker start ${container.id}") },
                                    enabled = !busy && !isRunning
                                ) {
                                    Text("Start")
                                }
                                Button(
                                    onClick = { viewModel.executeDockerCommand(connectionId, "docker stop ${container.id}") },
                                    enabled = !busy && isRunning
                                ) {
                                    Text("Stop")
                                }
                                Button(
                                    onClick = {
                                        if (isRunning) {
                                            // `docker rm` refuses running containers; the
                                            // running variant must use -f.
                                            onConfirmDestructive(
                                                "docker rm -f ${container.id}",
                                                "Force remove running container ${container.name}?"
                                            )
                                        } else {
                                            onConfirmDestructive(
                                                "docker rm ${container.id}",
                                                "Remove container ${container.name}?"
                                            )
                                        }
                                    },
                                    enabled = !busy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                ) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Images section
        Text(
            text = "Images (${images.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (images.isEmpty()) {
            Text(
                text = "No images found",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false)
            ) {
                items(images) { image ->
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
                                    text = "${image.repository}:${image.tag}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatSize(image.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onConfirmDestructive(
                                        "docker rmi ${image.id}",
                                        "Remove image ${image.repository}:${image.tag}?"
                                    )
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            ) {
                                Text("Remove Image")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}
