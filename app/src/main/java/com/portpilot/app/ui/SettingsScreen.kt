package com.portpilot.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.BuildConfig
import com.portpilot.app.R
import com.portpilot.app.data.ConnectionRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showClearDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching {
                    val json = ConnectionRepository.exportConnections()
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open the selected file")
                }
                toast(
                    if (result.isSuccess) "Connections exported"
                    else "Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                )
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Could not read the selected file")
                    ConnectionRepository.importConnections(text)
                }
                result.onSuccess { count ->
                    viewModel.loadConnections()
                    toast(
                        if (count > 0) "Imported $count connection(s). Re-enter credentials for them."
                        else "No connections found in the file"
                    )
                }.onFailure { e ->
                    toast("Import failed: ${e.message ?: "invalid file"}")
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(24.dp))

        // ===== Appearance =====
        SettingsSection(title = "Appearance") {
            SettingDropdown(
                label = "Theme",
                value = settings.theme,
                items = listOf("System", "Light", "Dark"),
                onSelect = { value ->
                    viewModel.saveSettings(settings.copy(theme = value))
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            SettingDropdown(
                label = "Terminal font size",
                value = settings.terminalFontSize,
                items = listOf("Small", "Medium", "Large"),
                onSelect = { value ->
                    viewModel.saveSettings(settings.copy(terminalFontSize = value))
                }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ===== Connection defaults =====
        SettingsSection(title = "Connection Defaults") {
            SettingTextField(
                label = "Connect timeout (seconds, 5-120)",
                value = settings.connectTimeoutSeconds.toString(),
                onValueChange = { value ->
                    value.toIntOrNull()?.let { intValue ->
                        if (intValue in 5..120) {
                            viewModel.saveSettings(settings.copy(connectTimeoutSeconds = intValue))
                        }
                    }
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            SettingTextField(
                label = "Keep-alive interval (seconds, 0-600; 0 disables)",
                value = settings.keepAliveSeconds.toString(),
                onValueChange = { value ->
                    value.toIntOrNull()?.let { intValue ->
                        if (intValue in 0..600) {
                            viewModel.saveSettings(settings.copy(keepAliveSeconds = intValue))
                        }
                    }
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-reconnect",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Default for new connections",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = settings.autoReconnect,
                    onCheckedChange = { checked ->
                        viewModel.saveSettings(settings.copy(autoReconnect = checked))
                    },
                    colors = SwitchDefaults.colors(
                        uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ===== SSH =====
        SettingsSection(title = "SSH") {
            SettingDropdown(
                label = "Host key checking",
                value = settings.hostKeyChecking,
                items = listOf("Ask on first connect", "Always accept", "Always reject"),
                onSelect = { value ->
                    viewModel.saveSettings(settings.copy(hostKeyChecking = value))
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            SettingDropdown(
                label = "Default terminal type (TERM)",
                value = settings.defaultTerminalType,
                items = listOf("xterm-256color", "xterm", "vt100", "ansi"),
                onSelect = { value ->
                    viewModel.saveSettings(settings.copy(defaultTerminalType = value))
                }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ===== Data & storage =====
        SettingsSection(title = "Data & Storage") {
            SettingsRow(
                icon = painterResource(R.drawable.ic_content_copy),
                title = "Export connections",
                subtitle = "Save all connections to a JSON file",
                onClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                    runCatching {
                        exportLauncher.launch("port-pilot-connections-$stamp.json")
                    }.onFailure {
                        toast("No file picker available")
                    }
                }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_edit),
                title = "Import connections",
                subtitle = "Restore from an exported file (credentials must be re-entered)",
                onClick = {
                    runCatching {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }.onFailure {
                        toast("No file picker available")
                    }
                }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_delete),
                title = "Clear all data",
                subtitle = "Remove all connections, host keys, and cached data",
                onClick = { showClearDialog = true }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ===== About =====
        SettingsSection(title = "About") {
            SettingsRow(
                icon = painterResource(R.drawable.ic_info),
                title = "Version",
                subtitle = "Port Pilot ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                onClick = null
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_error_outline),
                title = "Send feedback",
                subtitle = "Report a bug or suggest a feature on GitHub",
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/KohirLyakajiNikhil/port-pilot/issues")
                            )
                        )
                    }.onFailure {
                        toast("No browser available")
                    }
                }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_info),
                title = "Open source licenses",
                subtitle = "View third-party library licenses",
                onClick = { showLicensesDialog = true }
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear all data?") },
            text = {
                Text(
                    "This removes all saved connections, host keys, snippets, alerts, AI configuration, " +
                        "and resets settings. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearAllData()
                        toast("All local data cleared")
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open source licenses") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    LicenseEntry("sshj", "Apache License 2.0")
                    LicenseEntry("Bouncy Castle (bcprov / bcpkix / bcutil)", "Bouncy Castle License")
                    LicenseEntry("Kotlin & kotlinx.coroutines", "Apache License 2.0")
                    LicenseEntry("AndroidX (Core, Activity, Lifecycle, DataStore, Biometric)", "Apache License 2.0")
                    LicenseEntry("Jetpack Compose (UI, Foundation, Material3, Runtime)", "Apache License 2.0")
                    LicenseEntry("OkHttp", "Apache License 2.0")
                    LicenseEntry("EdDSA (net.i2p.crypto)", "CC0 1.0")
                    LicenseEntry("asn-one", "Apache License 2.0")
                    LicenseEntry("SLF4J", "MIT License")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Full license texts are available in each project's repository.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun LicenseEntry(name: String, license: String) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = license,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(modifier = Modifier.height(8.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
    ) {
        content()
    }
}

@Composable
private fun SettingsRow(
    icon: Painter,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    showArrow: Boolean = onClick != null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
        if (showArrow) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_downward),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SettingDropdown(
    label: String,
    value: String,
    items: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(value) }

    // Sync selected with the passed-in value (from ViewModel)
    LaunchedEffect(value) {
        selected = value
    }

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selected,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    painter = painterResource(
                        if (expanded) R.drawable.ic_arrow_upward else R.drawable.ic_arrow_downward
                    ),
                    contentDescription = "Toggle dropdown",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
            ) {
                for (item in items) {
                    val isSelected = item == selected
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Unspecified,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = item
                                expanded = false
                                onSelect(item)
                            },
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (isSelected) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check_circle),
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    // Keep the in-progress text locally so typing multi-digit values is not
    // clobbered by the persisted (clamped) value on every keystroke.
    var text by remember { mutableStateOf(value) }

    LaunchedEffect(value) {
        if (text.toIntOrNull() != value.toIntOrNull()) {
            text = value
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val digits = raw.filter(Char::isDigit).take(3)
                text = digits
                onValueChange(digits)
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    if (!state.isFocused && text.toIntOrNull()?.toString() != value) {
                        text = value
                    }
                }
        )
    }
}
