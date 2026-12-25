package com.portpilot.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.service.BiometricAuthenticator
import kotlinx.coroutines.launch

@Composable
fun LockScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val biometricAuthenticator = BiometricAuthenticator.getInstance(context)
    val biometricAvailable = biometricAuthenticator.isAvailable

    var pin by remember { mutableStateOf("") }
    var lockEnabled by remember { mutableStateOf(false) }
    var biometricEnabled by remember { mutableStateOf(false) }
    var autoLockSeconds by remember { mutableStateOf(300) }
    var showPinDialog by remember { mutableStateOf(false) }
    var isAuthenticating by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    // Launch biometric authentication when triggered
    var authenticate by remember { mutableStateOf(false) }
    LaunchedEffect(authenticate) {
        if (authenticate) {
            authenticate = false
            coroutineScope.launch {
                isAuthenticating = true
                authError = null
                try {
                    val success = biometricAuthenticator.authenticate()
                    if (!success) {
                        authError = "Biometric authentication failed or was cancelled"
                    }
                } catch (e: Exception) {
                    authError = "Biometric authentication error: ${e.message ?: "unknown"}"
                } finally {
                    isAuthenticating = false
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lock),
            contentDescription = "Session Lock",
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Session Lock",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Protect your SSH sessions with biometric authentication or PIN",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(32.dp))

        // Session lock toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(
                checked = lockEnabled,
                onCheckedChange = { lockEnabled = it },
                colors = SwitchDefaults.colors(
                    uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Session Lock",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Lock session when app is backgrounded",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Biometric toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(
                checked = biometricEnabled,
                onCheckedChange = { biometricEnabled = it },
                enabled = biometricAvailable,
                colors = SwitchDefaults.colors(
                    uncheckedTrackColor = if (biometricAvailable) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f),
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Biometric Authentication",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (biometricAvailable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
                Text(
                    text = if (biometricAvailable) "Use fingerprint or face to unlock" else "Not available on this device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Auto-lock interval
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Auto-lock after",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(120.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = autoLockSeconds.toString(),
                onValueChange = { autoLockSeconds = it.toIntOrNull() ?: 300 },
                label = { Text("Seconds (0 = disabled)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(24.dp))

        // Current status
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Current Status",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Session Lock",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (lockEnabled) "Enabled" else "Disabled",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                        ),
                        color = if (lockEnabled) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Biometric Auth",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (biometricAvailable && biometricEnabled) "Enabled" else if (biometricAvailable) "Available" else "Not available",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                        ),
                        color = if (biometricAvailable && biometricEnabled) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))

        // Auth error
        if (authError != null) {
            Text(
                text = authError!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Unlock buttons
        if (biometricAvailable && biometricEnabled) {
            Button(
                onClick = {
                    authError = null
                    authenticate = true
                },
                enabled = !isAuthenticating,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isAuthenticating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_lock),
                        contentDescription = "Authenticate",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Authenticate with Biometric")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        Button(
            onClick = { showPinDialog = true },
            enabled = lockEnabled && !isAuthenticating,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Enter PIN")
        }
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = { lockEnabled = false; biometricEnabled = false },
            enabled = lockEnabled || biometricEnabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        ) {
            Text("Disable All")
        }

        // PIN dialog
        if (showPinDialog) {
            PinDialog(
                onDismiss = { showPinDialog = false; pin = "" },
                onPinEntered = { enteredPin ->
                    if (enteredPin == pin || pin.isEmpty()) {
                        showPinDialog = false
                        pin = ""
                    }
                },
                pin = pin,
                onPinChange = { pin = it }
            )
        }
    }
}

@Composable
private fun PinDialog(
    onDismiss: () -> Unit,
    onPinEntered: (String) -> Unit,
    pin: String,
    onPinChange: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter PIN") },
        text = {
            Column {
                TextField(
                    value = pin,
                    onValueChange = { onPinChange(it) },
                    label = { Text("PIN") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onPinEntered(pin) }) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}