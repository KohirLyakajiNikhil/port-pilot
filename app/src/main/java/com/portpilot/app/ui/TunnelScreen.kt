package com.portpilot.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.Connection
import com.portpilot.app.data.Tunnel

@Composable
fun TunnelScreen(
    connection: Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    var localPort by remember { mutableStateOf("") }
    var remoteHost by remember { mutableStateOf("localhost") }
    var remotePort by remember { mutableStateOf("8080") }
    var tunnels by remember { mutableStateOf(listOf<Tunnel>()) }

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "Port Forwarding & Tunnels",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(16.dp)
        )

        if (connection == null || !isConnected) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.NetworkOff,
                    contentDescription = "Not connected",
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Connect to a server to set up tunnels",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Port forwarding allows you to securely access remote services through your SSH connection.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6),
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }

        // Add tunnel form
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .background(MaterialTheme.colorScheme.surface),
            elevation = 2.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Add New Tunnel",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth()) {
                    TextField(
                        value = localPort,
                        onValueChange = { localPort = it },
                        label = { Text("Local Port") },
                        keyboardOptions = androidx.compose.ui.text.input.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextField(
                        value = remoteHost,
                        onValueChange = { remoteHost = it },
                        label = { Text("Remote Host") },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextField(
                        value = remotePort,
                        onValueChange = { remotePort = it },
                        label = { Text("Remote Port") },
                        keyboardOptions = androidx.compose.ui.text.input.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = {
                            // Add tunnel logic would go here
                        },
                        enabled = localPort.isNotBlank() && remoteHost.isNotBlank() && remotePort.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text("Add Tunnel")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Active tunnels list
        Text(
            text = "Active Tunnels",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        if (tunnels.isEmpty()) {
            Text(
                text = "No active tunnels",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(8.dp)
            ) {
                items(items = tunnels) { tunnel ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        elevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "localhost:${tunnel.localPort} → ${tunnel.remoteHost}:${tunnel.remotePort}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (tunnel.isActive) "Active" else "Connecting...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (tunnel.isActive) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.warning
                                )
                            }
                            IconButton(onClick = { /* Remove tunnel */ }) {
                                Icon(imageVector = Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Info section
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3),
            elevation = 0.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "About Port Forwarding",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Local port forwarding creates a secure tunnel from your device to a remote host through the SSH connection. Traffic sent to the local port is forwarded to the specified remote host and port.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
