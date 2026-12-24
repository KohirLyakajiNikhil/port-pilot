package com.portpilot.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionStatus
import kotlinx.coroutines.launch
import androidx.lifecycle.viewmodel.compose.viewModel

enum class AppScreen {
    Connections, Terminal, Stats, SFTP, Tunnels
}

@Composable
fun AppRoot() {
    val viewModel: AppViewModel = viewModel()
    var selectedScreen by remember { mutableStateOf(AppScreen.Connections) }
    var showAddConnection by remember { mutableStateOf(false) }
    var navStack by remember { mutableStateOf<List<AppScreen>>(listOf(AppScreen.Connections)) }

    val status by viewModel.status.collectAsState()
    val selectedConnection = viewModel.selectedConnection.value

    // Show connection status banner
    val isConnecting = status?.status == "connecting"
    val connectedConn = viewModel.connections.value.firstOrNull { it.isConnected }

    Scaffold(
        topBar = {
            PortPilotTopBar(
                title = when (selectedScreen) {
                    AppScreen.Connections -> "Connections"
                    AppScreen.Terminal -> "Terminal"
                    AppScreen.Stats -> "Server Stats"
                    AppScreen.SFTP -> "SFTP"
                    AppScreen.Tunnels -> "Tunnels"
                },
                connectedConnection = connectedConn,
                onConnectionClick = {
                    if (connectedConn != null) {
                        navStack = listOf(AppScreen.Terminal)
                        selectedScreen = AppScreen.Terminal
                    }
                },
                onAdd = { showAddConnection = true },
                onMenuClick = {},
            )
        },
        bottomBar = {
            PortPilotBottomNav(
                selectedScreen = selectedScreen,
                onScreenClick = { screen ->
                    selectedScreen = screen
                    navStack = listOf(screen)
                }
            )
        },
        floatingActionButton = if (selectedScreen == AppScreen.Connections && !showAddConnection) {
            FloatingActionButton(
                onClick = { showAddConnection = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Add connection")
            }
        } else null,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        if (showAddConnection) {
            AddConnectionScreen(
                onCancel = { showAddConnection = false },
                onSave = { connection ->
                    viewModel.saveConnection(connection)
                    showAddConnection = false
                }
            )
        } else {
            when (selectedScreen) {
                AppScreen.Connections -> ConnectionsScreen(
                    connections = viewModel.connections.value,
                    onConnect = { conn -> viewModel.connect(conn) },
                    onDisconnect = { viewModel.disconnect() },
                    onSelect = { conn -> viewModel.selectConnection(conn) },
                    onDelete = { id -> viewModel.deleteConnection(id) },
                    onConnectionStatus = { status -> },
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
            }
        }
    }
}

@Composable
fun PortPilotTopBar(
    title: String,
    connectedConnection: Connection?,
    onConnectionClick: () -> Unit,
    onAdd: () -> Unit,
    onMenuClick: () -> Unit
) {
    TopAppBar(
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        colors = TopAppBarDefaults.smallTopAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        actions = {
            IconButton(onClick = onAdd) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Add")
            }
        },
        navigation = {
            if (connectedConnection != null) {
                IconButton(onClick = onConnectionClick) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = "Active connection: ${connectedConnection.name}"
                    )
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
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3),
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        NavigationBarItem(
            icon = { Icon(imageVector = Icons.Default.Home, contentDescription = "Connections") },
            label = { Text("Connections") },
            selected = selectedScreen == AppScreen.Connections,
            onClick = { onScreenClick(AppScreen.Connections) }
        )
        NavigationBarItem(
            icon = { Icon(imageVector = Icons.Default.Terminal, contentDescription = "Terminal") },
            label = { Text("Terminal") },
            selected = selectedScreen == AppScreen.Terminal,
            onClick = { onScreenClick(AppScreen.Terminal) }
        )
        NavigationBarItem(
            icon = { Icon(imageVector = Icons.Default.BarChart, contentDescription = "Stats") },
            label = { Text("Stats") },
            selected = selectedScreen == AppScreen.Stats,
            onClick = { onScreenClick(AppScreen.Stats) }
        )
        NavigationBarItem(
            icon = { Icon(imageVector = Icons.Default.Folder, contentDescription = "SFTP") },
            label = { Text("SFTP") },
            selected = selectedScreen == AppScreen.SFTP,
            onClick = { onScreenClick(AppScreen.SFTP) }
        )
        NavigationBarItem(
            icon = { Icon(imageVector = Icons.Default.AltRoute, contentDescription = "Tunnels") },
            label = { Text("Tunnels") },
            selected = selectedScreen == AppScreen.Tunnels,
            onClick = { onScreenClick(AppScreen.Tunnels) }
        )
    }
}

@Composable
fun ConnectionsScreen(
    connections: List<Connection>,
    onConnect: (Connection) -> Unit,
    onDisconnect: () -> Unit,
    onSelect: (Connection) -> Unit,
    onDelete: (String) -> Unit,
    onConnectionStatus: (ConnectionStatus) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        items(items = connections) { connection ->
            val isConnected = connection.isConnected
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clickable { onSelect(connection) },
                elevation = if (isConnected) 4.dp else 2.dp,
                containerColor = if (isConnected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3) else MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = connection.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        val statusColor = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.outline
                        Icon(
                            imageVector = if (isConnected) Icons.Default.CheckCircle else Icons.Default.Circle,
                            contentDescription = "Status",
                            tint = statusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${connection.username}@${connection.host}:${connection.port}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        if (isConnected) {
                            Button(
                                onClick = { onDisconnect() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Disconnect")
                            }
                        } else {
                            Button(
                                onClick = { onConnect(connection) },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text("Connect")
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDelete(connection.id) }) {
                            Icon(imageVector = Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (connections.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudOff,
                        contentDescription = "No connections",
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No connections yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Add your first SSH connection to get started",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6)
                    )
                }
            }
        }
    }
}
