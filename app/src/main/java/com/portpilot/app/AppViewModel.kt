package com.portpilot.app

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.portpilot.app.data.Alert
import com.portpilot.app.data.AlertRule
import com.portpilot.app.data.AiConfiguration
import com.portpilot.app.data.AiMessage
import com.portpilot.app.data.Connection
import com.portpilot.app.data.SnippetExecution
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ConnectionStatus
import com.portpilot.app.data.HostKeyRecord
import com.portpilot.app.data.HostKeyRepository
import com.portpilot.app.data.PendingHostKey
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.ServiceStatus
import com.portpilot.app.data.SftpUiState
import com.portpilot.app.data.Snippet
import com.portpilot.app.data.Tunnel
import com.portpilot.app.service.SshConnectionManager
import com.portpilot.app.service.SshService
import com.portpilot.app.service.AiProviderFactory
import com.portpilot.app.data.AiProposal
import com.portpilot.app.service.AiTestResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val connectionManager = SshConnectionManager.getInstance(application)
    private val appContext = application.applicationContext

    private val _connections = MutableStateFlow<List<Connection>>(emptyList())
    val connections: StateFlow<List<Connection>> = _connections.asStateFlow()

    private val _selectedConnection = MutableStateFlow<Connection?>(null)
    val selectedConnection: StateFlow<Connection?> = _selectedConnection.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _status = MutableStateFlow<ConnectionStatus?>(null)
    val status: StateFlow<ConnectionStatus?> = _status.asStateFlow()

    private val _pendingHostKey = MutableStateFlow<PendingHostKey?>(null)
    val pendingHostKey: StateFlow<PendingHostKey?> = _pendingHostKey.asStateFlow()

    private val _serverStats = MutableStateFlow<ServerStats?>(null)
    val serverStats: StateFlow<ServerStats?> = _serverStats.asStateFlow()

    private val _cpuHistory = MutableStateFlow<List<Float>>(emptyList())
    val cpuHistory: StateFlow<List<Float>> = _cpuHistory.asStateFlow()

    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private val _shellOutput = MutableStateFlow<String?>(null)
    val shellOutput: StateFlow<String?> = _shellOutput.asStateFlow()

    private var shellScopeJob: Job? = null

    private val _sftpState = MutableStateFlow(SftpUiState())
    val sftpState: StateFlow<SftpUiState> = _sftpState.asStateFlow()

    private val _tunnels = MutableStateFlow<List<Tunnel>>(emptyList())
    val tunnels: StateFlow<List<Tunnel>> = _tunnels.asStateFlow()

    private val _tunnelError = MutableStateFlow<String?>(null)
    val tunnelError: StateFlow<String?> = _tunnelError.asStateFlow()

    private val _snippets = MutableStateFlow<List<Snippet>>(emptyList())
    val snippets: StateFlow<List<Snippet>> = _snippets.asStateFlow()

    private val _snippetExecutions = MutableStateFlow<List<SnippetExecution>>(emptyList())
    val snippetExecutions: StateFlow<List<SnippetExecution>> = _snippetExecutions.asStateFlow()

    private val _alertRules = MutableStateFlow<List<AlertRule>>(emptyList())
    val alertRules: StateFlow<List<AlertRule>> = _alertRules.asStateFlow()

    private val _alerts = MutableStateFlow<List<Alert>>(emptyList())
    val alerts: StateFlow<List<Alert>> = _alerts.asStateFlow()

    private val _aiConfiguration = MutableStateFlow(AiConfiguration())
    val aiConfiguration: StateFlow<AiConfiguration> = _aiConfiguration.asStateFlow()

    private val _aiLoading = MutableStateFlow(false)
    val aiLoading: StateFlow<Boolean> = _aiLoading.asStateFlow()

    private val _aiConfigured = MutableStateFlow(false)
    val aiConfigured: StateFlow<Boolean> = _aiConfigured.asStateFlow()

    private val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    private val _aiTestResult = MutableStateFlow<AiTestResult?>(null)
    val aiTestResult: StateFlow<AiTestResult?> = _aiTestResult.asStateFlow()

    private val _testResult = MutableStateFlow<ConnectionStatus?>(null)
    val testResult: StateFlow<ConnectionStatus?> = _testResult.asStateFlow()

    private val _aiMessages = MutableStateFlow<List<AiMessage>>(emptyList())
    val aiMessages: StateFlow<List<AiMessage>> = _aiMessages.asStateFlow()

    private var statsJob: Job? = null
    private var statsInFlight = false
    private var sftpRequestId = 0L

    init {
        ConnectionRepository.initialize(application)
        HostKeyRepository.initialize(application)
        loadConnections()
        loadSnippets()
        loadAlertRules()
        loadAiConfiguration()
    }

    fun loadAiConfiguration() {
        viewModelScope.launch {
            _aiConfiguration.value = ConnectionRepository.loadAiConfiguration()
            _aiConfigured.value = isAiConfigured()
        }
    }

    fun loadConnections() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val stored = ConnectionRepository.loadConnections()
                val synced = stored.map { conn ->
                    val live = connectionManager.isConnected(conn.id)
                    if (conn.isConnected != live) conn.copy(isConnected = live) else conn
                }
                _connections.value = synced
                val lastActive = ConnectionRepository.getLastActive()
                val currentId = _selectedConnection.value?.id ?: lastActive
                val selected = currentId?.let { id -> synced.firstOrNull { it.id == id } }
                _selectedConnection.value = selected
                if (selected != null && connectionManager.isConnected(selected.id)) {
                    ensureStatsMonitoring(selected.id)
                }
            } catch (_: Exception) {
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun saveConnection(connection: Connection) {
        viewModelScope.launch {
            val existing = _connections.value.firstOrNull { it.id == connection.id }
            val toSave = if (existing != null) connection.copy(isConnected = false) else connection
            try {
                if (existing != null) {
                    connectionManager.disconnect(toSave.id)
                    ConnectionRepository.saveConnection(toSave)
                    if (_selectedConnection.value?.id == toSave.id) {
                        _selectedConnection.value = toSave
                        _status.value = null
                        _pendingHostKey.value = null
                        stopStatsMonitoring()
                        resetSftpState()
                        _tunnels.value = emptyList()
                        _tunnelError.value = null
                        appendTerminal(listOf("", "— Connection details updated. Reconnect to apply them —"))
                    }
                } else {
                    ConnectionRepository.saveConnection(toSave)
                }
            } catch (e: Exception) {
                _status.value = ConnectionStatus(
                    connectionId = toSave.id,
                    isConnected = false,
                    status = "error",
                    errorMessage = "Could not save connection: ${e.message ?: "storage error"}"
                )
            }
            loadConnections()
        }
    }

    fun deleteConnection(id: String) {
        viewModelScope.launch {
            connectionManager.disconnect(id)
            ConnectionRepository.deleteConnection(id)
            if (_pendingHostKey.value?.connectionId == id) _pendingHostKey.value = null
            if (_selectedConnection.value?.id == id) {
                _selectedConnection.value = null
                _status.value = null
                stopStatsMonitoring()
                resetSftpState()
                _tunnels.value = emptyList()
                _tunnelError.value = null
                _terminalHistory.value = emptyList()
            }
            loadConnections()
        }
    }

    fun selectConnection(connection: Connection) {
        val changed = _selectedConnection.value?.id != connection.id
        if (changed) {
            resetSftpState()
            _tunnelError.value = null
        }
        _selectedConnection.value = connection
        viewModelScope.launch { ConnectionRepository.setLastActive(connection.id) }
    }

    fun connect(connection: Connection) {
        _pendingHostKey.value = null
        _selectedConnection.value = connection
        _status.value = ConnectionStatus(connection.id, false, "connecting")
        _serverStats.value = null
        _cpuHistory.value = emptyList()
        _tunnelError.value = null
        _tunnels.value = emptyList()
        resetSftpState()
        startForegroundService()
        connectionManager.connect(connection) { status ->
            _status.value = status
            if (status.pendingHostKey != null) {
                _pendingHostKey.value = status.pendingHostKey
            }
            loadConnections()
            if (status.isConnected) {
                _terminalHistory.value = listOf(
                    "— Connected to ${connection.username}@${connection.host}:${connection.port} —"
                )
                startStatsMonitoring(connection.id)
                connectionManager.enableAutoReconnect(connection.id, connection)
            } else {
                appendTerminal(listOf("— Connection failed: ${status.errorMessage ?: "unknown error"} —"))
                if (_selectedConnection.value?.id == connection.id) {
                    stopStatsMonitoring()
                }
                if (status.pendingHostKey != null) resetSftpState()
            }
        }
    }

    fun testConnection(connection: Connection) {
        _testResult.value = ConnectionStatus(connection.id, false, "testing")
        viewModelScope.launch {
            val result = connectionManager.testConnection(connection)
            withContext(Dispatchers.Main) {
                _testResult.value = result
                _status.value = result
            }
        }
    }

    fun trustPendingHostKey() {
        val pending = _pendingHostKey.value ?: return
        _pendingHostKey.value = null
        viewModelScope.launch {
            val saved = runCatching {
                HostKeyRepository.save(
                    HostKeyRecord(
                        host = pending.host,
                        port = pending.port,
                        keyType = pending.keyType,
                        fingerprint = pending.fingerprint
                    )
                )
            }.isSuccess
            if (!saved) {
                _status.value = ConnectionStatus(
                    connectionId = pending.connectionId,
                    isConnected = false,
                    status = "error",
                    errorMessage = "Could not save the server host key"
                )
                return@launch
            }
            val connection = _connections.value.firstOrNull { it.id == pending.connectionId }
                ?: _selectedConnection.value?.takeIf { it.id == pending.connectionId }
            if (connection != null) connect(connection)
        }
    }

    fun dismissPendingHostKey() {
        _pendingHostKey.value = null
    }

    fun disconnect(connectionId: String? = null) {
        val id = connectionId ?: _selectedConnection.value?.id ?: return
        connectionManager.disconnect(id)
        connectionManager.disableAutoReconnect(id)
        if (_pendingHostKey.value?.connectionId == id) _pendingHostKey.value = null
        viewModelScope.launch {
            runCatching { ConnectionRepository.setConnectionStatus(id, false) }
            if (_selectedConnection.value?.id == id) {
                _status.value = ConnectionStatus(id, false, "disconnected")
                stopStatsMonitoring()
                resetSftpState()
                _tunnels.value = emptyList()
                _tunnelError.value = null
                appendTerminal(listOf("", "— Disconnected —"))
            }
            loadConnections()
        }
    }

    fun executeCommand(command: String, callback: (String) -> Unit = {}) {
        val conn = _selectedConnection.value ?: return
        appendTerminal(listOf("\$ $command"))
        connectionManager.executeCommand(conn.id, command) { output ->
            appendTerminal(output.lines())
            callback(output)
        }
    }

    fun clearTerminal() {
        _terminalHistory.value = emptyList()
    }

    // ------------------------------------------------------------------ interactive shell / PTY

    fun startShell(connectionId: String, onOutput: (String) -> Unit) {
        connectionManager.startShell(connectionId, onOutput) { started ->
            if (!started) {
                _shellOutput.value = null
            }
        }
    }

    fun sendShellInput(connectionId: String, text: String) {
        connectionManager.sendShellInput(connectionId, text)
    }

    fun closeShell(connectionId: String) {
        connectionManager.closeShell(connectionId)
        shellScopeJob?.cancel()
        shellScopeJob = null
        _shellOutput.value = null
    }

    fun isShellOpen(connectionId: String): Boolean {
        return connectionManager.isShellOpen(connectionId)
    }

    fun appendShellOutput(text: String?) {
        _shellOutput.value = text
    }

    fun appendAiUserMessage(text: String) {
        appendTerminal(listOf(text))
    }

    fun sendAiMessage(text: String) {
        val conn = _selectedConnection.value ?: return
        val stats = _serverStats.value

        val context = buildString {
            append("You are assisting with an SSH session to ")
            append(conn.host)
            append(":${conn.port} as ${conn.username}.\n")
            if (stats != null) {
                append("Current stats: CPU ${stats.cpuPercent.toInt()}%, RAM ${stats.ramUsedMB}/${stats.ramTotalMB} MB, ")
                append("disk ${stats.diskUsedMB}/${stats.diskTotalMB} MB, load ${stats.loadAverage.joinToString(",")}.\n")
            }
            append("Read-only mode: ${true}. Require approval: true.\n")
            append("Never suggest or run destructive commands without warning.\n")
        }

        val systemMsg = AiMessage(AiMessage.AiRole.SYSTEM, context)
        val userMsg = AiMessage(AiMessage.AiRole.USER, text)
        val history = _aiMessages.value.takeLast(20)
        val messages = listOf(systemMsg) + history + listOf(userMsg)

        _aiLoading.value = true
        _aiError.value = null

        viewModelScope.launch {
            try {
                val config = _aiConfiguration.value
                if (!config.enabled || config.apiKey.isBlank()) {
                    val response = "AI is not enabled or no API key is configured. Please set up AI in Settings first."
                    withContext(Dispatchers.Main) {
                        _aiLoading.value = false
                        val assistantMsg = AiMessage(
                            AiMessage.AiRole.ASSISTANT,
                            response
                        )
                        _aiMessages.value = _aiMessages.value + assistantMsg
                    }
                    return@launch
                }

                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build()
                val provider = AiProviderFactory.forType(config.provider)
                val proposal = provider.chat(config, messages, client)

                withContext(Dispatchers.Main) {
                    _aiLoading.value = false
                    when (proposal) {
                        is AiProposal.Command -> {
                            val assistantMsg = AiMessage(
                                AiMessage.AiRole.ASSISTANT,
                                proposal.explanation,
                                proposedCommand = proposal.command
                            )
                            _aiMessages.value = _aiMessages.value + assistantMsg
                        }
                        is AiProposal.Text -> {
                            val assistantMsg = AiMessage(
                                AiMessage.AiRole.ASSISTANT,
                                proposal.text,
                                proposedCommand = extractCommand(proposal.text)
                            )
                            _aiMessages.value = _aiMessages.value + assistantMsg
                        }
                        is AiProposal.Error -> {
                            _aiError.value = proposal.message
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _aiLoading.value = false
                    _aiError.value = "Assistant request failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        }
    }

    private fun extractCommand(text: String): String? {
        // Extract a command from a code block prefixed with $
        val codeBlock = Regex("""(?s)\$\s*```([^`]*)```""").find(text)?.groupValues?.getOrNull(1)?.trim()
        if (codeBlock?.isNotBlank() == true) return codeBlock
        // Fallback: look for a line starting with $
        val dollarLine = text.lines().firstOrNull { it.trimStart().startsWith("$ ") }
            ?.trimStart()
            ?.removePrefix("$")
            ?.trim()
        return dollarLine?.takeIf { it.isNotBlank() }
    }

    fun runApprovedAiCommand(command: String) {
        val conn = _selectedConnection.value ?: return
        if (!connectionManager.isConnected(conn.id)) {
            _aiError.value = "Not connected to a server."
            return
        }
        appendAiUserMessage("(approved) $command")
        executeCommand(command) { output ->
            val messages = _aiMessages.value.toMutableList()
            val lastIdx = messages.lastIndex
            if (lastIdx >= 0) {
                val last = messages[lastIdx]
                if (last.proposedCommand != null) {
                    messages[lastIdx] = last.copy(commandApproved = true, commandOutput = output)
                }
            }
            _aiMessages.value = messages
            appendTerminal(listOf("[AI] \$ $command", output))
        }
    }

    private fun appendTerminal(lines: List<String>) {
        if (lines.isEmpty()) return
        val cleaned = lines.map { it.take(MAX_TERMINAL_LINE_CHARS) }
        _terminalHistory.value = (_terminalHistory.value + cleaned).takeLast(MAX_TERMINAL_LINES)
    }

    fun refreshStats() {
        val conn = _selectedConnection.value ?: return
        fetchStats(conn.id)
    }

    // ------------------------------------------------------------------ SFTP

    fun refreshSftp(path: String) {
        val normalized = normalizeSftpPath(path)
        val conn = _selectedConnection.value
        val requestId = ++sftpRequestId

        if (conn == null || !connectionManager.isConnected(conn.id)) {
            _sftpState.value = SftpUiState(path = normalized, error = "Not connected")
            return
        }

        _sftpState.value = SftpUiState(path = normalized, isLoading = true)
        connectionManager.listFiles(conn.id, normalized) { result ->
            if (requestId != sftpRequestId) return@listFiles
            _sftpState.value = result.fold(
                onSuccess = { files ->
                    SftpUiState(path = normalized, files = files, isLoading = false)
                },
                onFailure = { error ->
                    SftpUiState(
                        path = normalized,
                        isLoading = false,
                        error = error.message?.takeIf { it.isNotBlank() } ?: "Could not list files"
                    )
                }
            )
        }
    }

    fun mkdir(path: String, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.mkdir(conn.id, path) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun uploadFile(localPath: String, remotePath: String, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.upload(conn.id, localPath, remotePath) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun downloadFile(remotePath: String, localPath: String, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.download(conn.id, remotePath, localPath) { ok ->
            callback(ok)
        }
    }

    fun renameFile(oldPath: String, newPath: String, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.rename(conn.id, oldPath, newPath) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun deleteFile(path: String, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.deleteFile(conn.id, path) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun chmodFile(path: String, permissions: String, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.chmod(conn.id, path, permissions) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    private fun resetSftpState() {
        sftpRequestId++
        _sftpState.value = SftpUiState()
    }

    private fun normalizeSftpPath(path: String): String {
        var normalized = path.trim().ifBlank { "/" }
        if (!normalized.startsWith("/")) normalized = "/$normalized"
        while (normalized.length > 1 && normalized.endsWith("/")) {
            normalized = normalized.dropLast(1)
        }
        return normalized
    }

    // ------------------------------------------------------------------ tunnels

    fun addTunnel(localPort: Int, remoteHost: String, remotePort: Int, type: Tunnel.TunnelType = Tunnel.TunnelType.LOCAL) {
        val conn = _selectedConnection.value ?: return
        if (_tunnels.value.any { it.localPort == localPort && it.isActive }) {
            _tunnelError.value = "Local port $localPort is already used by another tunnel"
            return
        }
        _tunnelError.value = null
        val tunnel = Tunnel(
            id = UUID.randomUUID().toString(),
            localPort = localPort,
            remoteHost = remoteHost,
            remotePort = remotePort,
            isActive = false,
            type = type
        )
        connectionManager.addTunnel(conn.id, tunnel) { ok ->
            if (ok) {
                _tunnels.value = _tunnels.value + tunnel.copy(isActive = true)
                _tunnelError.value = null
            } else {
                _tunnelError.value = "Could not open local port $localPort on this device"
            }
        }
    }

    fun removeTunnel(id: String) {
        val conn = _selectedConnection.value
        if (conn != null) connectionManager.removeTunnel(conn.id, id)
        _tunnels.value = _tunnels.value.filterNot { it.id == id }
        _tunnelError.value = null
    }

    fun isConnected(connectionId: String): Boolean {
        if (connectionId.isBlank()) return false
        return connectionManager.isConnected(connectionId)
    }

    fun isAiConfigured(): Boolean {
        val c = _aiConfiguration.value
        return c.enabled && c.apiKey.isNotBlank() && c.model.isNotBlank()
    }

    fun saveAiConfiguration(config: AiConfiguration) {
        viewModelScope.launch {
            try {
                ConnectionRepository.saveAiConfiguration(config)
                _aiConfiguration.value = config
                _aiConfigured.value = isAiConfigured()
            } catch (e: Exception) {
                _aiError.value = "Could not save AI settings: ${e.message ?: "storage error"}"
            }
        }
    }

    fun testAiConfiguration(config: AiConfiguration) {
        _aiLoading.value = true
        _aiError.value = null
        _aiTestResult.value = AiTestResult.Testing

        viewModelScope.launch {
            try {
                // Persist the config first so the key is stored
                ConnectionRepository.saveAiConfiguration(config)
                _aiConfiguration.value = config

                // Try to fetch models from the provider to validate the API key
                val client = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val provider = AiProviderFactory.forType(config.provider)
                val models = provider.fetchModels(config, client)

                withContext(Dispatchers.Main) {
                    _aiLoading.value = false
                    if (models.isNotEmpty()) {
                        _aiTestResult.value = AiTestResult.Success(models)
                    } else {
                        // Provider may not support listing; if we got here without error, key is likely valid
                        _aiTestResult.value = AiTestResult.Success(emptyList())
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _aiLoading.value = false
                    _aiTestResult.value = AiTestResult.Error(e.message ?: "API test failed")
                    _aiError.value = e.message ?: "API test failed"
                }
            }
        }
    }

    // ------------------------------------------------------------------ monitoring

    private fun fetchStats(connectionId: String) {
        if (statsInFlight) return
        statsInFlight = true
        connectionManager.getServerStats(connectionId) { stats ->
            statsInFlight = false
            if (stats != null) {
                _serverStats.value = stats
                _cpuHistory.value = (_cpuHistory.value + stats.cpuPercent.toFloat()).takeLast(24)
            }
        }
    }

    private fun ensureStatsMonitoring(connectionId: String) {
        if (statsJob?.isActive == true) return
        refreshSftp(_sftpState.value.path)
        statsJob = viewModelScope.launch {
            while (isActive) {
                fetchStats(connectionId)
                delay(5000)
            }
        }
    }

    private fun startStatsMonitoring(connectionId: String) {
        stopStatsMonitoring()
        _cpuHistory.value = emptyList()
        _tunnels.value = emptyList()
        ensureStatsMonitoring(connectionId)
    }

    private fun stopStatsMonitoring() {
        statsJob?.cancel()
        statsJob = null
        _serverStats.value = null
        _cpuHistory.value = emptyList()
    }

    private fun startForegroundService() {
        runCatching {
            val intent = Intent(appContext, SshService::class.java).apply {
                action = SshService.ACTION_START_FOREGROUND
            }
            appContext.startForegroundService(intent)
        }
    }

    override fun onCleared() {
        super.onCleared()
        statsJob?.cancel()
        statsJob = null
    }

    companion object {
        private const val MAX_TERMINAL_LINES = 2000
        private const val MAX_TERMINAL_LINE_CHARS = 4000
    }

    // ------------------------------------------------------------------ Snippets

    fun loadSnippets() {
        viewModelScope.launch {
            _snippets.value = ConnectionRepository.loadSnippets()
        }
    }

    fun saveSnippet(snippet: Snippet) {
        viewModelScope.launch {
            ConnectionRepository.saveSnippet(snippet)
            loadSnippets()
        }
    }

    fun deleteSnippet(id: String) {
        viewModelScope.launch {
            ConnectionRepository.deleteSnippet(id)
            loadSnippets()
        }
    }

    fun executeSnippet(snippet: Snippet, variableValues: Map<String, String> = emptyMap()) {
        val conn = _selectedConnection.value ?: return
        var command = snippet.command
        // Replace variables
        variableValues.forEach { key, value ->
            command = command.replace("{{$key}}", value)
        }
        // Check for unresolved variables
        val unresolved = Regex("\\{\\{(\\w+)\\}\\}").findAll(command).toList()
        if (unresolved.isNotEmpty()) {
            appendTerminal(listOf("— Snippet '${snippet.name}' has unresolved variables: ${unresolved.joinToString(",")} —"))
            return
        }
        if (snippet.requiresConfirmation) {
            appendTerminal(listOf("— Snippet '${snippet.name}' requires confirmation. Command: $command —"))
            return
        }
        appendTerminal(listOf("— Snippet: $command"))
        connectionManager.executeCommand(conn.id, command) { output ->
            appendTerminal(output.lines())
            val execution = SnippetExecution(
                id = UUID.randomUUID().toString(),
                snippetId = snippet.id,
                serverId = conn.id,
                command = command,
                output = output,
                exitCode = 0
            )
            _snippetExecutions.value = _snippetExecutions.value + execution
        }
    }

    // ------------------------------------------------------------------ Alert rules

    fun loadAlertRules() {
        viewModelScope.launch {
            _alertRules.value = ConnectionRepository.loadAlertRules()
        }
    }

    fun saveAlertRule(rule: AlertRule) {
        viewModelScope.launch {
            ConnectionRepository.saveAlertRule(rule)
            loadAlertRules()
        }
    }

    fun deleteAlertRule(id: String) {
        viewModelScope.launch {
            ConnectionRepository.deleteAlertRule(id)
            loadAlertRules()
        }
    }

    suspend fun checkAlerts() {
        val conn = _selectedConnection.value ?: return
        val stats = _serverStats.value ?: return
        val rules = _alertRules.value.filter { it.enabled && it.serverId == conn.id }
        val now = System.currentTimeMillis()
        for (rule in rules) {
            if (now - rule.lastTriggered < rule.cooldownSeconds * 1000) continue
            var triggered = false
            var value = 0.0
            when (rule.metric) {
                AlertRule.AlertMetric.CPU -> {
                    value = stats.cpuPercent
                    triggered = when (rule.comparison) {
                        AlertRule.AlertComparison.GREATER_THAN -> value > rule.threshold
                        AlertRule.AlertComparison.LESS_THAN -> value < rule.threshold
                        AlertRule.AlertComparison.EQUALS -> value == rule.threshold
                    }
                }
                AlertRule.AlertMetric.RAM -> {
                    value = stats.ramPercent
                    triggered = when (rule.comparison) {
                        AlertRule.AlertComparison.GREATER_THAN -> value > rule.threshold
                        AlertRule.AlertComparison.LESS_THAN -> value < rule.threshold
                        AlertRule.AlertComparison.EQUALS -> value == rule.threshold
                    }
                }
                AlertRule.AlertMetric.DISK -> {
                    value = stats.diskPercent
                    triggered = when (rule.comparison) {
                        AlertRule.AlertComparison.GREATER_THAN -> value > rule.threshold
                        AlertRule.AlertComparison.LESS_THAN -> value < rule.threshold
                        AlertRule.AlertComparison.EQUALS -> value == rule.threshold
                    }
                }
                AlertRule.AlertMetric.SWAP -> {
                    value = stats.swapPercent
                    triggered = when (rule.comparison) {
                        AlertRule.AlertComparison.GREATER_THAN -> value > rule.threshold
                        AlertRule.AlertComparison.LESS_THAN -> value < rule.threshold
                        AlertRule.AlertComparison.EQUALS -> value == rule.threshold
                    }
                }
            }
            if (triggered) {
                val alertMetric = when (rule.metric) {
                    AlertRule.AlertMetric.CPU -> Alert.AlertMetric.CPU
                    AlertRule.AlertMetric.RAM -> Alert.AlertMetric.RAM
                    AlertRule.AlertMetric.DISK -> Alert.AlertMetric.DISK
                    AlertRule.AlertMetric.SWAP -> Alert.AlertMetric.SWAP
                }
                val alert = Alert(
                    id = UUID.randomUUID().toString(),
                    ruleId = rule.id,
                    serverId = conn.id,
                    metric = alertMetric,
                    value = value,
                    threshold = rule.threshold
                )
                ConnectionRepository.saveAlertRule(rule.copy(lastTriggered = now))
                _alerts.value = _alerts.value + alert
                appendTerminal(listOf("— ALERT: ${rule.metric} is ${value.toInt()}% (threshold: ${rule.threshold.toInt()}%) —"))
            }
        }
    }
}
