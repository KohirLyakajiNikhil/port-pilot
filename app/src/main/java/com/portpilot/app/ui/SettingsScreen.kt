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
import com.portpilot.app.data.AiConfiguration
import com.portpilot.app.data.AiProviderType
import com.portpilot.app.service.AiTestResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier,
    onOpenChat: () -> Unit = {}
) {
    val config by viewModel.aiConfiguration.collectAsState()
    val isLoading by viewModel.aiLoading.collectAsState()
    val testResult by viewModel.aiTestResult.collectAsState()
    val aiError by viewModel.aiError.collectAsState()

    var enabled: Boolean = config.enabled
    var provider: AiProviderType = config.provider
    var baseUrl: String = config.baseUrl
    var apiKey: String = config.apiKey
    var readOnly: Boolean = config.readOnlyMode

    var providerDropdownExpanded: Boolean by remember { mutableStateOf(false) }
    var advancedExpanded: Boolean by remember { mutableStateOf(false) }

    LaunchedEffect(config) {
        enabled = config.enabled
        provider = config.provider
        baseUrl = config.baseUrl
        apiKey = config.apiKey
        readOnly = config.readOnlyMode
    }

    val defaultBaseUrl: String = when {
        provider == AiProviderType.OPENAI -> "https://api.openai.com"
        provider == AiProviderType.GEMINI -> "https://generativelanguage.googleapis.com"
        provider == AiProviderType.CLAUDE -> "https://api.anthropic.com"
        provider == AiProviderType.NVIDIA -> "https://integrate.api.nvidia.com"
        else -> "https://api.openai.com"
    }

    val knownDefaults = listOf(
        "https://api.openai.com",
        "https://generativelanguage.googleapis.com",
        "https://api.anthropic.com",
        "https://integrate.api.nvidia.com"
    )
    val effectiveBaseUrl = if (baseUrl.isBlank() || baseUrl in knownDefaults) defaultBaseUrl else baseUrl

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
        Spacer(modifier = Modifier.height(20.dp))

        AiSection(
            viewModel = viewModel,
            isLoading = isLoading,
            config = config,
            enabled = enabled,
            provider = provider,
            baseUrl = baseUrl,
            apiKey = apiKey,
            readOnly = readOnly,
            defaultBaseUrl = defaultBaseUrl,
            onEnabledChange = { enabled = it },
            onProviderSelect = { provider = it; providerDropdownExpanded = false; baseUrl = defaultBaseUrl },
            onProviderToggle = { providerDropdownExpanded = it },
            onBaseUrlChange = { baseUrl = it },
            onApiKeyChange = { apiKey = it },
            onReadOnlyChange = { readOnly = it },
            onTestApiKey = {
                viewModel.testAiConfiguration(
                    AiConfiguration(
                        enabled = enabled,
                        provider = provider,
                        model = config.model,
                        baseUrl = effectiveBaseUrl,
                        apiKey = if (apiKey.isNotBlank()) apiKey else config.apiKey,
                        readOnlyMode = readOnly
                    )
                )
            },
            onSaveChanges = {
                viewModel.saveAiConfiguration(
                    AiConfiguration(
                        enabled = enabled,
                        provider = provider,
                        model = config.model,
                        baseUrl = effectiveBaseUrl,
                        apiKey = if (apiKey.isNotBlank()) apiKey else config.apiKey,
                        readOnlyMode = readOnly
                    )
                )
            },
            onOpenChat = { onOpenChat() },
            providerDropdownExpanded = providerDropdownExpanded,
            advancedExpanded = advancedExpanded,
            onAdvancedToggle = { advancedExpanded = it }
        )

        Spacer(modifier = Modifier.height(24.dp))

        when (val result = testResult) {
            is AiTestResult.Success -> {
                TestBanner(
                    message = if (result.models.isNotEmpty()) {
                        "API key valid — ${result.models.size} model(s) available"
                    } else {
                        "API key valid — connected to provider"
                    },
                    type = TestBannerType.Success
                )
            }
            is AiTestResult.Error -> {
                TestBanner(message = result.message, type = TestBannerType.Error)
            }
            is AiTestResult.Testing -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Testing API key…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> Unit
        }

        val errorMsg = aiError
        if (errorMsg != null) {
            Spacer(modifier = Modifier.height(12.dp))
            TestBanner(message = errorMsg, type = TestBannerType.Error)
        }

        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
            onClick = {
                enabled = config.enabled
                provider = config.provider
                baseUrl = config.baseUrl
                apiKey = config.apiKey
                readOnly = config.readOnlyMode
            }
        ) {
            Text("Discard changes")
        }
    }
}

