package com.portpilot.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.R
import com.portpilot.app.data.AiProviderType

@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val config by viewModel.aiConfiguration.collectAsState()
    val isLoading by viewModel.aiLoading.collectAsState()

    // Local form state — nothing is saved until the user taps Save.
    var enabled by remember(config.enabled) { mutableStateOf(config.enabled) }
    var provider by remember(config.provider) { mutableStateOf(config.provider) }
    var model by remember(config.model) { mutableStateOf(config.model) }
    var baseUrl by remember(config.baseUrl) { mutableStateOf(config.baseUrl) }
    var apiKey by remember(config.apiKey) { mutableStateOf(config.apiKey) }
    var readOnly by remember(config.readOnlyMode) { mutableStateOf(config.readOnlyMode) }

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

        // ===== AI Assistant =====
        SectionTitle("AI Assistant")
        SectionDescription(
            "Optional AI help for your SSH sessions. Enable it, choose a provider, and enter your API key. " +
                "Keys are encrypted at rest with Android Keystore — never logged, never crash-reported."
        )
        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Enable toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        colors = SwitchDefaults.colors(
                            uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    Column {
                        Text(
                            text = "Enable AI Assistant",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Opt-in AI help for commands and troubleshooting",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    StatusChip(
                        status = if (viewModel.isAiConfigured()) "Configured" else "Not configured",
                        isConnected = viewModel.isAiConfigured()
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))

                // Provider
                FieldLabel("Provider")
                Spacer(modifier = Modifier.height(8.dp))
                ProviderSelector(
                    selected = provider,
                    onSelect = { provider = it }
                )
                Spacer(modifier = Modifier.height(24.dp))

                // Model
                FieldLabel("Model")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model name") },
                    placeholder = { Text("e.g. gpt-4o-mini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(24.dp))

                // Base URL
                FieldLabel("Base URL")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("API base URL") },
                    placeholder = { Text(provider.host) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(24.dp))

                // API Key
                FieldLabel("API Key")
                Spacer(modifier = Modifier.height(8.dp))
                AiPasswordField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = "API Key",
                    provider = provider
                )
                Spacer(modifier = Modifier.height(24.dp))

                // Read-only mode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Switch(
                        checked = readOnly,
                        onCheckedChange = { readOnly = it },
                        colors = SwitchDefaults.colors(
                            uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    Column {
                        Text(
                            text = "Read-only mode",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Block destructive commands even if you approve them",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    StatusChip(status = "On", isConnected = readOnly)
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // ===== AI Safety =====
        SectionTitle("AI Safety")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Safety guarantees",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                SafetyItem(
                    icon = painterResource(R.drawable.ic_check_circle),
                    text = "AI never silently executes commands",
                    detail = "Every proposed command is shown with an explanation and requires your explicit approval before it runs."
                )
                SafetyItem(
                    icon = painterResource(R.drawable.ic_check_circle),
                    text = "Destructive commands are warned",
                    detail = "rm, shutdown, reboot, docker rm/rmi, kubectl delete, etc. always trigger a warning."
                )
                SafetyItem(
                    icon = painterResource(R.drawable.ic_check_circle),
                    text = "Read-only mode blocks destruction",
                    detail = "When enabled, destructive commands are blocked entirely, even if you approve them."
                )
                SafetyItem(
                    icon = painterResource(R.drawable.ic_check_circle),
                    text = "Keys are encrypted at rest",
                    detail = "API keys are encrypted with Android Keystore AES-256-GCM — never logged, never crash-reported."
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Never share passwords, private keys, SSH keys, or API keys with the assistant.",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // ===== Save =====
        val hasChanges = enabled != config.enabled ||
            provider != config.provider ||
            model != config.model ||
            baseUrl != config.baseUrl ||
            apiKey != config.apiKey ||
            readOnly != config.readOnlyMode

        Button(
            onClick = {
                viewModel.saveAiConfiguration(
                    config.copy(
                        enabled = enabled,
                        provider = provider,
                        model = model,
                        baseUrl = baseUrl,
                        apiKey = if (apiKey.isNotBlank()) apiKey else config.apiKey,
                        readOnlyMode = readOnly
                    )
                )
            },
            enabled = hasChanges && !isLoading,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp))
            } else {
                Text("Save Changes")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = {
            enabled = config.enabled
            provider = config.provider
            model = config.model
            baseUrl = config.baseUrl
            apiKey = config.apiKey
            readOnly = config.readOnlyMode
        }) {
            Text("Discard")
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SectionDescription(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SafetyItem(
    icon: androidx.compose.ui.graphics.painter.Painter,
    text: String,
    detail: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.success,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun ProviderSelector(
    selected: AiProviderType,
    onSelect: (AiProviderType) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AiProviderType.values().forEach { type ->
            val isSelected = selected == type
            val surfaceColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
            val contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Surface(
                color = surfaceColor,
                contentColor = contentColor,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = { onSelect(type) })
                    .padding(12.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = type.label,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                            ),
                            color = contentColor
                        )
                        if (isSelected) {
                            Icon(
                                painter = painterResource(R.drawable.ic_check_circle),
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = type.host,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

@Composable
private fun AiPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    provider: AiProviderType
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text("Enter your ${provider.label} API key") },
        singleLine = true,
        visualTransformation = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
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
        modifier = Modifier.fillMaxWidth(),
        supportingText = {
            Text(
                "Encrypted at rest with Android Keystore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    )
}
