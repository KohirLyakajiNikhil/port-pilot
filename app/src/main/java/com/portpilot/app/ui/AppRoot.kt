package com.portpilot.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.PendingHostKey
import com.portpilot.app.terminal.TerminalScreen
import com.portpilot.app.ui.MultiServerScreen
enum class AppScreen {
    Connections, Terminal, Stats, SFTP, Tunnels, Settings, Snippets, MultiServer, Docker, Lock, Backup
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val viewModel: AppViewModel = viewModel()
    var selectedScreen by rememberSaveable { mutableStateOf(AppScreen.Connections) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingConnection by remember { mutableStateOf<Connection?>(null) }

    val connections by viewModel.connections.collectAsState()
    val selectedConnection by viewModel.selectedConnection.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val pendingHostKey by viewModel.pendingHostKey.collectAsState()

    val connectedConn = connections.firstOrNull { it.id == selectedConnection?.id && it.isConnected }
        ?: connections.firstOrNull { it.isConnected }

    fun closeEditor() {
        editorOpen = false
        editingConnection = null
    }

    BackHandler(enabled = editorOpen) { closeEditor() }

    Scaffold(
        topBar = {
            PortPilotTopBar(
                title = when (selectedScreen) {
                    AppScreen.Connections -> "Hosts"
                    AppScreen.Terminal -> "Terminal"
                    AppScreen.Stats -> "Monitor"
                    AppScreen.SFTP -> "Files"
                    AppScreen.Tunnels -> "Tunnels"
                    AppScreen.Settings -> "Settings"
                    AppScreen.Snippets -> "Snippets"
                    AppScreen.MultiServer -> "Multi-Server"
                    AppScreen.Docker -> "Docker / K8s"
                    AppScreen.Lock -> "Session Lock"
                    AppScreen.Backup -> "Backup"
                },
                connectedConnection = connectedConn,
                onConnectionClick = {
                    closeEditor()
                    if (connectedConn != null) selectedScreen = AppScreen.Terminal
                },
                onAdd = {
                    selectedScreen = AppScreen.Connections
                    editingConnection = null
                    editorOpen = true
                },
                showAddAction = !editorOpen
            )
        },
        bottomBar = {
            PortPilotBottomNav(
                selectedScreen = selectedScreen,
                onScreenClick = { screen ->
                    selectedScreen = screen
                    closeEditor()
                }
            )
        },
        floatingActionButton = {
            if (selectedScreen == AppScreen.Connections && !editorOpen) {
                FloatingActionButton(
                    onClick = {
                        editingConnection = null
                        editorOpen = true
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = "Add connection"
                    )
                }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        if (editorOpen) {
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                AddConnectionScreen(
                    viewModel = viewModel,
                    initialConnection = editingConnection,
                    onCancel = { closeEditor() },
                    onSave = { connection ->
                        viewModel.saveConnection(connection)
                        closeEditor()
                    }
                )
            }
        } else {
            when (selectedScreen) {
                AppScreen.Connections -> ConnectionsScreen(
                    connections = connections,
                    isLoading = isLoading,
                    onConnect = { conn -> viewModel.connect(conn) },
                    onDisconnect = { conn -> viewModel.disconnect(conn.id) },
                    onEdit = { conn ->
                        editingConnection = conn
                        editorOpen = true
                    },
                    onDelete = { id -> viewModel.deleteConnection(id) },
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Terminal -> TerminalScreen(
                    connection = selectedConnection,
                    isConnected = viewModel.isConnected(selectedConnection?.id ?: ""),
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Stats -> ServerStatsScreen(
                    connection = selectedConnection,
                    isConnected = viewModel.isConnected(selectedConnection?.id ?: ""),
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.SFTP -> SftpScreen(
                    connection = selectedConnection,
                    isConnected = viewModel.isConnected(selectedConnection?.id ?: ""),
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Tunnels -> TunnelScreen(
                    connection = selectedConnection,
                    isConnected = viewModel.isConnected(selectedConnection?.id ?: ""),
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Settings -> SettingsScreen(
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Snippets -> SnippetsScreen(
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.MultiServer -> MultiServerScreen(
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Docker -> DockerScreen(
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Lock -> LockScreen(
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )

                AppScreen.Backup -> BackupScreen(
                    viewModel = viewModel,
                    modifier = Modifier.padding(padding)
                )
            }
        }
    }

    pendingHostKey?.let { pending ->
        HostKeyDialog(
            pending = pending,
            onTrust = { viewModel.trustPendingHostKey() },
            onDismiss = { viewModel.dismissPendingHostKey() }
        )
    }
}

@Composable
private fun HostKeyDialog(
    pending: PendingHostKey,
    onTrust: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(if (pending.isChanged) R.drawable.ic_error else R.drawable.ic_key),
                contentDescription = null,
                tint = if (pending.isChanged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(if (pending.isChanged) "Host key changed" else "Trust this server?")
        },
        text = {
            Column {
                Text(
                    text = if (pending.isChanged) {
                        "The server presented a different host key than the one previously trusted. " +
                            "This can mean the server was reinstalled, or that someone is intercepting the connection. " +
                            "Only replace the saved key if you know why it changed."
                    } else {
                        "This is the first connection to this server. Compare the fingerprint with the one shown " +
                            "on your server or provider console before trusting it. Port Pilot will remember this key " +
                            "and warn you if it ever changes."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "${pending.host}:${pending.port}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = pending.keyType,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "SHA-256 fingerprint",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SelectionContainer {
                    Text(
                        text = pending.fingerprint,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
                if (pending.knownFingerprint != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Previously trusted fingerprint",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SelectionContainer {
                        Text(
                            text = pending.knownFingerprint,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onTrust,
                colors = if (pending.isChanged) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text(if (pending.isChanged) "Replace Key & Connect" else "Trust & Connect")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortPilotTopBar(
    title: String,
    connectedConnection: Connection?,
    onConnectionClick: () -> Unit,
    onAdd: () -> Unit,
    showAddAction: Boolean = true
) {
    TopAppBar(
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        ),
        navigationIcon = {
            if (connectedConnection != null) {
                IconButton(onClick = onConnectionClick) {
                    Icon(
                        painter = painterResource(R.drawable.ic_link),
                        contentDescription = "Active connection: ${connectedConnection.name}",
                        tint = MaterialTheme.colorScheme.success
                    )
                }
            }
        },
        actions = {
            if (showAddAction) {
                IconButton(onClick = onAdd) {
                    Icon(painter = painterResource(R.drawable.ic_add), contentDescription = "Add connection")
                }
            }
        }
    )
}

@Composable
fun PortPilotBottomNav(
    selectedScreen: AppScreen,
    onScreenClick: (AppScreen) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        val itemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        )

        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_home), contentDescription = "Hosts") },
            label = { NavLabel("Hosts") },
            selected = selectedScreen == AppScreen.Connections,
            onClick = { onScreenClick(AppScreen.Connections) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_terminal), contentDescription = "Terminal") },
            label = { NavLabel("Terminal") },
            selected = selectedScreen == AppScreen.Terminal,
            onClick = { onScreenClick(AppScreen.Terminal) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_bar_chart), contentDescription = "Monitor") },
            label = { NavLabel("Monitor") },
            selected = selectedScreen == AppScreen.Stats,
            onClick = { onScreenClick(AppScreen.Stats) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_folder), contentDescription = "Files") },
            label = { NavLabel("Files") },
            selected = selectedScreen == AppScreen.SFTP,
            onClick = { onScreenClick(AppScreen.SFTP) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_alt_route), contentDescription = "Tunnels") },
            label = { NavLabel("Tunnels") },
            selected = selectedScreen == AppScreen.Tunnels,
            onClick = { onScreenClick(AppScreen.Tunnels) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_settings), contentDescription = "Settings") },
            label = { NavLabel("Settings") },
            selected = selectedScreen == AppScreen.Settings,
            onClick = { onScreenClick(AppScreen.Settings) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_insert_drive_file), contentDescription = "Snippets") },
            label = { NavLabel("Snippets") },
            selected = selectedScreen == AppScreen.Snippets,
            onClick = { onScreenClick(AppScreen.Snippets) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_refresh), contentDescription = "Multi-Server") },
            label = { NavLabel("Multi-Server") },
            selected = selectedScreen == AppScreen.MultiServer,
            onClick = { onScreenClick(AppScreen.MultiServer) },
            colors = itemColors
        )
    }
}

