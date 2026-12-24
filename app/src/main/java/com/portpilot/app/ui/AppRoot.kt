package com.portpilot.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection

enum class AppScreen {
    Connections, Terminal, Stats, SFTP, Tunnels
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val viewModel: AppViewModel = viewModel()
    var selectedScreen by remember { mutableStateOf(AppScreen.Connections) }
    var showAddConnection by remember { mutableStateOf(false) }

    val connections by viewModel.connections.collectAsState()
    val selectedConnection by viewModel.selectedConnection.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    val connectedConn = connections.firstOrNull { it.isConnected }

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
                    if (connectedConn != null) selectedScreen = AppScreen.Terminal
                },
                onAdd = {
                    selectedScreen = AppScreen.Connections
                    showAddConnection = true
                }
            )
        },
        bottomBar = {
            PortPilotBottomNav(
                selectedScreen = selectedScreen,
                onScreenClick = { screen ->
                    selectedScreen = screen
                    showAddConnection = false
                }
            )
        },
        floatingActionButton = {
            if (selectedScreen == AppScreen.Connections && !showAddConnection) {
                FloatingActionButton(
                    onClick = { showAddConnection = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(painter = painterResource(R.drawable.ic_add), contentDescription = "Add connection")
                }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        if (showAddConnection) {
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                AddConnectionScreen(
                    onCancel = { showAddConnection = false },
                    onSave = { connection ->
                        viewModel.saveConnection(connection)
                        showAddConnection = false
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
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortPilotTopBar(
    title: String,
    connectedConnection: Connection?,
    onConnectionClick: () -> Unit,
    onAdd: () -> Unit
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
            IconButton(onClick = onAdd) {
                Icon(painter = painterResource(R.drawable.ic_add), contentDescription = "Add connection")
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
            icon = { Icon(painter = painterResource(R.drawable.ic_home), contentDescription = "Connections") },
            label = { Text("Connections") },
            selected = selectedScreen == AppScreen.Connections,
            onClick = { onScreenClick(AppScreen.Connections) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_terminal), contentDescription = "Terminal") },
            label = { Text("Terminal") },
            selected = selectedScreen == AppScreen.Terminal,
            onClick = { onScreenClick(AppScreen.Terminal) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_bar_chart), contentDescription = "Stats") },
            label = { Text("Stats") },
            selected = selectedScreen == AppScreen.Stats,
            onClick = { onScreenClick(AppScreen.Stats) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_folder), contentDescription = "SFTP") },
            label = { Text("SFTP") },
            selected = selectedScreen == AppScreen.SFTP,
            onClick = { onScreenClick(AppScreen.SFTP) },
            colors = itemColors
        )
        NavigationBarItem(
            icon = { Icon(painter = painterResource(R.drawable.ic_alt_route), contentDescription = "Tunnels") },
            label = { Text("Tunnels") },
            selected = selectedScreen == AppScreen.Tunnels,
            onClick = { onScreenClick(AppScreen.Tunnels) },
            colors = itemColors
        )
    }
}

@Composable
fun ConnectionsScreen(
    connections: List<Connection>,
    isLoading: Boolean,
    onConnect: (Connection) -> Unit,
    onDisconnect: (Connection) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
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
                        contentDescription = "No connections",
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No connections yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tap the + button to add your first SSH server.",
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
                        IconButton(onClick = { onDelete(connection.id) }) {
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
}
