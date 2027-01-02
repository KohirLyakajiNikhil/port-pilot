package com.portpilot.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.portpilot.app.AppViewModel
import com.portpilot.app.BuildConfig
import com.portpilot.app.R
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.Snippet
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    onOpenSessionLock: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenDocker: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsState()
    val knownHosts by viewModel.knownHosts.collectAsState()
    val sshKeys by viewModel.sshKeys.collectAsState()
    val selectedConnection by viewModel.selectedConnection.collectAsState()
    val isConnected = viewModel.isConnected(selectedConnection?.id ?: "")
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var expandedToolsSection by remember { mutableStateOf<String?>(null) }
    var expandedSshSection by remember { mutableStateOf<String?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var pendingNotifyPermission by remember { mutableStateOf(false) }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (pendingNotifyPermission) {
            pendingNotifyPermission = false
            viewModel.saveSettings(settings.copy(notifyCommandFinished = granted))
            if (!granted) {
                toast("Notification permission denied — alerts stay off")
            }
        }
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

    val sshConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val result = runCatching {
                context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Could not read the selected file")
            }
            result.onSuccess { text ->
                viewModel.importSshConfig(text) { imported, skipped ->
                    toast(
                        when {
                            imported == 0 -> "No new hosts found in the config"
                            else -> "Imported $imported host(s)" +
                                if (skipped > 0) " ($skipped skipped)" else ""
                        }
                    )
                }
            }.onFailure { e ->
                toast("Import failed: ${e.message ?: "invalid file"}")
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(8.dp))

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
                Spacer(modifier = Modifier.height(16.dp))
                SettingDropdown(
                    label = "Terminal color scheme",
                    value = settings.terminalColorScheme,
                    items = com.portpilot.app.terminal.TerminalSchemes.names,
                    onSelect = { value ->
                        viewModel.saveSettings(settings.copy(terminalColorScheme = value))
                    }
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Keep screen on in terminal",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Prevent the display from sleeping while a terminal is open",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.keepScreenOn,
                        onCheckedChange = { checked ->
                            viewModel.saveSettings(settings.copy(keepScreenOn = checked))
                        }
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Command suggestions",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "While typing, suggest matching commands from your history and snippets (fully local, tap to complete)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.terminalSuggestions,
                        onCheckedChange = { checked ->
                            viewModel.saveSettings(settings.copy(terminalSuggestions = checked))
                        }
                    )
                }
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-reconnect",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Reconnect automatically when a connection drops",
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
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Notify when commands finish",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Shows a notification with the result when a command completes while Port Pilot is in the background",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.notifyCommandFinished,
                        onCheckedChange = { checked ->
                            if (checked &&
                                android.os.Build.VERSION.SDK_INT >= 33 &&
                                !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
                            ) {
                                pendingNotifyPermission = true
                                notifyPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.saveSettings(settings.copy(notifyCommandFinished = checked))
                            }
                        }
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
                Spacer(modifier = Modifier.height(8.dp))
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_key),
                    title = "Known Hosts",
                    subtitle = if (knownHosts.isEmpty()) "No trusted server keys yet"
                    else "${knownHosts.size} trusted server key(s)",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = expandedSshSection == "knownhosts",
                    onClick = {
                        val opening = expandedSshSection != "knownhosts"
                        expandedSshSection = if (opening) "knownhosts" else null
                        if (opening) viewModel.loadKnownHosts()
                    }
                )
                if (expandedSshSection == "knownhosts") {
                    Spacer(modifier = Modifier.height(12.dp))
                    KnownHostsSettingsPage(viewModel = viewModel)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_key),
                    title = "SSH Keys",
                    subtitle = if (sshKeys.isEmpty()) "Generate an Ed25519 key on this device"
                    else "${sshKeys.size} saved key(s)",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = expandedSshSection == "sshkeys",
                    onClick = {
                        val opening = expandedSshSection != "sshkeys"
                        expandedSshSection = if (opening) "sshkeys" else null
                        if (opening) viewModel.loadSshKeys()
                    }
                )
                if (expandedSshSection == "sshkeys") {
                    Spacer(modifier = Modifier.height(12.dp))
                    SshKeysSettingsPage(viewModel = viewModel)
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // ===== Tools (inline accordion dropdowns) =====
            SettingsSection(title = "Tools") {
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_insert_drive_file),
                    title = "Command Library",
                    subtitle = "Save and run commands across servers",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = expandedToolsSection == "snippets",
                    onClick = {
                        expandedToolsSection = if (expandedToolsSection == "snippets") null else "snippets"
                    }
                )
                if (expandedToolsSection == "snippets") {
                    Spacer(modifier = Modifier.height(12.dp))
                    SnippetsSettingsPage(viewModel = viewModel)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_alt_route),
                    title = "Port Forwarding & Tunnels",
                    subtitle = "Forward local ports through an SSH connection",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = expandedToolsSection == "tunnels",
                    onClick = {
                        expandedToolsSection = if (expandedToolsSection == "tunnels") null else "tunnels"
                    }
                )
                if (expandedToolsSection == "tunnels") {
                    Spacer(modifier = Modifier.height(12.dp))
                    TunnelsSettingsPage(
                        connection = selectedConnection,
                        isConnected = isConnected,
                        viewModel = viewModel
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_refresh),
                    title = "Multi-Server Execution",
                    subtitle = "Run one command on several servers at once",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = expandedToolsSection == "multiserver",
                    onClick = {
                        expandedToolsSection = if (expandedToolsSection == "multiserver") null else "multiserver"
                    }
                )
                if (expandedToolsSection == "multiserver") {
                    Spacer(modifier = Modifier.height(12.dp))
                    MultiServerSettingsPage(viewModel = viewModel)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_dns),
                    title = "Docker",
                    subtitle = "Manage containers and images on the connected server",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = false,
                    onClick = onOpenDocker
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // ===== Security =====
            SettingsSection(title = "Security") {
                SettingsSectionButton(
                    icon = painterResource(R.drawable.ic_lock),
                    title = "Session Lock",
                    subtitle = "Lock the app with your device screen lock or biometrics",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isExpanded = false,
                    onClick = onOpenSessionLock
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
                    icon = painterResource(R.drawable.ic_insert_drive_file),
                    title = "Encrypted backup",
                    subtitle = "Password-protected backup of hosts and snippets",
                    onClick = onOpenBackup
                )
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsRow(
                    icon = painterResource(R.drawable.ic_terminal),
                    title = "Import OpenSSH config",
                    subtitle = "Read hosts from a ~/.ssh/config file (credentials added later)",
                    onClick = {
                        runCatching {
                            sshConfigLauncher.launch(arrayOf("*/*"))
                        }.onFailure {
                            toast("No file picker available")
                        }
                    }
                )
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsRow(
                    icon = painterResource(R.drawable.ic_delete_sweep),
                    title = "Clear all data",
                    subtitle = "Remove all connections, host keys, snippets, and cached data",
                    onClick = { showClearDialog = true }
                )
                Divider(modifier = Modifier.padding(vertical = 4.dp))
                SettingsRow(
                    icon = painterResource(R.drawable.ic_terminal),
                    title = "Troubleshooting log",
                    subtitle = if (settings.debugLogging)
                        "On — writes a local log file for diagnosing problems (never uploaded)"
                    else "Off",
                    onClick = {
                        viewModel.saveSettings(settings.copy(debugLogging = !settings.debugLogging))
                        toast(if (settings.debugLogging) "Debug log disabled" else "Debug log enabled")
                    }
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
        ClearDataDialog(
            onConfirm = {
                showClearDialog = false
                viewModel.clearAllData()
                toast("All local data cleared")
            },
            onDismiss = { showClearDialog = false }
        )
    }

    if (showLicensesDialog) {
        LicensesDialog(onDismiss = { showLicensesDialog = false })
    }
}

