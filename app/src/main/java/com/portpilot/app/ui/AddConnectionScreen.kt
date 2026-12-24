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
import com.portpilot.app.data.Connection
import java.util.UUID

@Composable
fun AddConnectionScreen(
    onCancel: () -> Unit,
    onSave: (Connection) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var authMethod by remember { mutableStateOf(Connection.AuthMethod.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var keyPassphrase by remember { mutableStateOf("") }

    val context = LocalContext.current
    val keyFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                privateKey = text
            }
        }
    }

    val canSave = name.isNotBlank() && host.isNotBlank() && username.isNotBlank() &&
        (port.toIntOrNull() ?: 0) in 1..65535 &&
        when (authMethod) {
            Connection.AuthMethod.PASSWORD -> password.isNotBlank()
            Connection.AuthMethod.SSH_KEY -> privateKey.isNotBlank()
        }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text(
            text = "New Connection",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Enter the SSH server details below.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))

        ConnectionForm(
            connection = Connection(
                id = "draft",
                name = name,
                host = host,
                port = port.toIntOrNull() ?: 22,
                username = username,
                authMethod = authMethod,
                password = password.ifBlank { null },
                privateKey = privateKey.ifBlank { null },
                keyPassphrase = keyPassphrase.ifBlank { null }
            ),
            onNameChange = { name = it },
            onHostChange = { host = it },
            onPortChange = { port = it.filter(Char::isDigit).take(5) },
            onUsernameChange = { username = it },
            onPasswordChange = { password = it },
            onPrivateKeyChange = { privateKey = it },
            onKeyPassphraseChange = { keyPassphrase = it },
            onAuthMethodChange = { authMethod = it },
            onBrowseKey = { runCatching { keyFilePicker.launch(arrayOf("*/*")) } },
            modifier = Modifier.fillMaxWidth()
        )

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
                            id = UUID.randomUUID().toString(),
                            name = name.trim(),
                            host = host.trim(),
                            port = port.toIntOrNull() ?: 22,
                            username = username.trim(),
                            authMethod = authMethod,
                            password = password.ifBlank { null },
                            privateKey = privateKey.ifBlank { null },
                            keyPassphrase = keyPassphrase.ifBlank { null }
                        )
                    )
                },
                enabled = canSave
            ) {
                Text("Save Connection")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