private enum class TestBannerType { Success, Error }

@Composable
private fun TestBanner(message: String, type: TestBannerType) {
    val bgColor = when (type) {
        TestBannerType.Success -> Color(0xFFDCFCE7)
        TestBannerType.Error -> Color(0xFFFEE2E2)
    }
    val textColor = when (type) {
        TestBannerType.Success -> Color(0xFF166534)
        TestBannerType.Error -> Color(0xFF991B1B)
    }
    val iconRes = when (type) {
        TestBannerType.Success -> R.drawable.ic_check_circle
        TestBannerType.Error -> R.drawable.ic_error_outline
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(bgColor, RoundedCornerShape(8.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = textColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AiSection(
    viewModel: AppViewModel,
    isLoading: Boolean,
    config: AiConfiguration,
    enabled: Boolean,
    provider: AiProviderType,
    baseUrl: String,
    apiKey: String,
    readOnly: Boolean,
    defaultBaseUrl: String,
    onEnabledChange: (Boolean) -> Unit,
    onProviderSelect: (AiProviderType) -> Unit,
    onProviderToggle: (Boolean) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onReadOnlyChange: (Boolean) -> Unit,
    onTestApiKey: () -> Unit,
    onSaveChanges: () -> Unit,
    onOpenChat: () -> Unit,
    providerDropdownExpanded: Boolean,
    advancedExpanded: Boolean,
    onAdvancedToggle: (Boolean) -> Unit
) {
    Text(
        text = "AI Assistant",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = "Enable AI help for your SSH sessions. API keys are encrypted at rest with Android Keystore.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(16.dp))

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
                colors = SwitchDefaults.colors(
                    uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            )
            Column(modifier = Modifier.weight(1f)) {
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

        Divider(modifier = Modifier.padding(vertical = 4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Provider",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(80.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            ProviderDropdown(
                selected = provider,
                expanded = providerDropdownExpanded,
                onSelect = onProviderSelect,
                onToggle = onProviderToggle
            )
            Spacer(modifier = Modifier.weight(1f))
        }

        Divider(modifier = Modifier.padding(vertical = 4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "API Key",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(80.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            AiPasswordField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                provider = provider,
                modifier = Modifier.weight(1f)
            )
        }

        Divider(modifier = Modifier.padding(vertical = 4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(
                checked = readOnly,
                onCheckedChange = onReadOnlyChange,
                colors = SwitchDefaults.colors(
                    uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            )
            Column(modifier = Modifier.weight(1f)) {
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

        Divider(modifier = Modifier.padding(vertical = 4.dp))

        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable { onAdvancedToggle(!advancedExpanded) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Advanced",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                painter = painterResource(
                    if (advancedExpanded) R.drawable.ic_arrow_upward else R.drawable.ic_arrow_downward
                ),
                contentDescription = "Toggle advanced options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (advancedExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
            ) {
                Text(
                    text = "Base URL",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = onBaseUrlChange,
                    label = { Text("API base URL") },
                    placeholder = { Text(defaultBaseUrl) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 12.dp, end = 12.dp)
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(24.dp))

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onTestApiKey,
                enabled = apiKey.isNotBlank() && !isLoading,
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Text("Test API Key")
                }
            }
            Button(
                onClick = onSaveChanges,
                enabled = !isLoading,
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Text("Save Changes")
                }
            }
        }
        Button(
            onClick = onOpenChat,
            enabled = viewModel.isAiConfigured() && !isLoading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Open Chat")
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

    // Keep localExpanded in sync with external expanded changes
    LaunchedEffect(expanded) {
        localExpanded = expanded
    }

    Column {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    localExpanded = !localExpanded
                    onToggle(localExpanded)
                }
                .padding(horizontal = 12.dp, vertical = 10.dp)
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
    provider: AiProviderType,
    modifier: Modifier = Modifier
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("API Key") },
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
        modifier = modifier.fillMaxWidth(),
        supportingText = {
            Text(
                "Encrypted at rest with Android Keystore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    )
}
