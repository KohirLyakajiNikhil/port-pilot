package com.portpilot.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.portpilot.app.R
import com.portpilot.app.data.Connection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionForm(
    connection: Connection,
    isEditing: Boolean,
    existingCredentialAvailable: Boolean,
    connectTimeout: String,
    keepAlive: String,
    onNameChange: (String) -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPrivateKeyChange: (String) -> Unit,
    onKeyPassphraseChange: (String) -> Unit,
    onAuthMethodChange: (Connection.AuthMethod) -> Unit,
    onConnectTimeoutChange: (String) -> Unit,
    onKeepAliveChange: (String) -> Unit,
    onBrowseKey: () -> Unit,
    onStartupCommandChange: (String) -> Unit,
    savedSshKeys: List<com.portpilot.app.data.SshKeyRecord> = emptyList(),
    onUseSavedKey: (com.portpilot.app.data.SshKeyRecord?) -> Unit = {},
    terminalFontSize: String? = null,
    onTerminalFontSizeChange: (String?) -> Unit = {},
    terminalColorScheme: String? = null,
    onTerminalColorSchemeChange: (String?) -> Unit = {},
    onNotesChange: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var savedKeyMenuExpanded by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        OutlinedTextField(
            value = connection.name,
            onValueChange = onNameChange,
            label = { Text("Connection Name") },
            placeholder = { Text("e.g. Production Server") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = connection.host,
            onValueChange = onHostChange,
            label = { Text("Host") },
            placeholder = { Text("e.g. 192.168.1.100 or example.com") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = connection.port.toString(),
                onValueChange = onPortChange,
                label = { Text("Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(0.35f)
            )
            OutlinedTextField(
                value = connection.username,
                onValueChange = onUsernameChange,
                label = { Text("Username") },
                placeholder = { Text("e.g. root") },
                singleLine = true,
                modifier = Modifier.weight(0.65f)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Authentication Method",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = connection.authMethod == Connection.AuthMethod.PASSWORD,
                onClick = { onAuthMethodChange(Connection.AuthMethod.PASSWORD) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = { Icon(painter = painterResource(R.drawable.ic_lock), contentDescription = null) },
                label = { Text("Password") }
            )
            SegmentedButton(
                selected = connection.authMethod == Connection.AuthMethod.SSH_KEY,
                onClick = { onAuthMethodChange(Connection.AuthMethod.SSH_KEY) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = { Icon(painter = painterResource(R.drawable.ic_key), contentDescription = null) },
                label = { Text("SSH Key") }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        when (connection.authMethod) {
            Connection.AuthMethod.PASSWORD -> {
                PasswordField(
                    value = connection.password ?: "",
                    onValueChange = onPasswordChange,
                    label = "Password",
                    placeholder = if (isEditing && existingCredentialAvailable) {
                        "Leave blank to keep the saved password"
                    } else {
                        "Enter your password"
                    }
                )
            }

            Connection.AuthMethod.SSH_KEY -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = connection.privateKey ?: "",
                        onValueChange = onPrivateKeyChange,
                        label = { Text("Private Key") },
                        placeholder = {
                            Text(
                                if (isEditing && existingCredentialAvailable) {
                                    "Leave blank to keep the saved private key"
                                } else {
                                    "Paste your private key (OpenSSH format)"
                                }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        maxLines = 6
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Or pick a key file from your device:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(onClick = onBrowseKey) {
                            Text("Browse")
                        }
                    }
                    if (!connection.keyFilePath.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Using key file: ${connection.keyFilePath!!.substringAfterLast('/')}" +
                                (if (connection.keyFilePath!!.endsWith(".ppk")) " (PuTTY key)" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (savedSshKeys.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Box {
                            OutlinedButton(
                                onClick = { savedKeyMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_key),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Use saved key")
                            }
                            DropdownMenu(
                                expanded = savedKeyMenuExpanded,
                                onDismissRequest = { savedKeyMenuExpanded = false }
                            ) {
                                savedSshKeys.forEach { key ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = key.name,
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                Text(
                                                    text = key.fingerprint,
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_key),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        },
                                        onClick = {
                                            savedKeyMenuExpanded = false
                                            onUseSavedKey(key)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    PasswordField(
                        value = connection.keyPassphrase ?: "",
                        onValueChange = onKeyPassphraseChange,
                        label = "Key Passphrase (optional)",
                        placeholder = if (isEditing && (connection.privateKey ?: "").isBlank()) {
                            "Leave blank to keep the saved passphrase"
                        } else {
                            "Enter passphrase if your key is encrypted"
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = { showAdvanced = !showAdvanced }) {
            Text(if (showAdvanced) "Hide advanced options" else "Advanced options")
        }

        if (showAdvanced) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = connectTimeout,
                    onValueChange = onConnectTimeoutChange,
                    label = { Text("Connect timeout (s)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text("5-120 seconds") },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = keepAlive,
                    onValueChange = onKeepAliveChange,
                    label = { Text("Keepalive (s)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text("0 disables") },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = connection.startupCommand.orEmpty(),
                onValueChange = onStartupCommandChange,
                label = { Text("Startup command (optional)") },
                placeholder = { Text("e.g. cd /var/www && tmux attach") },
                supportingText = { Text("Sent automatically after the shell starts") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Terminal overrides for this connection (leave on Default to use global settings)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConnectionDropdownField(
                    label = "Font size",
                    value = terminalFontSize,
                    items = listOf("Small", "Medium", "Large"),
                    onSelect = onTerminalFontSizeChange,
                    modifier = Modifier.weight(1f)
                )
                ConnectionDropdownField(
                    label = "Color scheme",
                    value = terminalColorScheme,
                    items = com.portpilot.app.terminal.TerminalSchemes.names,
                    onSelect = onTerminalColorSchemeChange,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = connection.notes.orEmpty(),
                onValueChange = onNotesChange,
                label = { Text("Notes (optional)") },
                placeholder = { Text("e.g. root DB lives in /srv/backup — rotate monthly") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4
            )
        }
    }
}

/** Compact dropdown for optional (nullable) connection fields; null renders as "Default". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionDropdownField(
    label: String,
    value: String?,
    items: List<String>,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedTextField(
            value = value ?: "Default",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "▲" else "▼", style = MaterialTheme.typography.labelSmall)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        // Transparent overlay so tapping anywhere on the field opens the menu.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { expanded = true }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Default (use global setting)") },
                onClick = {
                    expanded = false
                    onSelect(null)
                }
            )
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item) },
                    onClick = {
                        expanded = false
                        onSelect(item)
                    }
                )
            }
        }
    }
}

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    painter = painterResource(
                        if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility
                    ),
                    contentDescription = if (visible) "Hide" else "Show"
                )
            }
        },
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun StatusChip(status: String, isConnected: Boolean) {
    val iconRes = if (isConnected) R.drawable.ic_check_circle else R.drawable.ic_error
    val color = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.error
    Surface(
        color = color.copy(alpha = 0.18f),
        contentColor = color,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painter = painterResource(iconRes), contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = status.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun ServerMetricCard(
    title: String,
    value: String,
    subtitle: String,
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, RoundedCornerShape(50))
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 2
            )
        }
    }
}

@Composable
fun LoadingIndicator() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
fun ErrorMessage(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_error_outline),
            contentDescription = "Error",
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text("Retry")
        }
    }
}
