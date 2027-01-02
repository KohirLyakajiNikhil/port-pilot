package com.portpilot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionStatus
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddConnectionScreen(
    viewModel: AppViewModel,
    initialConnection: Connection? = null,
    onCancel: () -> Unit,
    onSave: (Connection) -> Unit
) {
    val isEditing = initialConnection != null
    val initialId = initialConnection?.id
    val testResultState = viewModel.testResult.collectAsState()
    val testResult = testResultState.value
    val isTestingConnection = testResult != null && testResult.status == "testing"
    val settings by viewModel.settings.collectAsState()
    val savedSshKeys by viewModel.sshKeys.collectAsState()
    LaunchedEffect(Unit) { viewModel.loadSshKeys() }
    var name by remember(initialId) { mutableStateOf(initialConnection?.name.orEmpty()) }
    var host by remember(initialId) { mutableStateOf(initialConnection?.host.orEmpty()) }
    var port by remember(initialId) { mutableStateOf((initialConnection?.port ?: 22).toString()) }
    var username by remember(initialId) { mutableStateOf(initialConnection?.username.orEmpty()) }
    var authMethod by remember(initialId) {
        mutableStateOf(initialConnection?.authMethod ?: Connection.AuthMethod.PASSWORD)
    }
    var password by remember(initialId) { mutableStateOf("") }
    var privateKey by remember(initialId) { mutableStateOf("") }
    var keyPassphrase by remember(initialId) { mutableStateOf("") }
    // Set when the user picked a key FILE (including PuTTY .ppk) instead of pasting.
    var pickedKeyFilePath by remember(initialId) { mutableStateOf<String?>(null) }
    var connectTimeout by remember(initialId, settings.connectTimeoutSeconds) {
        mutableStateOf((initialConnection?.connectTimeoutSeconds ?: settings.connectTimeoutSeconds).toString())
    }
    var keepAlive by remember(initialId, settings.keepAliveSeconds) {
        mutableStateOf((initialConnection?.keepAliveSeconds ?: settings.keepAliveSeconds).toString())
    }
    var autoReconnect by remember(initialId, settings.autoReconnect) {
        mutableStateOf(initialConnection?.autoReconnect ?: settings.autoReconnect)
    }
    var group by remember(initialId) { mutableStateOf(initialConnection?.group.orEmpty()) }
    var tagsInput by remember(initialId) { mutableStateOf(initialConnection?.tags?.joinToString(",").orEmpty()) }
    var isFavorite by remember(initialId) { mutableStateOf(initialConnection?.isFavorite ?: false) }
    var startupCommand by remember(initialId) { mutableStateOf(initialConnection?.startupCommand.orEmpty()) }
    var terminalFontSize by remember(initialId) { mutableStateOf(initialConnection?.terminalFontSize) }
    var terminalColorScheme by remember(initialId) { mutableStateOf(initialConnection?.terminalColorScheme) }
    var notes by remember(initialId) { mutableStateOf(initialConnection?.notes.orEmpty()) }

    // Network path: optional bastion (jump host) and SOCKS5 proxy.
    var showNetworkPath by remember(initialId) { mutableStateOf(false) }
    var jumpHost by remember(initialId) { mutableStateOf(initialConnection?.jumpHost.orEmpty()) }
    var jumpPort by remember(initialId) {
        mutableStateOf(if (initialConnection?.jumpHost != null) initialConnection.jumpPort.toString() else "22")
    }
    var jumpUsername by remember(initialId) { mutableStateOf(initialConnection?.jumpUsername.orEmpty()) }
    var jumpAuthMethod by remember(initialId) {
        mutableStateOf(initialConnection?.jumpAuthMethod ?: Connection.AuthMethod.PASSWORD)
    }
    var jumpPassword by remember(initialId) { mutableStateOf("") }
    var jumpPrivateKey by remember(initialId) { mutableStateOf("") }
    var jumpKeyPassphrase by remember(initialId) { mutableStateOf("") }
    var proxyEnabled by remember(initialId) { mutableStateOf(initialConnection?.proxyHost != null) }
    var proxyHost by remember(initialId) { mutableStateOf(initialConnection?.proxyHost.orEmpty()) }
    var proxyPort by remember(initialId) {
        mutableStateOf(if (initialConnection?.proxyHost != null) initialConnection.proxyPort.toString() else "1080")
    }
    var proxyUsername by remember(initialId) { mutableStateOf(initialConnection?.proxyUsername.orEmpty()) }
    var proxyPassword by remember(initialId) { mutableStateOf("") }

    val context = LocalContext.current
    val keyFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                if (com.portpilot.app.util.SshInterop.isPuttyPrivateKey(text)) {
                    // PuTTY keys are loaded via file path: sshj picks its
                    // PuTTYKeyFile automatically from the header. Copy into the
                    // app cache (some providers block direct re-reads).
                    val keyFile = runCatching {
                        val dir = java.io.File(context.cacheDir, "sshkeys").apply { mkdirs() }
                        val file = java.io.File(dir, "putty-${System.currentTimeMillis()}.ppk")
                        file.writeText(text)
                        file
                    }.getOrNull()
                    if (keyFile != null) {
                        privateKey = ""
                        pickedKeyFilePath = keyFile.absolutePath
                        android.widget.Toast.makeText(
                            context,
                            "PuTTY key loaded (passphrase supported)",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    privateKey = text
                    pickedKeyFilePath = null
                }
            }
        }
    }

    val original = initialConnection
    val parsingPort = port.toIntOrNull()
    val parsingTimeout = connectTimeout.toIntOrNull()
    val parsingKeepAlive = keepAlive.toIntOrNull()

    // A Test result belongs to the values it was run with — clear it when the
    // screen opens or any connection detail changes so stale "failed"/"testing"
    // states never stick around.
    LaunchedEffect(initialId) { viewModel.clearTestResult() }
    LaunchedEffect(host, port, username, authMethod, password, privateKey, pickedKeyFilePath, keyPassphrase) {
        viewModel.clearTestResult()
    }

    val passwordAvailable = original != null && original.authMethod == Connection.AuthMethod.PASSWORD &&
        !original.password.isNullOrEmpty()
    val keyAvailable = original != null && original.authMethod == Connection.AuthMethod.SSH_KEY &&
        (!original.privateKey.isNullOrEmpty() || !original.keyFilePath.isNullOrEmpty())

    val resolvedPassword = when {
        password.isNotEmpty() -> password
        isEditing && passwordAvailable -> original?.password
        else -> null
    }
    val keyReplaced = privateKey.isNotBlank()
    val resolvedKey = when {
        keyReplaced -> privateKey
        pickedKeyFilePath != null -> null // key comes from the picked file
        isEditing && keyAvailable -> original?.privateKey
        else -> null
    }
    val resolvedKeyFilePath = when {
        pickedKeyFilePath != null -> pickedKeyFilePath
        !keyReplaced && isEditing && keyAvailable && original?.privateKey.isNullOrEmpty() -> original?.keyFilePath
        else -> null
    }
    val resolvedPassphrase = when {
        authMethod != Connection.AuthMethod.SSH_KEY -> null
        keyPassphrase.isNotEmpty() -> keyPassphrase
        isEditing && original?.authMethod == Connection.AuthMethod.SSH_KEY && !keyReplaced -> original.keyPassphrase
        else -> null
    }

    val jumpConfigured = jumpHost.isNotBlank()
    val jumpPortParsed = jumpPort.toIntOrNull() ?: 22
    val jumpUsernameResolved = jumpUsername.trim().ifBlank { username.trim() }
    val jumpPasswordResolved = when {
        jumpPassword.isNotEmpty() -> jumpPassword
        isEditing && jumpConfigured -> original?.jumpPassword
        else -> null
    }
    val jumpKeyResolved = when {
        jumpPrivateKey.isNotBlank() -> jumpPrivateKey
        isEditing && jumpConfigured -> original?.jumpPrivateKey
        else -> null
    }
    val jumpPassphraseResolved = when {
        jumpAuthMethod != Connection.AuthMethod.SSH_KEY -> null
        jumpKeyPassphrase.isNotEmpty() -> jumpKeyPassphrase
        isEditing && jumpConfigured && jumpPrivateKey.isBlank() -> original?.jumpKeyPassphrase
        else -> null
    }
    val jumpMissingCredentials = jumpConfigured && (
        jumpUsernameResolved.isBlank() ||
            when (jumpAuthMethod) {
                Connection.AuthMethod.PASSWORD -> jumpPasswordResolved.isNullOrEmpty()
                Connection.AuthMethod.SSH_KEY -> jumpKeyResolved.isNullOrEmpty()
            }
        )
    val proxyPortParsed = proxyPort.toIntOrNull()
    val proxyPasswordResolved = when {
        proxyPassword.isNotEmpty() -> proxyPassword
        isEditing && proxyEnabled -> original?.proxyPassword
        else -> null
    }
    val proxyMissingDetails = proxyEnabled &&
        (proxyHost.isBlank() || proxyPortParsed == null || proxyPortParsed !in 1..65535)

    val existingCredentialForCurrentMethod = when (authMethod) {
        Connection.AuthMethod.PASSWORD -> passwordAvailable
        Connection.AuthMethod.SSH_KEY -> keyAvailable
    }

    val canSave = name.isNotBlank() && host.isNotBlank() && username.isNotBlank() &&
        parsingPort != null && parsingPort in 1..65535 &&
        parsingTimeout != null && parsingTimeout in 5..120 &&
        parsingKeepAlive != null && parsingKeepAlive in 0..600 &&
        group.isNotBlank() &&
        !jumpMissingCredentials && !proxyMissingDetails &&
        when (authMethod) {
            Connection.AuthMethod.PASSWORD -> !resolvedPassword.isNullOrEmpty()
            Connection.AuthMethod.SSH_KEY -> !resolvedKey.isNullOrEmpty() || !resolvedKeyFilePath.isNullOrEmpty()
        }

    val tags = tagsInput.split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text(
            text = if (isEditing) "Edit Connection" else "New Connection",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = if (isEditing) {
                "Update this host's saved details." +
                    if (original?.isConnected == true) " Saving disconnects its active session." else ""
            } else {
                "Enter the SSH server details below."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (isEditing) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Leave credential fields blank to keep the saved secret.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(20.dp))

        ConnectionForm(
            connection = Connection(
                id = initialId ?: "draft",
                name = name,
                host = host,
                port = parsingPort ?: 22,
                username = username,
                authMethod = authMethod,
                password = resolvedPassword,
                privateKey = resolvedKey,
                keyFilePath = resolvedKeyFilePath,
                keyPassphrase = resolvedPassphrase,
                isConnected = original?.isConnected ?: false,
                lastConnected = original?.lastConnected ?: 0,
                createdAt = original?.createdAt ?: System.currentTimeMillis(),
                connectTimeoutSeconds = parsingTimeout ?: settings.connectTimeoutSeconds,
                keepAliveSeconds = parsingKeepAlive ?: settings.keepAliveSeconds,
                group = group,
                tags = tags,
                isFavorite = isFavorite,
                autoReconnect = autoReconnect,
                maxReconnectAttempts = original?.maxReconnectAttempts ?: 5,
                reconnectDelaySeconds = original?.reconnectDelaySeconds ?: 10,
                startupCommand = startupCommand.trim().ifBlank { null },
                terminalFontSize = terminalFontSize,
                terminalColorScheme = terminalColorScheme,
                notes = notes.trim().ifBlank { null }
            ),
            isEditing = isEditing,
            existingCredentialAvailable = existingCredentialForCurrentMethod,
            connectTimeout = connectTimeout,
            keepAlive = keepAlive,
            onNameChange = { name = it },
            onHostChange = { host = it },
            onPortChange = { port = it.filter(Char::isDigit).take(5) },
            onUsernameChange = { username = it },
            onPasswordChange = { password = it },
            onPrivateKeyChange = {
                privateKey = it
                if (it.isNotBlank()) pickedKeyFilePath = null
            },
            onKeyPassphraseChange = { keyPassphrase = it },
            onAuthMethodChange = { authMethod = it },
            onConnectTimeoutChange = { connectTimeout = it.filter(Char::isDigit).take(3) },
            onKeepAliveChange = { keepAlive = it.filter(Char::isDigit).take(3) },
            onBrowseKey = { runCatching { keyFilePicker.launch(arrayOf("*/*")) } },
            onStartupCommandChange = { startupCommand = it },
            terminalFontSize = terminalFontSize,
            onTerminalFontSizeChange = { terminalFontSize = it },
            terminalColorScheme = terminalColorScheme,
            onTerminalColorSchemeChange = { terminalColorScheme = it },
            onNotesChange = { notes = it },
            savedSshKeys = savedSshKeys,
            onUseSavedKey = { key ->
                if (key != null) {
                    if (key.privateKey.isNotBlank()) privateKey = key.privateKey
                    if (key.passphrase.isNotBlank()) keyPassphrase = key.passphrase
                    pickedKeyFilePath = null
                    android.widget.Toast.makeText(
                        context,
                        "Loaded saved key \"${key.name}\"",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Group / tags / favorite
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = group,
                onValueChange = { group = it },
                label = { Text("Group") },
                placeholder = { Text("e.g. Production") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = tagsInput,
                onValueChange = { tagsInput = it },
                label = { Text("Tags") },
                placeholder = { Text("comma-separated") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = isFavorite,
                onCheckedChange = { isFavorite = it }
            )
            Text(
                text = "Favorite",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "Auto-reconnect",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = autoReconnect,
                onCheckedChange = { autoReconnect = it }
            )
        }

        // Network path: jump host + SOCKS5 proxy (optional)
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { showNetworkPath = !showNetworkPath }) {
                Text(
                    if (showNetworkPath) "Hide jump host / proxy" else
                        if (jumpConfigured || proxyEnabled) "Jump host / proxy (configured)" else "Jump host / proxy"
                )
            }
        }
        if (showNetworkPath) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Jump host (bastion)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Connect through another SSH server first (like ssh -J).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = jumpHost,
                            onValueChange = { jumpHost = it },
                            label = { Text("Jump host") },
                            singleLine = true,
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = jumpPort,
                            onValueChange = { jumpPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("Port") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = jumpUsername,
                        onValueChange = { jumpUsername = it },
                        label = { Text("Jump username (blank = same as host user)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = jumpAuthMethod == Connection.AuthMethod.PASSWORD,
                            onClick = { jumpAuthMethod = Connection.AuthMethod.PASSWORD },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) { Text("Password") }
                        SegmentedButton(
                            selected = jumpAuthMethod == Connection.AuthMethod.SSH_KEY,
                            onClick = { jumpAuthMethod = Connection.AuthMethod.SSH_KEY },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) { Text("SSH Key") }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    when (jumpAuthMethod) {
                        Connection.AuthMethod.PASSWORD -> OutlinedTextField(
                            value = jumpPassword,
                            onValueChange = { jumpPassword = it },
                            label = { Text("Jump password" + if (isEditing && jumpConfigured) " (blank = keep saved)" else "") },
                            singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Connection.AuthMethod.SSH_KEY -> Column {
                            OutlinedTextField(
                                value = jumpPrivateKey,
                                onValueChange = { jumpPrivateKey = it },
                                label = { Text("Jump private key" + if (isEditing && jumpConfigured) " (blank = keep saved)" else "") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = jumpKeyPassphrase,
                                onValueChange = { jumpKeyPassphrase = it },
                                label = { Text("Jump key passphrase (optional)") },
                                singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "SOCKS5 proxy",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Dial the SSH connection through a SOCKS5 proxy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Use SOCKS5 proxy",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = proxyEnabled,
                            onCheckedChange = { proxyEnabled = it }
                        )
                    }
                    if (proxyEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = proxyHost,
                                onValueChange = { proxyHost = it },
                                label = { Text("Proxy host") },
                                singleLine = true,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = proxyPort,
                                onValueChange = { proxyPort = it.filter(Char::isDigit).take(5) },
                                label = { Text("Port") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = proxyUsername,
                            onValueChange = { proxyUsername = it },
                            label = { Text("Proxy username (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = proxyPassword,
                            onValueChange = { proxyPassword = it },
                            label = { Text("Proxy password" + if (isEditing && proxyEnabled) " (blank = keep saved)" else "") },
                            singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (jumpMissingCredentials || proxyMissingDetails) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = when {
                                proxyMissingDetails -> "Proxy requires a host and a port between 1 and 65535."
                                else -> "The jump host needs a username and matching credentials."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Test connection
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    val testConn = Connection(
                        id = initialId ?: "test",
                        name = name.trim(),
                        host = host.trim(),
                        port = parsingPort ?: 22,
                        username = username.trim(),
                        authMethod = authMethod,
                        password = if (authMethod == Connection.AuthMethod.PASSWORD) resolvedPassword else null,
                        privateKey = if (authMethod == Connection.AuthMethod.SSH_KEY) resolvedKey else null,
                        keyFilePath = if (authMethod == Connection.AuthMethod.SSH_KEY) resolvedKeyFilePath else null,
                        keyPassphrase = resolvedPassphrase,
                        jumpHost = jumpHost.trim().ifBlank { null },
                        jumpPort = if (jumpConfigured) jumpPortParsed else 22,
                        jumpUsername = if (jumpConfigured) jumpUsernameResolved.trim().ifBlank { null } else null,
                        jumpAuthMethod = jumpAuthMethod,
                        jumpPassword = if (jumpConfigured && jumpAuthMethod == Connection.AuthMethod.PASSWORD) jumpPasswordResolved else null,
                        jumpPrivateKey = if (jumpConfigured && jumpAuthMethod == Connection.AuthMethod.SSH_KEY) jumpKeyResolved else null,
                        jumpKeyPassphrase = if (jumpConfigured && jumpAuthMethod == Connection.AuthMethod.SSH_KEY) jumpPassphraseResolved else null,
                        proxyHost = if (proxyEnabled && proxyHost.isNotBlank()) proxyHost.trim() else null,
                        proxyPort = if (proxyEnabled && proxyPortParsed != null && proxyPortParsed in 1..65535) proxyPortParsed else 0,
                        proxyUsername = if (proxyEnabled) proxyUsername.trim().ifBlank { null } else null,
                        proxyPassword = if (proxyEnabled) proxyPasswordResolved else null,
                        connectTimeoutSeconds = parsingTimeout ?: settings.connectTimeoutSeconds,
                        keepAliveSeconds = parsingKeepAlive ?: settings.keepAliveSeconds
                    )
                    viewModel.testConnection(testConn)
                },
                enabled = !isTestingConnection && name.isNotBlank() && host.isNotBlank() &&
                    username.isNotBlank() && parsingPort != null && parsingPort in 1..65535 &&
                    !jumpMissingCredentials && !proxyMissingDetails &&
                    when (authMethod) {
                        Connection.AuthMethod.PASSWORD -> !resolvedPassword.isNullOrEmpty()
                        Connection.AuthMethod.SSH_KEY -> !resolvedKey.isNullOrEmpty() || !resolvedKeyFilePath.isNullOrEmpty()
                    }
            ) {
                if (isTestingConnection) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Text("Test Connection")
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (testResult != null && testResult.status != "testing") {
                val (text, color) = when {
                    testResult.isConnected -> Pair("Connection OK", MaterialTheme.colorScheme.success)
                    testResult.status == "host_key_unverified" -> Pair(
                        "Host key not trusted yet",
                        MaterialTheme.colorScheme.warning
                    )
                    else -> Pair("Connection failed", MaterialTheme.colorScheme.error)
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = color
                )
            }
        }
        if (testResult != null && testResult.status != "testing" && testResult.isConnected) {
            val note = testResult.errorMessage?.takeIf { it.isNotBlank() }
            if (note != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (testResult != null && testResult.status != "testing" && !testResult.isConnected) {
            val detail = when (testResult.status) {
                "host_key_unverified" -> (
                    testResult.errorMessage?.takeIf { it.isNotBlank() }
                        ?: "Host key is not trusted yet"
                    ) + ". Save this host, then tap Connect to review and trust its host key."
                "error" -> testResult.errorMessage?.takeIf { it.isNotBlank() } ?: "Connection failed"
                else -> testResult.errorMessage
            }
            if (!detail.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = onCancel) {
                Text("Cancel")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    onSave(
                        Connection(
                            id = original?.id ?: UUID.randomUUID().toString(),
                            name = name.trim(),
                            host = host.trim(),
                            port = parsingPort ?: 22,
                            username = username.trim(),
                            authMethod = authMethod,
                            password = if (authMethod == Connection.AuthMethod.PASSWORD) resolvedPassword else null,
                            privateKey = if (authMethod == Connection.AuthMethod.SSH_KEY) resolvedKey else null,
                            keyFilePath = if (authMethod == Connection.AuthMethod.SSH_KEY) resolvedKeyFilePath else null,
                            keyPassphrase = resolvedPassphrase,
                            isConnected = original?.isConnected ?: false,
                            lastConnected = original?.lastConnected ?: 0,
                            createdAt = original?.createdAt ?: System.currentTimeMillis(),
                            connectTimeoutSeconds = parsingTimeout ?: settings.connectTimeoutSeconds,
                            keepAliveSeconds = parsingKeepAlive ?: settings.keepAliveSeconds,
                            jumpHost = jumpHost.trim().ifBlank { null },
                            jumpPort = if (jumpConfigured) jumpPortParsed else 22,
                            jumpUsername = if (jumpConfigured) jumpUsernameResolved.trim().ifBlank { null } else null,
                            jumpAuthMethod = jumpAuthMethod,
                            jumpPassword = if (jumpConfigured && jumpAuthMethod == Connection.AuthMethod.PASSWORD) jumpPasswordResolved else null,
                            jumpPrivateKey = if (jumpConfigured && jumpAuthMethod == Connection.AuthMethod.SSH_KEY) jumpKeyResolved else null,
                            jumpKeyPassphrase = if (jumpConfigured && jumpAuthMethod == Connection.AuthMethod.SSH_KEY) jumpPassphraseResolved else null,
                            proxyHost = if (proxyEnabled && proxyHost.isNotBlank()) proxyHost.trim() else null,
                            proxyPort = if (proxyEnabled && proxyPortParsed != null && proxyPortParsed in 1..65535) proxyPortParsed else 0,
                            proxyUsername = if (proxyEnabled) proxyUsername.trim().ifBlank { null } else null,
                            proxyPassword = if (proxyEnabled) proxyPasswordResolved else null,
                            group = group,
                            tags = tags,
                            isFavorite = isFavorite,
                            autoReconnect = autoReconnect,
                            maxReconnectAttempts = original?.maxReconnectAttempts ?: 5,
                            reconnectDelaySeconds = original?.reconnectDelaySeconds ?: 10,
                            startupCommand = startupCommand.trim().ifBlank { null },
                            terminalFontSize = terminalFontSize,
                            terminalColorScheme = terminalColorScheme,
                            notes = notes.trim().ifBlank { null }
                        )
                    )
                },
                enabled = canSave && !isTestingConnection
            ) {
                Text(if (isEditing) "Save Changes" else "Save Connection")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
