package com.portpilot.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.portpilot.app.data.Connection
import com.portpilot.app.ui.theme.PortPilotTheme

@Composable
fun ConnectionForm(
    connection: Connection,
    onNameChange: (String) -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPrivateKeyChange: (String) -> Unit,
    onKeyPassphraseChange: (String) -> Unit,
    onAuthMethodChange: (Connection.AuthMethod) -> Unit,
    onBrowseKey: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        TextField(
            label = { Text("Connection Name") },
            value = connection.name,
            onValueChange = { onNameChange(it.text) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))

        TextField(
            label = { Text("Host") },
            value = connection.host,
            onValueChange = { onHostChange(it.text) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            TextField(
                label = { Text("Port") },
                value = connection.port.toString(),
                onValueChange = { onPortChange(it.text) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(16.dp))
            TextField(
                label = { Text("Username") },
                value = connection.username,
                onValueChange = { onUsernameChange(it.text) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        Text("Authentication Method", style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(8.dp))
        SegmentedButton(
            selected = connection.authMethod,
            onValueChange = { onAuthMethodChange(it) },
            modifier = Modifier.fillMaxWidth()
        ) {
            SegmentedButtonOption(
                value = Connection.AuthMethod.PASSWORD,
                label = { Text("Password") },
                icon = { Icon(Icons.Default.Lock, contentDescription = null) }
            )
            SegmentedButtonOption(
                value = Connection.AuthMethod.SSH_KEY,
                label = { Text("SSH Key") },
                icon = { Icon(Icons.Default.Key, contentDescription = null) }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        when (connection.authMethod) {
            Connection.AuthMethod.PASSWORD -> {
                PasswordField(
                    value = connection.password ?: "",
                    onValueChange = { onPasswordChange(it.text) },
                    label = "Password",
                    placeholder = "Enter your password"
                )
            }
            Connection.AuthMethod.SSH_KEY -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = connection.privateKey ?: "",
                        onValueChange = { onPrivateKeyChange(it.text) },
                        label = { Text("Private Key") },
                        placeholder = Text("Paste your private key (OpenSSH format)"),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        maxLines = 5,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Or browse for a key file:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = onBrowseKey) {
                            Text("Browse")
                        }
                    }
                    if (connection.keyFilePath != null) {
                        Text(
                            text = "Key file: ${connection.keyFilePath}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                PasswordField(
                    value = connection.keyPassphrase ?: "",
                    onValueChange = { onKeyPassphraseChange(it.text) },
                    label = "Key Passphrase (optional)",
                    placeholder = "Enter passphrase if your key is encrypted"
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
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (visible) PasswordVisualTransformation.None else PasswordVisualTransformation.Default,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = "Toggle visibility"
                )
            }
        },
        modifier = modifier
    )
}

@Composable
fun StatusChip(status: String, isConnected: Boolean) {
    val color = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.error
    val icon = if (isConnected) Icons.Default.CheckCircle else Icons.Default.Error
    Chip(
        onClick = { },
        label = { Text(text = status.capitalize(), style = MaterialTheme.typography.labelSmall.copy(color = Color.White)) },
        leadingIcon = { Icon(imageVector = icon, contentDescription = null, tint = Color.White) },
        colors = ChipDefaults.colors(containerColor = color)
    )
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
        containerColor = MaterialTheme.colorScheme.surface,
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7))
        }
    }
}

@Composable
fun LoadingIndicator() {
    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
}

@Composable
fun ErrorMessage(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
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
