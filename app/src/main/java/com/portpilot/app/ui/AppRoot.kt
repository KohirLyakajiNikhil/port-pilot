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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.PendingHostKey
import com.portpilot.app.terminal.TerminalScreen

enum class AppScreen {
    Connections, Terminal, Stats, SFTP, Settings, Docker, Lock, Backup
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val viewModel: AppViewModel = viewModel()
    var selectedScreen by rememberSaveable { mutableStateOf(AppScreen.Connections) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingConnection by remember { mutableStateOf<Connection?>(null) }
    var showQuickConnect by rememberSaveable { mutableStateOf(false) }

    val connections by viewModel.connections.collectAsState()
    val selectedConnection by viewModel.selectedConnection.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val pendingHostKey by viewModel.pendingHostKey.collectAsState()
    val connectingIds by viewModel.connectingIds.collectAsState()
    val reconnectingIds by viewModel.reconnectingIds.collectAsState()
    val connectionErrors by viewModel.connectionErrors.collectAsState()
    val appSettings by viewModel.settings.collectAsState()

    // Session Lock: when enabled, require device-screen/biometric unlock after
    // the app has been backgrounded for the configured delay.
    var sessionLocked by rememberSaveable { mutableStateOf(false) }
    var lastBackgroundedAt by remember { mutableStateOf(0L) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, appSettings.sessionLockEnabled, appSettings.sessionLockSeconds) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> lastBackgroundedAt = System.currentTimeMillis()
                Lifecycle.Event.ON_START -> {
                    if (appSettings.sessionLockEnabled && lastBackgroundedAt > 0) {
                        val awayMs = System.currentTimeMillis() - lastBackgroundedAt
                        if (awayMs >= appSettings.sessionLockSeconds * 1000L) {
                            sessionLocked = true
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val context = androidx.compose.ui.platform.LocalContext.current

    // Keep the favorites widget in sync whenever the host list changes.
    LaunchedEffect(connections) {
        com.portpilot.app.service.FavoritesWidgetProvider.refreshFromApp(context)
    }

    // One-tap connect from the favorites widget. The pending request is a
    // StateFlow, so taps that arrive while the app is already open (onNewIntent)
    // are handled too — previously they were only read when the host list
    // happened to emit, which made the widget look non-interactive.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.flow.combine(
            com.portpilot.app.service.WidgetLauncher.pendingConnectionId,
            viewModel.connections
        ) { id, conns -> id to conns }.collect { (id, conns) ->
            if (id == null) return@collect
            val conn = conns.firstOrNull { it.id == id } ?: return@collect
            com.portpilot.app.service.WidgetLauncher.consume()
            if (viewModel.isConnected(conn.id)) {
                viewModel.selectConnection(conn)
                viewModel.ensureTerminalShell(conn.id)
            } else {
                viewModel.connect(conn)
            }
            selectedScreen = AppScreen.Terminal
        }
    }

    val connectedConn = connections.firstOrNull { it.id == selectedConnection?.id && it.isConnected }
        ?: connections.firstOrNull { it.isConnected }

    fun closeEditor() {
        editorOpen = false
        editingConnection = null
    }

    BackHandler(enabled = editorOpen) { closeEditor() }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            PortPilotTopBar(
                title = when (selectedScreen) {
                    AppScreen.Connections -> "Hosts"
                    AppScreen.Terminal -> "Terminal"
                    AppScreen.Stats -> "Monitor"
                    AppScreen.SFTP -> "Files"
                    AppScreen.Settings -> "Settings"
                    AppScreen.Docker -> "Docker"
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
                showAddAction = selectedScreen == AppScreen.Connections && !editorOpen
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
        // Android 15 (targetSdk 35) enforces edge-to-edge: the system no longer
        // resizes the window for the keyboard. Consume what the Scaffold gave
        // us, then lift the content above the IME explicitly.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
        if (editorOpen) {
            Box(modifier = Modifier.fillMaxSize()) {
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
                    connectingIds = connectingIds,
                    reconnectingIds = reconnectingIds,
                    connectionErrors = connectionErrors,
                    onConnect = { conn -> viewModel.connect(conn) },
                    onDisconnect = { conn -> viewModel.disconnect(conn.id) },
                    onEdit = { conn ->
                        editingConnection = conn
                        editorOpen = true
                    },
                    onDelete = { id -> viewModel.deleteConnection(id) },
                    onQuickConnect = { showQuickConnect = true },
                    modifier = Modifier
                )

                AppScreen.Terminal -> TerminalScreen(
                    connection = connectedConn,
                    isConnected = connectedConn != null,
                    viewModel = viewModel,
                    modifier = Modifier
                )

                AppScreen.Stats -> ServerStatsScreen(
                    viewModel = viewModel,
                    modifier = Modifier
                )

                AppScreen.SFTP -> SftpScreen(
                    viewModel = viewModel,
                    modifier = Modifier
                )

                AppScreen.Settings -> SettingsScreen(
                    viewModel = viewModel,
                    onOpenSessionLock = { selectedScreen = AppScreen.Lock },
                    onOpenBackup = { selectedScreen = AppScreen.Backup },
                    onOpenDocker = { selectedScreen = AppScreen.Docker },
                    modifier = Modifier
                )

                AppScreen.Docker -> DockerScreen(
                    viewModel = viewModel,
                    modifier = Modifier
                )

                AppScreen.Lock -> SessionLockSettingsScreen(
                    viewModel = viewModel,
                    modifier = Modifier
                )

                AppScreen.Backup -> BackupScreen(
                    viewModel = viewModel,
                    modifier = Modifier
                )
            }
        }
        }
    }

    if (!sessionLocked) pendingHostKey?.let { pending ->
        HostKeyDialog(
            pending = pending,
            onTrust = { viewModel.trustPendingHostKey() },
            onDismiss = { viewModel.dismissPendingHostKey() }
        )
    }

    if (sessionLocked) {
        SessionLockOverlay(
            viewModel = viewModel,
            onUnlocked = { sessionLocked = false }
        )
    }
    }

