package com.portpilot.app

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ConnectionStatus
import com.portpilot.app.data.HostKeyRecord
import com.portpilot.app.data.HostKeyRepository
import com.portpilot.app.data.PendingHostKey
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.SftpUiState
import com.portpilot.app.data.Tunnel
import com.portpilot.app.data.AiConfiguration
import com.portpilot.app.data.AiMessage
import com.portpilot.app.data.AiProposal
import com.portpilot.app.data.AiSessionPolicy
import com.portpilot.app.service.AiConfigurationRepository
import com.portpilot.app.service.AiProviderFactory
import com.portpilot.app.service.SshConnectionManager
import com.portpilot.app.service.SshService
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.UUID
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

    private val _sftpState = MutableStateFlow(SftpUiState())
    val sftpState: StateFlow<SftpUiState> = _sftpState.asStateFlow()

    private val _tunnels = MutableStateFlow<List<Tunnel>>(emptyList())
    val tunnels: StateFlow<List<Tunnel>> = _tunnels.asStateFlow()

    private val _tunnelError = MutableStateFlow<String?>(null)
    val tunnelError: StateFlow<String?> = _tunnelError.asStateFlow()

    // ------------------------------------------------------------------ AI assistant
    private val aiClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val _aiConfiguration = MutableStateFlow(AiConfiguration())
    val aiConfiguration: StateFlow<AiConfiguration> = _aiConfiguration.asStateFlow()

    private val _aiMessages = MutableStateFlow<List<AiMessage>>(emptyList())
    val aiMessages: StateFlow<List<AiMessage>> = _aiMessages.asStateFlow()

    private val _aiLoading = MutableStateFlow(false)
    val aiLoading: StateFlow<Boolean> = _aiLoading.asStateFlow()

    private val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    private var statsJob: Job? = null
    private var statsInFlight = false
    private var sftpRequestId = 0L

    init {
        ConnectionRepository.initialize(application)
        HostKeyRepository.initialize(application)
        AiConfigurationRepository.initialize(application)
        loadConnections()
        loadAiConfiguration()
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
                // If a session survived (e.g. the UI was recreated while the service kept it alive),
                // resume live stats polling for the selected connection.
                if (selected != null && connectionManager.isConnected(selected.id)) {
                    ensureStatsMonitoring(selected.id)
                }
            } catch (_: Exception) {
                // Keep whatever we already have if storage fails.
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
                    // Editing host/user/credentials invalidates any live session for it.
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
            } else {
                appendTerminal(listOf("— Connection failed: ${status.errorMessage ?: "unknown error"} —"))
                if (_selectedConnection.value?.id == connection.id) {
                    stopStatsMonitoring()
                }
                if (status.pendingHostKey != null) resetSftpState()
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

    // ------------------------------------------------------------------ connection testing

    private val _testResult = MutableStateFlow<ConnectionStatus?>(null)
    val testResult: StateFlow<ConnectionStatus?> = _testResult.asStateFlow()

    fun testConnection(connection: Connection) {
        _testResult.value = ConnectionStatus(connection.id, false, "testing")
        viewModelScope.launch {
            val result = connectionManager.testConnection(connection)
            withContext(Dispatchers.Main) {
                _testResult.value = result
            }
        }
    }

    fun clearTestResult() {
        _testResult.value = null
    }

    fun clearTerminal() {
        _terminalHistory.value = emptyList()
    }

    private fun appendTerminal(lines: List<String>) {
        if (lines.isEmpty()) return
        val cleaned = lines.map { it.take(MAX_TERMINAL_LINE_CHARS) }
        _terminalHistory.value = (_terminalHistory.value + cleaned).takeLast(MAX_TERMINAL_LINES)
    }

    // ------------------------------------------------------------------ AI assistant

    private fun loadAiConfiguration() {
        viewModelScope.launch {
            try {
                _aiConfiguration.value = AiConfigurationRepository.loadConfiguration()
            } catch (_: Exception) {
                // Keep defaults if storage fails.
            }
        }
    }

    fun saveAiConfiguration(config: AiConfiguration) {
        viewModelScope.launch {
            try {
                AiConfigurationRepository.saveConfiguration(config)
                _aiConfiguration.value = config
                _aiError.value = null
            } catch (e: Exception) {
                _aiError.value = "Could not save AI settings: ${e.message ?: "storage error"}"
            }
        }
    }

    /**
     * The effective policy for the current session. AI is a pure opt-in layer:
     * when disabled or misconfigured, no provider is ever called.
     */
    fun aiSessionPolicy(): AiSessionPolicy {
        val c = _aiConfiguration.value
        return AiSessionPolicy(
            enabled = c.enabled,
            readOnly = c.readOnlyMode,
            requireApproval = true, // always require explicit approval before executing
            provider = c.provider,
            model = c.model
        )
    }

    fun isAiConfigured(): Boolean {
        val c = _aiConfiguration.value
        return c.enabled && c.apiKey.isNotBlank() && c.model.isNotBlank() &&
            AiProviderFactory.forType(c.provider).isConfigurable(c)
    }

    fun clearAiMessages() {
        _aiMessages.value = emptyList()
        _aiError.value = null
    }

    fun appendAiUserMessage(text: String) {
        _aiMessages.value = _aiMessages.value + AiMessage(AiMessage.AiRole.USER, text)
    }

    /**
     * Sends a user message to the configured AI provider, with server context
     * (hostname, stats, connected user) prepended as a system message so the
     * assistant answers about *this* server. Never sends credentials.
     */
    fun sendAiMessage(text: String) {
        val policy = aiSessionPolicy()
        if (!policy.enabled) {
            _aiError.value = "AI assistant is disabled. Enable it in Settings first."
            return
        }
        if (!isAiConfigured()) {
            _aiError.value = "AI assistant is not fully configured. Check Settings (provider, API key, model)."
            return
        }
        val conn = _selectedConnection.value
        val stats = _serverStats.value

        val context = buildString {
            append("You are assisting with an SSH session to ")
            append(conn?.host ?: "unknown")
            append(":${conn?.port ?: 0} as ${conn?.username ?: "unknown"}.\n")
            if (stats != null) {
                append("Current stats: CPU ${stats.cpuPercent.toInt()}%, RAM ${stats.ramUsedMB}/${stats.ramTotalMB} MB, ")
                append("disk ${stats.diskUsedMB}/${stats.diskTotalMB} MB, load ${stats.loadAverage.joinToString(",")}.\n")
            }
            append("Read-only mode: ${policy.readOnly}. Require approval: ${policy.requireApproval}.\n")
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
                val provider = AiProviderFactory.forType(policy.provider)
                val proposal = provider.chat(
                    config = _aiConfiguration.value,
                    messages = messages,
                    client = aiClient
                )

                withContext(Dispatchers.Main) {
                    _aiLoading.value = false
                    val assistantMsg = when (proposal) {
                        is AiProposal.Command -> {
                            val destructive = isDestructive(proposal.command)
                            if (policy.readOnly && destructive) {
                                AiMessage(
                                    AiMessage.AiRole.ASSISTANT,
                                    "I can't run that command in read-only mode: ${proposal.explanation}\n\n" +
                                        "Disable read-only mode in AI settings to allow destructive commands, " +
                                        "but I will still require your explicit approval before running anything.",
                                    proposedCommand = proposal.command,
                                    commandApproved = null
                                )
                            } else {
                                AiMessage(
                                    AiMessage.AiRole.ASSISTANT,
                                    proposal.explanation,
                                    proposedCommand = proposal.command,
                                    commandApproved = null
                                )
                            }
                        }
                        is AiProposal.Text -> AiMessage(AiMessage.AiRole.ASSISTANT, proposal.text)
                        is AiProposal.Error -> AiMessage(
                            AiMessage.AiRole.ASSISTANT,
                            "Assistant error: ${proposal.message}"
                        )
                    }
                    _aiMessages.value = _aiMessages.value + assistantMsg
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _aiLoading.value = false
                    _aiError.value = "Assistant request failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        }
    }

    /**
     * Detects obviously destructive commands so we can warn before approval.
     */
    private fun isDestructive(command: String): Boolean {
        val lower = command.lowercase()
        return listOf(
            "rm ", "rm -", "dd ", "mkfs", "shutdown", "reboot", "poweroff",
            "systemctl stop", "systemctl disable", "chmod -R", "chown -R",
            "docker rm", "docker rmi", "kubectl delete", "mkfs.", "> /dev/"
        ).any { lower.contains(it) }
    }

    /**
     * Executes a command the user explicitly approved through the assistant.
     * Only reachable after the user taps "Run" on a proposed command.
     */
    fun runApprovedAiCommand(command: String) {
        val conn = _selectedConnection.value ?: return
        if (!connectionManager.isConnected(conn.id)) {
            _aiError.value = "Not connected to a server."
            return
        }
        appendAiUserMessage("(approved) $command")
        executeCommand(command) { output ->
            // Mark the last assistant message's proposed command as executed.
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

    fun addTunnel(localPort: Int, remoteHost: String, remotePort: Int) {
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
            isActive = false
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
}
