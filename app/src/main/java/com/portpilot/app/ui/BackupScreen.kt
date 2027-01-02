package com.portpilot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.portpilot.app.R
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import android.widget.Toast
import com.portpilot.app.AppViewModel
import com.portpilot.app.data.ConnectionRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Password-protected backup of hosts (including credentials as stored) and
 * snippets as a single `.portpilot` file via the system file picker.
 *
 * Secrets are encrypted inside the payload with this device's Android
 * Keystore key, so restoring on another phone brings back host details and
 * snippets, but passwords/keys must be re-entered there (the backup password
 * itself protects the file at rest and is verified on restore).
 */
@Composable
fun BackupScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var backupPassword by remember { mutableStateOf("") }
    var backupPasswordVisible by remember { mutableStateOf(false) }
    var backupConfirm by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }

    var pendingRestorePayload by remember { mutableStateOf<String?>(null) }
    var restorePassword by remember { mutableStateOf("") }
    var restorePasswordVisible by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun toast(text: String) =
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    val createLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            creating = true
            message = null
            val result = runCatching {
                val payload = ConnectionRepository.exportEncryptedBackup(backupPassword)
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("Could not open the selected file")
            }
            creating = false
            if (result.isSuccess) {
                toast("Encrypted backup saved")
            } else {
                message = "Backup failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    val restorePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                toast("Could not read the selected backup file")
            } else {
                restorePassword = ""
                pendingRestorePayload = text
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text(
            text = "Encrypted Backup",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Create a password-protected backup of your hosts (with stored credentials) and snippets, or restore one.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))

        // ---- Create backup ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Create backup",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = backupPassword,
                    onValueChange = { backupPassword = it },
                    label = { Text("Backup password") },
                    singleLine = true,
                    visualTransformation = if (backupPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { backupPasswordVisible = !backupPasswordVisible }) {
                            Icon(
                                painter = painterResource(
                                    if (backupPasswordVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility
                                ),
                                contentDescription = if (backupPasswordVisible) "Hide password" else "Show password"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = backupConfirm,
                    onValueChange = { backupConfirm = it },
                    label = { Text("Confirm password") },
                    singleLine = true,
                    isError = backupConfirm.isNotEmpty() && backupConfirm != backupPassword,
                    supportingText = {
                        if (backupConfirm.isNotEmpty() && backupConfirm != backupPassword) {
                            Text("Passwords do not match")
                        }
                    },
                    visualTransformation = if (backupPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        val fileName = "port_pilot_backup_" +
                            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) +
                            ".portpilot"
                        createLauncher.launch(fileName)
                    },
                    enabled = !creating && backupPassword.isNotEmpty() && backupPassword == backupConfirm,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (creating) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Create backup now")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Stored passwords and keys stay encrypted with this phone's security key. " +
                        "Restoring on another device brings back host details and snippets, and you re-enter credentials there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---- Restore ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Restore from backup",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Restoring replaces all current hosts and snippets with the backup contents.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { restorePickerLauncher.launch(arrayOf("*/*")) },
                    enabled = !restoring,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Choose backup file…")
                }
            }
        }

        message?.let { text ->
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    if (pendingRestorePayload != null) {
        AlertDialog(
            onDismissRequest = { if (!restoring) pendingRestorePayload = null },
            title = { Text("Restore backup") },
            text = {
                Column {
                    Text("Enter the password this backup was created with. Restoring replaces all current hosts and snippets.")
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = restorePassword,
                        onValueChange = { restorePassword = it },
                        label = { Text("Backup password") },
                        singleLine = true,
                        visualTransformation = if (restorePasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { restorePasswordVisible = !restorePasswordVisible }) {
                                Icon(
                                    painter = painterResource(
                                        if (restorePasswordVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility
                                    ),
                                    contentDescription = if (restorePasswordVisible) "Hide password" else "Show password"
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val payload = pendingRestorePayload ?: return@Button
                        restoring = true
                        scope.launch {
                            val result = runCatching {
                                ConnectionRepository.importEncryptedBackup(payload, restorePassword)
                            }
                            restoring = false
                            if (result.isSuccess) {
                                pendingRestorePayload = null
                                restorePassword = ""
                                viewModel.reloadAfterRestore()
                                toast("Backup restored")
                            } else {
                                toast(
                                    "Restore failed: ${
                                        result.exceptionOrNull()?.message ?: "wrong password or corrupted file"
                                    }"
                                )
                            }
                        }
                    },
                    enabled = !restoring && restorePassword.isNotEmpty()
                ) {
                    if (restoring) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!restoring) pendingRestorePayload = null }
                ) { Text("Cancel") }
            }
        )
    }
}
