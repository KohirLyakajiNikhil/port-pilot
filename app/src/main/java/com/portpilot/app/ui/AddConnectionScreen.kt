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
    initialConnection: Connection? = null,
    onCancel: () -> Unit,
    onSave: (Connection) -> Unit
) {
    val isEditing = initialConnection != null
    val initialId = initialConnection?.id

    var name by remember(initialId) { mutableStateOf(initialConnection?.name.orEmpty()) }
    var host by remember(initialId) { mutableStateOf(initialConnection?.host.orEmpty()) }
    var port by remember(initialId) { mutableStateOf((initialConnection?.port ?: 22).toString()) }
    var username by remember(initialId) { mutableStateOf(initialConnection?.username.orEmpty()) }
    var authMethod by remember(initialId) {
        mutableStateOf(initialConnection?.authMethod ?: Connection.AuthMethod.PASSWORD)
    }
    // Secrets are never pre-filled into the form. Leaving them blank keeps the
    // existing saved value when editing without changing the auth method/key.
    var password by remember(initialId) { mutableStateOf("") }
    var privateKey by remember(initialId) { mutableStateOf("") }
    var keyPassphrase by remember(initialId) { mutableStateOf("") }
    var connectTimeout by remember(initialId) {
        mutableStateOf((initialConnection?.connectTimeoutSeconds ?: 15).toString())
    }
    var keepAlive by remember(initialId) {
        mutableStateOf((initialConnection?.keepAliveSeconds ?: 30).toString())
    }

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

    val original = initialConnection
    val parsingPort = port.toIntOrNull()
    val parsingTimeout = connectTimeout.toIntOrNull()
    val parsingKeepAlive = keepAlive.toIntOrNull()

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
        isEditing && keyAvailable -> original?.privateKey
        else -> null
    }
    val resolvedKeyFilePath = if (
        !keyReplaced && isEditing && keyAvailable && original?.privateKey.isNullOrEmpty()
    ) {
        original?.keyFilePath
    } else {
        null
    }
    val resolvedPassphrase = when {
        authMethod != Connection.AuthMethod.SSH_KEY -> null
        keyPassphrase.isNotEmpty() -> keyPassphrase
        isEditing && original?.authMethod == Connection.AuthMethod.SSH_KEY && !keyReplaced -> original?.keyPassphrase
        else -> null
    }

    val existingCredentialForCurrentMethod = when (authMethod) {
        Connection.AuthMethod.PASSWORD -> passwordAvailable
        Connection.AuthMethod.SSH_KEY -> keyAvailable
    }

    val canSave = name.isNotBlank() && host.isNotBlank() && username.isNotBlank() &&
        parsingPort != null && parsingPort in 1..65535 &&
        parsingTimeout != null && parsingTimeout in 5..120 &&
        parsingKeepAlive != null && parsingKeepAlive in 0..600 &&
        when (authMethod) {
            Connection.AuthMethod.PASSWORD -> !resolvedPassword.isNullOrEmpty()
            Connection.AuthMethod.SSH_KEY -> !resolvedKey.isNullOrEmpty() || !resolvedKeyFilePath.isNullOrEmpty()
        }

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
                keyPassphrase = resolvedPassphrase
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
            onPrivateKeyChange = { privateKey = it },
            onKeyPassphraseChange = { keyPassphrase = it },
            onAuthMethodChange = { authMethod = it },
            onConnectTimeoutChange = { connectTimeout = it.filter(Char::isDigit).take(3) },
            onKeepAliveChange = { keepAlive = it.filter(Char::isDigit).take(3) },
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
                            connectTimeoutSeconds = parsingTimeout ?: 15,
                            keepAliveSeconds = parsingKeepAlive ?: 30
                        )
                    )
                },
                enabled = canSave
            ) {
                Text(if (isEditing) "Save Changes" else "Save Connection")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