    if (showQuickConnect) {
        QuickConnectDialog(
            onConnect = { name, host, port, username, password ->
                showQuickConnect = false
                val connection = Connection(
                    id = java.util.UUID.randomUUID().toString(),
                    name = name,
                    host = host,
                    port = port,
                    username = username,
                    authMethod = Connection.AuthMethod.PASSWORD,
                    password = password.ifBlank { null }
                )
                viewModel.saveConnection(connection)
                viewModel.connect(connection)
            },
            onDismiss = { showQuickConnect = false }
        )
    }
}

/**
 * One-shot connect without filling the full form: `user@host:port` plus an
 * optional password. The connection is saved (so it appears in the host list
 * and keeps working after reconnects) and the shell starts immediately.
 */
@Composable
private fun QuickConnectDialog(
    onConnect: (name: String, host: String, port: Int, username: String, password: String) -> Unit,
    onDismiss: () -> Unit
) {
    var target by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    // Parse "user@host:port", "host:port" or "host"
    val parsed = remember(target) {
        val trimmed = target.trim()
        val userPart = trimmed.substringBefore("@", missingDelimiterValue = "")
        val hostPart = if ("@" in trimmed) trimmed.substringAfter("@") else trimmed
        val user = userPart.trim()
        val host = hostPart.substringBefore(":").trim()
        val port = hostPart.substringAfter(":", missingDelimiterValue = "")
            .toIntOrNull()?.coerceIn(1, 65535) ?: 22
        Triple(user, host, port)
    }
    val (user, host, port) = parsed
    val canConnect = host.isNotBlank() && user.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_bolt),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Quick connect") },
        text = {
            Column {
                Text(
                    text = "Format: user@host:port (port defaults to 22)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("user@host:port") },
                    placeholder = { Text("root@192.168.1.10:22") },
                    singleLine = true,
                    isError = target.isNotBlank() && !canConnect,
                    supportingText = {
                        if (target.isNotBlank() && !canConnect) Text("Host and username are required")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (optional)") },
                    placeholder = { Text("leave empty to add credentials later") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (canConnect) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "$user@$host:$port — saved to your host list as \"$host\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConnect(host, host, port, user, password)
                },
                enabled = canConnect
            ) {
                Text("Connect")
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
            icon = { Icon(painter = painterResource(R.drawable.ic_settings), contentDescription = "Settings") },
            label = { NavLabel("Settings") },
            selected = selectedScreen == AppScreen.Settings,
            onClick = { onScreenClick(AppScreen.Settings) },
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
    onQuickConnect: () -> Unit,
    connectingIds: Set<String> = emptySet(),
    reconnectingIds: Set<String> = emptySet(),
    connectionErrors: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier
) {
    var deleteTarget by remember { mutableStateOf<Connection?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    if (connections.isEmpty() && isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    // Filter by name, host, username, group and tags — case-insensitive.
    val visibleConnections = if (searchQuery.isBlank()) {
        connections
    } else {
        val q = searchQuery.trim().lowercase()
        connections.filter { conn ->
            listOf(
                conn.name, conn.host, conn.username, conn.group
            ).any { it.lowercase().contains(q) } || conn.tags.any { it.lowercase().contains(q) }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search name, host, user, tag…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onQuickConnect,
                    modifier = Modifier.height(56.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_bolt),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Quick")
                }
            }
        }
        if (searchQuery.isNotBlank() && visibleConnections.isEmpty()) {
            item {
                Text(
                    text = "No hosts match \"$searchQuery\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp)
                )
            }
        }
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

        items(items = visibleConnections, key = { it.id }) { connection ->
            val isConnected = connection.isConnected
            val isReconnecting = !isConnected && connection.id in reconnectingIds
            val isConnecting = !isConnected && !isReconnecting && connection.id in connectingIds
            val isBusy = isConnecting || isReconnecting
            val busyLabel = if (isReconnecting) "Reconnecting…" else "Connecting…"
            val error = if (!isConnected && !isBusy) connectionErrors[connection.id] else null
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        isConnected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        isBusy -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                        else -> MaterialTheme.colorScheme.surface
                    }
                ),
                elevation = CardDefaults.cardElevation(
                    defaultElevation = when {
                        isConnected -> 3.dp
                        isBusy -> 2.dp
                        else -> 1.dp
                    }
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = connection.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                painter = painterResource(
                                    if (isConnected) R.drawable.ic_check_circle else R.drawable.ic_circle
                                ),
                                contentDescription = if (isConnected) "Connected" else "Disconnected",
                                tint = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(20.dp)
                            )
                        }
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
                    if (isBusy) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = busyLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (error != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Connection failed: $error",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            isConnected -> {
                                Button(
                                    onClick = { onDisconnect(connection) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    )
                                ) {
                                    Text("Disconnect")
                                }
                            }
                            isBusy -> {
                                OutlinedButton(onClick = { onDisconnect(connection) }) {
                                    Text("Cancel")
                                }
                            }
                            else -> {
                                Button(onClick = { onConnect(connection) }) {
                                    Text("Connect")
                                }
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
