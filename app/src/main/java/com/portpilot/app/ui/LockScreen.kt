package com.portpilot.app.ui

import android.app.Activity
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.service.BiometricAuthenticator
import kotlinx.coroutines.launch

/**
 * Settings screen for Session Lock. Uses the device screen lock (PIN /
 * pattern / password / biometrics) — Port Pilot never stores its own PIN.
 */
@Composable
fun SessionLockSettingsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val biometric = remember { BiometricAuthenticator.getInstance(context) }
    val deviceSecure = remember { biometric.isDeviceSecure }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text(
            text = "Session Lock",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Require your device screen lock when returning to Port Pilot after it has been in the background.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                ToggleRow(
                    title = "Session Lock",
                    subtitle = if (deviceSecure) {
                        "Lock the app when it has been backgrounded"
                    } else {
                        "Set a screen lock (PIN / pattern / password) on this device first"
                    },
                    checked = settings.sessionLockEnabled && deviceSecure,
                    enabled = deviceSecure,
                    onChecked = { checked ->
                        viewModel.saveSettings(settings.copy(sessionLockEnabled = checked))
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                ToggleRow(
                    title = "Prefer biometrics",
                    subtitle = if (biometric.isAvailable) {
                        "Offer fingerprint / face first, with the device screen lock as fallback"
                    } else {
                        "No biometric hardware enrolled on this device"
                    },
                    checked = settings.sessionLockBiometric,
                    enabled = deviceSecure && settings.sessionLockEnabled,
                    onChecked = { checked ->
                        viewModel.saveSettings(settings.copy(sessionLockBiometric = checked))
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                SettingDropdown(
                    label = "Lock after being backgrounded",
                    value = when (settings.sessionLockSeconds) {
                        0 -> "Immediately"
                        30 -> "After 30 seconds"
                        60 -> "After 1 minute"
                        300 -> "After 5 minutes"
                        else -> "Immediately"
                    },
                    items = listOf("Immediately", "After 30 seconds", "After 1 minute", "After 5 minutes"),
                    onSelect = { value ->
                        val seconds = when (value) {
                            "After 30 seconds" -> 30
                            "After 1 minute" -> 60
                            "After 5 minutes" -> 300
                            else -> 0
                        }
                        viewModel.saveSettings(settings.copy(sessionLockSeconds = seconds))
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        ) {
            Text(
                text = "Port Pilot never stores its own password. Unlocking uses the same PIN, " +
                    "pattern, password or biometrics that unlock this phone. Active SSH sessions " +
                    "stay connected in the background while the app is locked.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onChecked
        )
    }
}

/**
 * Full-screen gate shown when the app must be unlocked. SSH sessions keep
 * running in the foreground service; this only blocks the UI.
 */
@Composable
fun SessionLockOverlay(
    viewModel: AppViewModel,
    onUnlocked: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val biometric = remember { BiometricAuthenticator.getInstance(context) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val credentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        busy = false
        if (result.resultCode == Activity.RESULT_OK) {
            error = null
            onUnlocked()
        } else {
            error = "Screen lock was cancelled"
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lock),
                contentDescription = "Locked",
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Port Pilot is locked",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Your SSH sessions are still running in the background.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(32.dp))

            if (settings.sessionLockBiometric && biometric.isAvailable) {
                Button(
                    onClick = {
                        val activity = context as? androidx.fragment.app.FragmentActivity
                        if (activity == null) {
                            error = "Unlock is unavailable right now"
                            return@Button
                        }
                        busy = true
                        error = null
                        scope.launch {
                            val ok = runCatching { biometric.authenticate(activity) }.getOrDefault(false)
                            busy = false
                            if (ok) {
                                onUnlocked()
                            } else {
                                error = "Biometric unlock failed or was cancelled"
                            }
                        }
                    },
                    enabled = !busy
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Unlock with biometrics")
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            OutlinedButton(
                onClick = {
                    val intent = biometric.createDeviceCredentialIntent()
                    if (intent == null) {
                        error = "No screen lock is set on this device"
                        return@OutlinedButton
                    }
                    busy = true
                    error = null
                    credentialLauncher.launch(intent)
                },
                enabled = !busy
            ) {
                Text("Use screen lock")
            }

            error?.let { message ->
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
