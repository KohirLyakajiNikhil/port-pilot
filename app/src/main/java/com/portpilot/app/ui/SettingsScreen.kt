package com.portpilot.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.AppSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsState()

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
                label = "Connect timeout (seconds)",
                value = settings.connectTimeoutSeconds.toString(),
                onValueChange = { value ->
                    val intValue = value.toIntOrNull() ?: 15
                    viewModel.saveSettings(settings.copy(connectTimeoutSeconds = intValue.coerceIn(5, 120)))
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            SettingTextField(
                label = "Keep-alive interval (seconds)",
                value = settings.keepAliveSeconds.toString(),
                onValueChange = { value ->
                    val intValue = value.toIntOrNull() ?: 30
                    viewModel.saveSettings(settings.copy(keepAliveSeconds = intValue.coerceIn(0, 600)))
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-reconnect",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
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
                subtitle = "Save all connections and settings to a file",
                onClick = { }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_edit),
                title = "Import connections",
                subtitle = "Restore connections from an exported file",
                onClick = { }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_delete),
                title = "Clear all data",
                subtitle = "Remove all connections, host keys, and cached data",
                onClick = { }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ===== About =====
        SettingsSection(title = "About") {
            SettingsRow(
                icon = painterResource(R.drawable.ic_info),
                title = "Version",
                subtitle = "Port Pilot 1.3.0 (build 4)",
                onClick = { }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_error_outline),
                title = "Send feedback",
                subtitle = "Report a bug or suggest a feature",
                onClick = { }
            )
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsRow(
                icon = painterResource(R.drawable.ic_info),
                title = "Open source licenses",
                subtitle = "View third-party library licenses",
                onClick = { }
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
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
    icon: androidx.compose.ui.graphics.painter.Painter,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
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
        Icon(
            painter = painterResource(R.drawable.ic_arrow_downward),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp)
        )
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
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