@Composable
private fun NavLabel(text: String) {
    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center
    )
}

@Composable
fun ConnectionsScreen(
    connections: List<Connection>,
    isLoading: Boolean,
    onConnect: (Connection) -> Unit,
    onDisconnect: (Connection) -> Unit,
    onEdit: (Connection) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var deleteTarget by remember { mutableStateOf<Connection?>(null) }

    if (connections.isEmpty() && isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        if (connections.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(48.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_cloud_off),
                        contentDescription = "No hosts",
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No hosts yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tap the + button to add your first SSH host.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        items(items = connections, key = { it.id }) { connection ->
            val isConnected = connection.isConnected
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isConnected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = if (isConnected) 3.dp else 1.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = connection.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            painter = painterResource(
                                if (isConnected) R.drawable.ic_check_circle else R.drawable.ic_circle
                            ),
                            contentDescription = if (isConnected) "Connected" else "Disconnected",
                            tint = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${connection.username}@${connection.host}:${connection.port}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (connection.authMethod == Connection.AuthMethod.SSH_KEY) "SSH key" else "Password",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isConnected) {
                            Button(
                                onClick = { onDisconnect(connection) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            ) {
                                Text("Disconnect")
                            }
                        } else {
                            Button(onClick = { onConnect(connection) }) {
                                Text("Connect")
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = { onEdit(connection) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_edit),
                                contentDescription = "Edit ${connection.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { deleteTarget = connection }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = "Delete ${connection.name}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${target.name}?") },
            text = {
                Text(
                    if (target.isConnected) {
                        "This host is currently connected. Deleting it will disconnect the session and remove its saved details and credentials from this device."
                    } else {
                        "This removes the saved host and its credentials from this device."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        onDelete(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
