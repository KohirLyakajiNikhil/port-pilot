package com.portpilot.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.portpilot.app.data.Connection
import java.util.*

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
    var keyFilePath by remember { mutableStateOf<String?>(null) }
    var keyPassphrase by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    val canSave = name.isNotBlank() && host.isNotBlank() && port.isNotBlank() && username.isNotBlank() &&
        when (authMethod) {
            Connection.AuthMethod.PASSWORD -> password.isNotBlank()
            Connection.AuthMethod.SSH_KEY -> (privateKey.isNotBlank() || keyFilePath != null)
        }

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text(
            text = "New Connection",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(24.dp))

        Column(modifier = Modifier.fillMaxWidth()) {
            ConnectionForm(
                connection = Connection(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    host = host,
                    port = port.toIntOrNull() ?: 22,
                    username = username,
                    authMethod = authMethod,
                    password = if (password.isBlank()) null else password,
                    privateKey = if (privateKey.isBlank()) null else privateKey,
                    keyFilePath = keyFilePath,
                    keyPassphrase = if (keyPassphrase.isBlank()) null else keyPassphrase
                ),
                onNameChange = { name = it },
                onHostChange = { host = it },
                onPortChange = { port = it },
                onUsernameChange = { username = it },
                onPasswordChange = { password = it },
                onPrivateKeyChange = { privateKey = it },
                onKeyPassphraseChange = { keyPassphrase = it },
                onAuthMethodChange = { authMethod = it },
                onBrowseKey = {
                    // File picker would go here - for now show a toast via callback
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                onClick = { onCancel() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text("Cancel")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    if (canSave) {
                        isSaving = true
                        onSave(Connection(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            host = host,
                            port = port.toIntOrNull() ?: 22,
                            username = username,
                            authMethod = authMethod,
                            password = if (password.isBlank()) null else password,
                            privateKey = if (privateKey.isBlank()) null else privateKey,
                            keyFilePath = keyFilePath,
                            keyPassphrase = if (keyPassphrase.isBlank()) null else keyPassphrase
                        ))
                    }
                },
                enabled = canSave && !isSaving,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (canSave) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text("Save Connection")
                }
            }
        }
    }
}