/** A settings sub-page shell: modern header with back arrow + scrollable page content. */
@Composable
private fun SettingsPageShell(
    title: String,
    description: String,
    icon: Int,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Modern header card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_downward),
                            contentDescription = "Back to settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 2
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        content()
    }
}

/** Clickable section button inside the main settings list. */
@Composable
private fun SettingsSectionButton(
    icon: Painter,
    title: String,
    subtitle: String,
    iconTint: Color,
    isExpanded: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .background(
                color = if (isExpanded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp)
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(36.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = if (isExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1
            )
        }
        Icon(
            painter = painterResource(if (isExpanded) R.drawable.ic_arrow_upward else R.drawable.ic_arrow_downward),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp)
        )
    }
}

// =====================================================================
// Snippets settings page (Command Library)
// =====================================================================

@Composable
private fun SnippetsSettingsPage(viewModel: AppViewModel) {
    val snippets by viewModel.snippets.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Snippet?>(null) }
    var editName by remember { mutableStateOf("") }
    var editCommand by remember { mutableStateOf("") }
    var editCategory by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        // FAB for add snippet
        if (snippets.isNotEmpty()) {
            LargeFloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = "Add snippet"
                )
            }
        }

        if (snippets.isEmpty()) {
            ModernEmptyState(
                icon = painterResource(R.drawable.ic_folder_off),
                title = "No snippets yet",
                subtitle = "Add your first command to reuse it across servers.",
                actionText = "Add snippet",
                onAction = { showAddDialog = true }
            )
            Spacer(modifier = Modifier.height(24.dp))
        } else {
            // Column + forEach: this page is inside a verticalScroll container,
            // where LazyColumn would crash with infinite-height constraints.
            Column(modifier = Modifier.fillMaxWidth()) {
                snippets.forEach { snippet ->
                    ModernSnippetCard(
                        snippet = snippet,
                        onEdit = {
                            editTarget = snippet
                            editName = snippet.name
                            editCommand = snippet.command
                            editCategory = snippet.category
                            showAddDialog = true
                        },
                        onExecute = { viewModel.executeSnippet(snippet) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(80.dp)) // room for FAB

        if (showAddDialog || editTarget != null) {
            SnippetDialog(
                onDismiss = {
                    showAddDialog = false
                    editTarget = null
                    editName = ""
                    editCommand = ""
                    editCategory = ""
                },
                onSave = { name, command, category, variables ->
                    val snippet = Snippet(
                        id = editTarget?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name,
                        command = command,
                        category = category,
                        variables = variables
                    )
                    viewModel.saveSnippet(snippet)
                    showAddDialog = false
                    editTarget = null
                    editName = ""
                    editCommand = ""
                    editCategory = ""
                },
                initialName = editName,
                initialCommand = editCommand,
                initialCategory = editCategory,
                isEditing = editTarget != null
            )
        }
    }
}

@Composable
private fun ModernSnippetCard(
    snippet: Snippet,
    onEdit: () -> Unit,
    onExecute: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = snippet.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                if (snippet.isFavorite) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_circle),
                        contentDescription = "Favorite",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = snippet.command,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp, horizontal = 8.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = snippet.category,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (snippet.variables.isNotEmpty()) {
                    Text(
                        text = "Variables: ${snippet.variables.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = "Edit snippet",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onExecute,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_send),
                        contentDescription = "Execute snippet",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

// =====================================================================
// Known hosts manager
// =====================================================================

@Composable
private fun KnownHostsSettingsPage(viewModel: AppViewModel) {
    val knownHosts by viewModel.knownHosts.collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            text = "Trusted host keys",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "These fingerprints are remembered after you approve a server. Remove one if a server was reinstalled or you no longer trust it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (knownHosts.isEmpty()) {
            Text(
                text = "No trusted hosts yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            knownHosts.forEach { record ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${record.host}:${record.port}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = record.keyType,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            SelectionContainer {
                                Text(
                                    text = record.fingerprint,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.deleteKnownHost(record) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = "Forget ${record.host}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(onClick = { showClearConfirm = true }) {
                Text("Remove all trusted keys")
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Remove all trusted keys?") },
            text = { Text("You will be asked to verify each server's fingerprint again on the next connection.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        viewModel.clearKnownHosts()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Remove all")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// =====================================================================
// SSH Keys manager settings page
// =====================================================================

@Composable
private fun SshKeysSettingsPage(viewModel: AppViewModel) {
    val sshKeys by viewModel.sshKeys.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showGenerateDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<com.portpilot.app.data.SshKeyRecord?>(null) }
    var exportCandidate by remember { mutableStateOf<com.portpilot.app.data.SshKeyRecord?>(null) }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val key = exportCandidate
        exportCandidate = null
        if (uri == null || key == null) return@rememberLauncherForActivityResult
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(key.privateKey.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open the selected file")
        }
        toast(
            if (result.isSuccess) "Private key exported — store it somewhere safe"
            else "Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
        )
    }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            text = "SSH identity keys",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Ed25519 keys are generated entirely on this device and encrypted with your phone's secure hardware. " +
                "Add the public key to ~/.ssh/authorized_keys on your servers, then pick the saved key in the " +
                "connection form (SSH Key → Use saved key).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = { showGenerateDialog = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Generate new key")
        }
        Spacer(modifier = Modifier.height(12.dp))

        if (sshKeys.isEmpty()) {
            Text(
                text = "No saved keys yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            sshKeys.forEach { key ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_key),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = key.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${key.algorithm} · " +
                                        if (key.encrypted) "passphrase protected" else "no passphrase",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        SelectionContainer {
                            Text(
                                text = key.fingerprint,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        key.publicKey.substringAfter(' ').take(24).let { head ->
                            if (head.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "$head…",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(key.publicKey))
                                    toast("Public key copied — add it to ~/.ssh/authorized_keys")
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_content_copy),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy public key", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { exportCandidate = key },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_upload),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Export", style = MaterialTheme.typography.labelSmall)
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(onClick = { deleteCandidate = key }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = "Delete ${key.name}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGenerateDialog) {
        GenerateSshKeyDialog(
            onGenerate = { name, comment, passphrase ->
                showGenerateDialog = false
                viewModel.generateSshKey(
                    name = name,
                    comment = comment,
                    passphrase = passphrase,
                    onResult = { key ->
                        if (key != null) toast("Key \"${key.name}\" generated")
                    },
                    onError = { error -> toast("Key generation failed: $error") }
                )
            },
            onDismiss = { showGenerateDialog = false }
        )
    }

    deleteCandidate?.let { key ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete key \"${key.name}\"?") },
            text = {
                Text(
                    "The private key is removed from this device and cannot be recovered. " +
                        "Connections using it will need a new key."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSshKey(key.id)
                        deleteCandidate = null
                        toast("Key deleted")
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    exportCandidate?.let { key ->
        AlertDialog(
            onDismissRequest = { exportCandidate = null },
            title = { Text("Export private key?") },
            text = {
                Text(
                    "\"${key.name}\" will be saved as an unencrypted .pem file. " +
                        "Anyone with this file can log in as you on the servers that trust it. " +
                        "Keep it out of shared folders and delete it after importing."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = key.name.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-')
                        runCatching {
                            exportLauncher.launch("port-pilot-$name.pem")
                        }.onFailure { toast("No file picker available") }
                    }
                ) {
                    Text("Export")
                }
            },
            dismissButton = {
                TextButton(onClick = { exportCandidate = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun GenerateSshKeyDialog(
    onGenerate: (name: String, comment: String, passphrase: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("port-pilot") }
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var showConfirmPassphrase by remember { mutableStateOf(false) }

    val nameValid = name.trim().length in 1..60
    val passphrasesMatch = passphrase == confirmPassphrase
    val canGenerate = nameValid && passphrasesMatch

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate SSH key") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Key name") },
                    placeholder = { Text("e.g. My laptop key") },
                    supportingText = { Text("Shown in the key list") },
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Comment (optional)") },
                    placeholder = { Text("user@device") },
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Passphrase (optional)") },
                    placeholder = { Text("Leave empty for no passphrase") },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                painter = painterResource(
                                    if (showPassphrase) R.drawable.ic_visibility_off
                                    else R.drawable.ic_visibility
                                ),
                                contentDescription = if (showPassphrase) "Hide" else "Show"
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirmPassphrase,
                    onValueChange = { confirmPassphrase = it },
                    label = { Text("Confirm passphrase") },
                    singleLine = true,
                    isError = confirmPassphrase.isNotEmpty() && !passphrasesMatch,
                    supportingText = {
                        if (confirmPassphrase.isNotEmpty() && !passphrasesMatch) {
                            Text("Passphrases do not match")
                        }
                    },
                    visualTransformation = if (showConfirmPassphrase) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showConfirmPassphrase = !showConfirmPassphrase }) {
                            Icon(
                                painter = painterResource(
                                    if (showConfirmPassphrase) R.drawable.ic_visibility_off
                                    else R.drawable.ic_visibility
                                ),
                                contentDescription = if (showConfirmPassphrase) "Hide" else "Show"
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "The private key never leaves this device. Export the public key to your servers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onGenerate(name.trim(), comment.trim(), passphrase) },
                enabled = canGenerate
            ) {
                Text("Generate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

// =====================================================================
// Tunnels (port forwarding) settings page
// =====================================================================

@Composable
private fun TunnelsSettingsPage(
    connection: com.portpilot.app.data.Connection?,
    isConnected: Boolean,
    viewModel: AppViewModel
) {
    val tunnels by viewModel.tunnels.collectAsState()
    val tunnelError by viewModel.tunnelError.collectAsState()
    var tunnelType by remember { mutableStateOf(com.portpilot.app.data.Tunnel.TunnelType.LOCAL) }
    var localPort by remember { mutableStateOf("") }
    var remoteHost by remember { mutableStateOf("localhost") }
    var remotePort by remember { mutableStateOf("8080") }

    val canAdd = isConnected && when (tunnelType) {
        com.portpilot.app.data.Tunnel.TunnelType.LOCAL ->
            (localPort.toIntOrNull() ?: 0) in 1..65535 &&
                remoteHost.isNotBlank() &&
                (remotePort.toIntOrNull() ?: 0) in 1..65535
        com.portpilot.app.data.Tunnel.TunnelType.REMOTE ->
            (remotePort.toIntOrNull() ?: 0) in 1..65535 &&
                (localPort.toIntOrNull() ?: 0) in 1..65535
        com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC ->
            (localPort.toIntOrNull() ?: 0) in 1..65535
    }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        if (!isConnected || connection == null) {
            ModernEmptyState(
                icon = painterResource(R.drawable.ic_wifi_off),
                title = "Connect to a server first",
                subtitle = "Open a connection from the Hosts screen, then port forwarding will be available here."
            )
            Spacer(modifier = Modifier.height(24.dp))
        } else {
            AddTunnelCard(
                connectionName = "${connection.username}@${connection.host}:${connection.port}",
                tunnelType = tunnelType,
                onTypeChange = { tunnelType = it },
                localPort = localPort,
                remoteHost = remoteHost,
                remotePort = remotePort,
                onLocalPortChange = { localPort = it.filter(Char::isDigit).take(5) },
                onRemoteHostChange = { remoteHost = it },
                onRemotePortChange = { remotePort = it.filter(Char::isDigit).take(5) },
                canAdd = canAdd,
                onAdd = {
                    val lp = localPort.toIntOrNull()
                    val rp = remotePort.toIntOrNull()
                    when (tunnelType) {
                        com.portpilot.app.data.Tunnel.TunnelType.LOCAL ->
                            if (lp != null && rp != null) {
                                viewModel.addTunnel(lp, remoteHost.trim(), rp)
                                localPort = ""
                            }
                        com.portpilot.app.data.Tunnel.TunnelType.REMOTE ->
                            if (lp != null && rp != null) {
                                viewModel.addTunnel(lp, remoteHost.trim(), rp, com.portpilot.app.data.Tunnel.TunnelType.REMOTE)
                                localPort = ""
                            }
                        com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC ->
                            if (lp != null) {
                                viewModel.addTunnel(lp, "", 0, com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC)
                                localPort = ""
                            }
                    }
                },
                error = tunnelError
            )
            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Active Tunnels",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (tunnels.isEmpty()) {
                ModernEmptyState(
                    icon = painterResource(R.drawable.ic_wifi_off),
                    title = "No active tunnels",
                    subtitle = "Incoming connections to a local port are forwarded to the remote host through the SSH server."
                )
            } else {
                // Use Column + forEach instead of LazyColumn: this page lives inside a
                // vertically scrollable Column, and LazyColumn cannot be measured with
                // infinite height constraints (crashes when the list becomes non-empty).
                Column(modifier = Modifier.fillMaxWidth()) {
                    tunnels.forEach { tunnel ->
                        ModernTunnelRow(
                            tunnel = tunnel,
                            onRemove = { viewModel.removeTunnel(tunnel.id) }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            AboutTunnelsCard()
        }
    }
}

@Composable
private fun ModernEmptyState(
    icon: androidx.compose.ui.graphics.painter.Painter,
    title: String,
    subtitle: String,
    actionText: String? = null,
    onAction: () -> Unit = {}
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (actionText.isNullOrEmpty().not()) {
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(actionText ?: "")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTunnelCard(
    connectionName: String,
    tunnelType: com.portpilot.app.data.Tunnel.TunnelType,
    onTypeChange: (com.portpilot.app.data.Tunnel.TunnelType) -> Unit,
    localPort: String,
    remoteHost: String,
    remotePort: String,
    onLocalPortChange: (String) -> Unit,
    onRemoteHostChange: (String) -> Unit,
    onRemotePortChange: (String) -> Unit,
    canAdd: Boolean,
    onAdd: () -> Unit,
    error: String?
) {
    val type = tunnelType
    fun typeLabel(t: com.portpilot.app.data.Tunnel.TunnelType): String = when (t) {
        com.portpilot.app.data.Tunnel.TunnelType.LOCAL -> "Local"
        com.portpilot.app.data.Tunnel.TunnelType.REMOTE -> "Remote"
        com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC -> "SOCKS"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_alt_route),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add New Tunnel",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = connectionName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            // Tunnel type selector
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                com.portpilot.app.data.Tunnel.TunnelType.entries.forEachIndexed { index, t ->
                    SegmentedButton(
                        selected = type == t,
                        onClick = { onTypeChange(t) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = 3),
                        label = { Text(typeLabel(t)) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when (type) {
                    com.portpilot.app.data.Tunnel.TunnelType.LOCAL ->
                        "ssh -L: this device opens the port; connections go through the server to the remote host."
                    com.portpilot.app.data.Tunnel.TunnelType.REMOTE ->
                        "ssh -R: the server listens on the remote port and forwards connections back to this device's local port."
                    com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC ->
                        "ssh -D: this device runs a SOCKS5 proxy on the local port; each app connection is tunneled."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            when (type) {
                com.portpilot.app.data.Tunnel.TunnelType.LOCAL -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = localPort,
                            onValueChange = onLocalPortChange,
                            label = { Text("Local Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = remotePort,
                            onValueChange = onRemotePortChange,
                            label = { Text("Remote Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = remoteHost,
                        onValueChange = onRemoteHostChange,
                        label = { Text("Remote Host") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                com.portpilot.app.data.Tunnel.TunnelType.REMOTE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = remotePort,
                            onValueChange = onRemotePortChange,
                            label = { Text("Port on server") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = localPort,
                            onValueChange = onLocalPortChange,
                            label = { Text("Port on device") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = remoteHost,
                        onValueChange = onRemoteHostChange,
                        label = { Text("Bind address on server (optional)") },
                        placeholder = { Text("leave empty for localhost") },
                        supportingText = { Text("Non-local addresses need GatewayPorts on the server") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC -> {
                    OutlinedTextField(
                        value = localPort,
                        onValueChange = onLocalPortChange,
                        label = { Text("SOCKS5 port on device") },
                        supportingText = { Text("Point apps at 127.0.0.1 on this port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onAdd,
                    enabled = canAdd
                ) {
                    Text("Add Tunnel")
                }
            }
            if (error != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ModernTunnelRow(
    tunnel: com.portpilot.app.data.Tunnel,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (tunnel.isActive) {
                MaterialTheme.colorScheme.success.copy(alpha = 0.08f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: local port badge
            Box(
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "${tunnel.localPort}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            // Middle: route info (semantics depend on the tunnel type)
            Column(modifier = Modifier.weight(1f)) {
                when (tunnel.type) {
                    com.portpilot.app.data.Tunnel.TunnelType.LOCAL -> {
                        Text(
                            text = "Local port ${tunnel.localPort}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "→ ${tunnel.remoteHost}:${tunnel.remotePort}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    com.portpilot.app.data.Tunnel.TunnelType.REMOTE -> {
                        Text(
                            text = "Server port ${tunnel.remotePort}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "→ device port ${tunnel.localPort}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    com.portpilot.app.data.Tunnel.TunnelType.DYNAMIC -> {
                        Text(
                            text = "SOCKS5 port ${tunnel.localPort}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "→ dynamic through the server",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // Right: status chip — fixed size, never wraps
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (tunnel.isActive) {
                    MaterialTheme.colorScheme.success.copy(alpha = 0.18f)
                } else {
                    MaterialTheme.colorScheme.warning.copy(alpha = 0.18f)
                }
            ) {
                Text(
                    text = if (tunnel.isActive) "Active" else "Starting…",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (tunnel.isActive) {
                        MaterialTheme.colorScheme.success
                    } else {
                        MaterialTheme.colorScheme.warning
                    },
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            // Delete
            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = "Remove tunnel",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun AboutTunnelsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "About Port Forwarding",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Local (-L) opens a port on this device and routes it through the server. " +
                    "Remote (-R) asks the server to listen on a port and forward back to this device. " +
                    "SOCKS (-D) turns this device's port into a SOCKS5 proxy tunneled through the server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// =====================================================================
// Multi-Server execution settings page
// =====================================================================

@Composable
private fun MultiServerSettingsPage(viewModel: AppViewModel) {
    val connections by viewModel.connections.collectAsState()
    val executions by viewModel.multiServerExecutions.collectAsState()
    var commandText by remember { mutableStateOf("") }
    var selectedServers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showExecutionDialog by remember { mutableStateOf(false) }
    var execTarget by remember { mutableStateOf<com.portpilot.app.data.MultiServerExecution?>(null) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Command to execute on selected servers") },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    if (commandText.isNotBlank() && selectedServers.isNotEmpty()) {
                        viewModel.executeMultiServer(commandText, selectedServers.toList())
                        commandText = ""
                        selectedServers = emptySet()
                    }
                },
                enabled = commandText.isNotBlank() && selectedServers.isNotEmpty()
            ) {
                Text("Execute")
            }
        }
        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Select Servers (${selectedServers.size} of ${connections.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (connections.isEmpty()) {
            ModernEmptyState(
                icon = painterResource(R.drawable.ic_folder_off),
                title = "No servers configured",
                subtitle = "Add a connection from the Hosts screen first."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(240.dp)
            ) {
                items(connections) { conn ->
                    val isSelected = selectedServers.contains(conn.id)
                    ModernServerRow(
                        connection = conn,
                        isSelected = isSelected,
                        onToggle = {
                            selectedServers = if (selectedServers.contains(conn.id)) {
                                selectedServers - conn.id
                            } else {
                                selectedServers + conn.id
                            }
                        }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Execution History",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (executions.isNotEmpty()) {
                TextButton(onClick = { showClearHistoryDialog = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete_sweep),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (executions.isEmpty()) {
            Text(
                text = "No executions yet. Run a command on selected servers.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            // Column + forEach: inside verticalScroll container, LazyColumn would crash.
            Column(modifier = Modifier.fillMaxWidth()) {
                executions.forEach { exec ->
                    ModernExecutionCard(exec = exec)
                }
            }
        }

        if (showExecutionDialog && execTarget != null) {
            ExecutionDialog(
                exec = execTarget!!,
                onDismiss = { showExecutionDialog = false; execTarget = null }
            )
        }

        if (showClearHistoryDialog) {
            AlertDialog(
                onDismissRequest = { showClearHistoryDialog = false },
                title = { Text("Clear execution history?") },
                text = {
                    Text(
                        "This removes all ${executions.size} saved multi-server run(s) from this device. " +
                            "Running commands are not stopped."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.clearMultiServerExecutions()
                            showClearHistoryDialog = false
                            Toast.makeText(context, "Execution history cleared", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Clear all", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearHistoryDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun ModernServerRow(
    connection: com.portpilot.app.data.Connection,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    val isConnected = connection.isConnected
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clickable { onToggle() },
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggle() }
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = connection.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${connection.username}@${connection.host}:${connection.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                painter = painterResource(
                    if (isConnected) R.drawable.ic_check_circle else R.drawable.ic_circle
                ),
                contentDescription = null,
                tint = if (isConnected) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun ModernExecutionCard(
    exec: com.portpilot.app.data.MultiServerExecution
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = exec.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp, horizontal = 8.dp)
                        .background(
                            when (exec.status) {
                                com.portpilot.app.data.MultiServerExecution.MultiServerStatus.COMPLETED -> MaterialTheme.colorScheme.success.copy(alpha = 0.15f)
                                com.portpilot.app.data.MultiServerExecution.MultiServerStatus.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.15f)
                                com.portpilot.app.data.MultiServerExecution.MultiServerStatus.RUNNING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f)
                            },
                            RoundedCornerShape(8.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = exec.status.name,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium
                        ),
                        color = when (exec.status) {
                            com.portpilot.app.data.MultiServerExecution.MultiServerStatus.COMPLETED -> MaterialTheme.colorScheme.success
                            com.portpilot.app.data.MultiServerExecution.MultiServerStatus.FAILED -> MaterialTheme.colorScheme.error
                            com.portpilot.app.data.MultiServerExecution.MultiServerStatus.RUNNING -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = exec.command,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(14.dp))
            if (exec.results.isEmpty() && exec.status == com.portpilot.app.data.MultiServerExecution.MultiServerStatus.RUNNING) {
                Text(
                    text = "Running…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                exec.results.forEachIndexed { index, result ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = result.serverName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(120.dp)
                        )
                        Text(
                            text = if (result.success) "✓ Exit: ${result.exitCode}" else "✗ Exit: ${result.exitCode}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            ),
                            color = if (result.success) MaterialTheme.colorScheme.success else MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = result.output.take(4000),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    )
                    if (index < exec.results.lastIndex) {
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

// =====================================================================
// Shared dialogs & helpers
// =====================================================================

@Composable
private fun ClearDataDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear all data?") },
        text = {
            Text(
                "This removes all saved connections, host keys, snippets and settings, " +
                    "and clears cached data. This cannot be undone."
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Clear")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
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
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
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
private fun LargeFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    content: @Composable () -> Unit
) {
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier,
        containerColor = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
    ) {
        content()
    }
}

// =====================================================================
// Main settings section & row helpers
// =====================================================================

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
            .padding(vertical = 8.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingDropdown(
    label: String,
    value: String,
    items: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )
        // Overlay popup with its own scroll: the options list scrolls
        // independently instead of expanding inline and fighting the page scroll.
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item) },
                    onClick = {
                        expanded = false
                        onSelect(item)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    leadingIcon = if (item == value) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.ic_check_circle),
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null
                )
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
    var text by remember { mutableStateOf(value) }

    LaunchedEffect(value) {
        if (text.toIntOrNull() != value.toIntOrNull()) {
            text = value
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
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

@Composable
private fun SnippetDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, List<String>) -> Unit,
    initialName: String,
    initialCommand: String,
    initialCategory: String,
    isEditing: Boolean
) {
    var name by remember { mutableStateOf(initialName) }
    var command by remember { mutableStateOf(initialCommand) }
    var category by remember { mutableStateOf(initialCategory) }
    var variables by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "Edit Snippet" else "New Snippet") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                androidx.compose.material3.TextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                androidx.compose.material3.TextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("Command") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                androidx.compose.material3.TextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                androidx.compose.material3.TextField(
                    value = variables,
                    onValueChange = { variables = it },
                    label = { Text("Variables (comma-separated)") },
                    placeholder = { Text("e.g. server,port") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val varList = variables.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    onSave(name, command, category, varList)
                },
                enabled = name.isNotBlank() && command.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ExecutionDialog(
    exec: com.portpilot.app.data.MultiServerExecution,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Execution: ${exec.name}") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Status: ${exec.status.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Command: ${exec.command}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                exec.results.forEach { result ->
                    Text(
                        text = "${result.serverName}: ${if (result.success) "✓" else "✗"} Exit: ${result.exitCode}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
