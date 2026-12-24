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
import com.portpilot.app.data.AiProviderType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier,
    onOpenChat: () -> Unit = {}
) {
    val config by viewModel.aiConfiguration.collectAsState()
    val isLoading by viewModel.aiLoading.collectAsState()

    // Local form state — nothing is saved until the user taps Save.
    var enabled: Boolean = config.enabled
    var provider: AiProviderType = config.provider
    var model: String = config.model
    var baseUrl: String = config.baseUrl
    var apiKey: String = config.apiKey
    var readOnly: Boolean = config.readOnlyMode

    // Expand/collapse the provider dropdown.
    var providerDropdownExpanded: Boolean by remember { mutableStateOf(false) }
    // Expand/collapse the advanced section.
    var advancedExpanded: Boolean by remember { mutableStateOf(false) }

    // Sync local state when config changes
    LaunchedEffect(config) {
        enabled = config.enabled
        provider = config.provider
        model = config.model
        baseUrl = config.baseUrl
        apiKey = config.apiKey
        readOnly = config.readOnlyMode
    }

    // Default base URL per provider.
    val defaultBaseUrl: String = when {
        provider == AiProviderType.OPENAI -> "https://api.openai.com"
        provider == AiProviderType.GEMINI -> "https://generativelanguage.googleapis.com"
        provider == AiProviderType.CLAUDE -> "https://api.anthropic.com"
        provider == AiProviderType.NVIDIA -> "https://integrate.api.nvidia.com"
        else -> "https://api.openai.com"
    }

    // Default model per provider (used as placeholder when no custom model set).
    val defaultModel: String = when {
        provider == AiProviderType.OPENAI -> "gpt-4o-mini"
        provider == AiProviderType.GEMINI -> "gemini-1.5-pro"
        provider == AiProviderType.CLAUDE -> "claude-3-5-sonnet-20241022"
        provider == AiProviderType.NVIDIA -> "meta/llama-3.1-405b-instruct"
        else -> "gpt-4o-mini"
    }

    // Pre-fill base URL if it's blank or matches an old provider default.
    val knownDefaults = listOf(
        "https://api.openai.com",
        "https://generativelanguage.googleapis.com",
        "https://api.anthropic.com",
        "https://integrate.api.nvidia.com"
    )
    val effectiveBaseUrl = if (baseUrl.isBlank() || baseUrl in knownDefaults) defaultBaseUrl else baseUrl

    // Pre-fill model if blank.
    val effectiveModel = if (model.isBlank()) defaultModel else model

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

                // Provider (dropdown)
                FieldLabel("Provider")
                Spacer(modifier = Modifier.height(8.dp))
                ProviderDropdown(
                    selected = provider,
                    expanded = providerDropdownExpanded,
                    onSelect = { newProvider ->
                        provider = newProvider
                        providerDropdownExpanded = false
                        baseUrl = defaultBaseUrl
                        model = defaultModel
                    },
                    onToggle = { providerDropdownExpanded = it }
                )
                Spacer(modifier = Modifier.height(24.dp))

                // Model
                FieldLabel("Model")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = effectiveModel,
                    onValueChange = { model = it },
                    label = { Text("Model name") },
                    placeholder = { Text("Default: $defaultModel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Example: gpt-4o-mini, claude-3-5-sonnet-20241022, gemini-1.5-pro",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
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

        Spacer(modifier = Modifier.height(24.dp))

        // ===== Advanced =====
        AdvancedSection(
            expanded = advancedExpanded,
            onToggle = { advancedExpanded = it },
            provider = provider,
            baseUrl = baseUrl,
            defaultBaseUrl = defaultBaseUrl,
            onBaseUrlChange = { baseUrl = it }
        )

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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    viewModel.saveAiConfiguration(
                        config.copy(
                            enabled = enabled,
                            provider = provider,
                            model = if (model.isBlank()) defaultModel else model,
                            baseUrl = if (baseUrl.isBlank()) defaultBaseUrl else baseUrl,
                            apiKey = if (apiKey.isNotBlank()) apiKey else config.apiKey,
                            readOnlyMode = readOnly
                        )
                    )
                },
                enabled = apiKey.isNotBlank() && !isLoading,
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Text("Save & Test")
                }
            }
            Button(
                onClick = {
                    onOpenChat()
                },
                enabled = viewModel.isAiConfigured() && !isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text("Open Chat")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                viewModel.saveAiConfiguration(
                    config.copy(
                        enabled = enabled,
                        provider = provider,
                        model = if (model.isBlank()) defaultModel else model,
                        baseUrl = if (baseUrl.isBlank()) defaultBaseUrl else baseUrl,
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
private fun AdvancedSection(
    expanded: Boolean,
    onToggle: (Boolean) -> Unit,
    provider: AiProviderType,
    baseUrl: String,
    defaultBaseUrl: String,
    onBaseUrlChange: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        // Toggle header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle(!expanded) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Advanced",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    painter = painterResource(
                        if (expanded) R.drawable.ic_arrow_upward else R.drawable.ic_arrow_downward
                    ),
                    contentDescription = "Toggle advanced options",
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
                FieldLabel("Base URL")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { onBaseUrlChange(it) },
                    label = { Text("API base URL") },
                    placeholder = { Text(defaultBaseUrl) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Endpoint for ${provider.label}'s chat API",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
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
private fun ProviderDropdown(
    selected: AiProviderType,
    expanded: Boolean,
    onSelect: (AiProviderType) -> Unit,
    onToggle: (Boolean) -> Unit
) {
    var localExpanded by remember { mutableStateOf(expanded) }

    Column {
        // Selected item display (clickable to toggle)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { localExpanded = !localExpanded; onToggle(!localExpanded) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selected.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    painter = painterResource(
                        if (localExpanded) R.drawable.ic_arrow_upward else R.drawable.ic_arrow_downward
                    ),
                    contentDescription = "Toggle provider dropdown",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Dropdown list
        if (localExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
            ) {
                AiProviderType.values().forEach { type ->
                    val isSelected = type == selected
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Unspecified,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                localExpanded = false
                                onToggle(false)
                                onSelect(type)
                            },
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = type.label,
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
