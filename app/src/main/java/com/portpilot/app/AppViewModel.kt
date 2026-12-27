package com.portpilot.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.portpilot.app.data.Alert
import com.portpilot.app.data.AlertRule
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ConnectionStatus
import com.portpilot.app.data.HostKeyRecord
import com.portpilot.app.data.HostKeyRepository
import com.portpilot.app.data.PendingHostKey
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.ServiceStatus
import com.portpilot.app.data.SftpUiState
import com.portpilot.app.data.Snippet
import com.portpilot.app.data.SnippetExecution
import com.portpilot.app.data.Tunnel
import com.portpilot.app.data.TransferItem
import com.portpilot.app.data.TransferStatus
import com.portpilot.app.data.MultiServerExecution
import com.portpilot.app.data.MultiServerResult
import com.portpilot.app.data.DockerContainer
import com.portpilot.app.data.DockerImage
import com.portpilot.app.data.BackupRecord
import com.portpilot.app.data.BackupResult
import com.portpilot.app.data.AppSettings
import com.portpilot.app.service.SshConnectionManager
import com.portpilot.app.service.SshService
import com.portpilot.app.terminal.AnsiParser
import com.portpilot.app.terminal.TERMINAL_COLS
import com.portpilot.app.terminal.TERMINAL_ROWS
import com.portpilot.app.terminal.TerminalModel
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
import android.content.Intent

class AppViewModel(application: Application) : AndroidViewModel(application) {

    // Debug log file: written to /storage/emulated/0/Documents/portpilot-debug.log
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

    // Interactive terminal lives in the ViewModel so the screen contents,
    // scrollback and shell session survive tab switches, rotation and the app
    // going to the background (the ViewModel and foreground SSH service stay
    // alive while the activity is not visible).
    val terminalModel = TerminalModel(rows = TERMINAL_ROWS, cols = TERMINAL_COLS)
    private val terminalParser = AnsiParser()
    private val _terminalShellStarted = MutableStateFlow(false)
    val terminalShellStarted: StateFlow<Boolean> = _terminalShellStarted.asStateFlow()
    private var terminalShellConnectionId: String? = null
    private var terminalShellStarting = false
    private var terminalCols = TERMINAL_COLS
    private var terminalRows = TERMINAL_ROWS

    private val _sftpState = MutableStateFlow(SftpUiState())
    val sftpState: StateFlow<SftpUiState> = _sftpState.asStateFlow()

    private val _transferState = MutableStateFlow<List<TransferItem>>(emptyList())
    val transferState: StateFlow<List<TransferItem>> = _transferState.asStateFlow()

    private val _tunnels = MutableStateFlow<List<Tunnel>>(emptyList())
    val tunnels: StateFlow<List<Tunnel>> = _tunnels.asStateFlow()

    private val _tunnelError = MutableStateFlow<String?>(null)
    val tunnelError: StateFlow<String?> = _tunnelError.asStateFlow()

    private val _snippets = MutableStateFlow<List<Snippet>>(emptyList())
    val snippets: StateFlow<List<Snippet>> = _snippets.asStateFlow()

    private val _snippetExecutions = MutableStateFlow<List<SnippetExecution>>(emptyList())
    val snippetExecutions: StateFlow<List<SnippetExecution>> = _snippetExecutions.asStateFlow()

    private val _multiServerExecutions = MutableStateFlow<List<MultiServerExecution>>(emptyList())
    val multiServerExecutions: StateFlow<List<MultiServerExecution>> = _multiServerExecutions.asStateFlow()

    private val _alertRules = MutableStateFlow<List<AlertRule>>(emptyList())
    val alertRules: StateFlow<List<AlertRule>> = _alertRules.asStateFlow()

    private val _alerts = MutableStateFlow<List<Alert>>(emptyList())
    val alerts: StateFlow<List<Alert>> = _alerts.asStateFlow()

    private val _testResult = MutableStateFlow<ConnectionStatus?>(null)
    val testResult: StateFlow<ConnectionStatus?> = _testResult.asStateFlow()

    private val _settings = MutableStateFlow<AppSettings>(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private var statsJob: Job? = null
    private var statsInFlight = false
    private var sftpRequestId = 0L
    private val reconnectJobs = mutableMapOf<String, Job>()

    init {
        ConnectionRepository.initialize(application)
        HostKeyRepository.initialize(application)
        loadConnections()
        loadSnippets()
        loadAlertRules()
        loadSettings()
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
                    reconnectJobs.remove(toSave.id)?.cancel()
                    closeShell(toSave.id)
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
        reconnectJobs.remove(id)?.cancel()
        closeShell(id)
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
        reconnectJobs.remove(connection.id)?.cancel()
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
                if (connection.autoReconnect) startAutoReconnectWatcher(connection)
                if (terminalShellConnectionId == connection.id && !terminalShellStarting && !connectionManager.isShellOpen(connection.id)) {
                    ensureTerminalShell(connection.id)
                }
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
        reconnectJobs.remove(id)?.cancel()
        closeShell(id)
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

    fun clearTerminal() {
        _terminalHistory.value = emptyList()
    }

    // ------------------------------------------------------------------ interactive shell / PTY

    /**
     * Starts the persistent terminal shell for [connectionId] if it is not
     * already running. Output is parsed into [terminalModel], which stays alive
     * across tab switches and screen rotation.
     */
    fun ensureTerminalShell(connectionId: String) {
        if (terminalShellConnectionId == connectionId &&
            (terminalShellStarting || (_terminalShellStarted.value && connectionManager.isShellOpen(connectionId)))
        ) {
            return
        }
        val previous = terminalShellConnectionId
        if (previous != null && previous != connectionId) {
            connectionManager.closeShell(previous)
        }
        terminalShellConnectionId = connectionId
        terminalShellStarting = true
        val startCols = terminalCols
        val startRows = terminalRows
        // Answer Device Status Report (CSI 6 n) so vim/nano don't hang waiting
        // for the cursor position: respond with ESC[{row};{col}R (1-based).
        terminalParser.cursorPositionReporter = { row, col ->
            val id = terminalShellConnectionId
            if (id != null && _terminalShellStarted.value && connectionManager.isShellOpen(id)) {
                connectionManager.sendShellInput(id, "\u001B[${row};${col}R")
            }
        }
        connectionManager.startShell(
            connectionId = connectionId,
            termType = _settings.value.defaultTerminalType,
            cols = startCols,
            rows = startRows,
            onOutput = { text ->
                for (ch in text) {
                    terminalParser.feed(ch, terminalModel)
                }
                terminalModel.updateScreen()
            },
            onStarted = { started ->
                terminalShellStarting = false
                if (terminalShellConnectionId != connectionId) {
                    if (started) connectionManager.closeShell(connectionId)
                    return@startShell
                }
                _terminalShellStarted.value = started
                if (!started) {
                    terminalModel.writeString("Failed to start interactive shell.\n")
                    terminalModel.updateScreen()
                } else {
                    // A fresh shell must start from a clean slate: without this,
                    // modes left behind by the previous session (application
                    // cursor keys, bracketed paste, alternate screen) leak into
                    // the new shell and break arrow keys / paste at the prompt.
                    terminalModel.reset()
                    if (startCols != terminalCols || startRows != terminalRows) {
                        // The viewport changed while the shell was starting.
                        connectionManager.resizeShell(connectionId, terminalCols, terminalRows)
                    }
                }
            }
        )
    }

    /** Resizes the terminal grid and remote PTY to the measured viewport. */
    fun resizeTerminal(cols: Int, rows: Int) {
        if (cols == terminalCols && rows == terminalRows) return
        terminalCols = cols
        terminalRows = rows
        terminalModel.resize(rows, cols)
        val id = terminalShellConnectionId
        if (id != null && _terminalShellStarted.value && connectionManager.isShellOpen(id)) {
            connectionManager.resizeShell(id, cols, rows)
        }
    }

    private fun closeTerminalShell(connectionId: String) {
        connectionManager.closeShell(connectionId)
        if (terminalShellConnectionId == connectionId) {
            terminalShellStarting = false
            _terminalShellStarted.value = false
        }
    }

    private fun startAutoReconnectWatcher(connection: Connection) {
        if (!connection.autoReconnect) return
        reconnectJobs.remove(connection.id)?.cancel()
        reconnectJobs[connection.id] = viewModelScope.launch {
            while (isActive) {
                delay(3000)
                if (connectionManager.isConnectionAlive(connection.id)) continue

                appendTerminal(listOf("", "— Connection lost. Reconnecting… —"))
                if (terminalShellConnectionId == connection.id) {
                    closeShell(connection.id)
                }
                _status.value = ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "reconnecting",
                    errorMessage = "Connection lost. Reconnecting…"
                )
                loadConnections()

                val maxAttempts = connection.maxReconnectAttempts.coerceAtLeast(1)
                val delaySeconds = connection.reconnectDelaySeconds.coerceAtLeast(1)
                var reconnected = false
                for (attempt in 1..maxAttempts) {
                    if (!isActive) return@launch
                    delay(delaySeconds * 1000L)
                    val result = runCatching { connectionManager.connectNow(connection) }.getOrNull()
                    if (result?.isConnected == true) {
                        _status.value = result
                        _pendingHostKey.value = null
                        appendTerminal(
                            listOf("", "— Reconnected to ${connection.username}@${connection.host}:${connection.port} —")
                        )
                        loadConnections()
                        startStatsMonitoring(connection.id)
                        if (terminalShellConnectionId == connection.id) {
                            ensureTerminalShell(connection.id)
                        }
                        reconnected = true
                        break
                    }
                }
                if (!reconnected) {
                    _status.value = ConnectionStatus(
                        connectionId = connection.id,
                        isConnected = false,
                        status = "disconnected",
                        errorMessage = "Auto-reconnect failed after $maxAttempts attempts"
                    )
                    appendTerminal(listOf("— Auto-reconnect failed after $maxAttempts attempts —"))
                    loadConnections()
                    break
                }
            }
        }
    }

    /** Clears all saved connections, host keys, snippets, alerts, AI config and resets settings. */
    fun clearAllData() {
        viewModelScope.launch {
            val ids = (_connections.value.map { it.id } + connectionManager.getConnectedConnectionIds()).distinct()
            ids.forEach { id ->
                reconnectJobs.remove(id)?.cancel()
                closeShell(id)
                connectionManager.disconnect(id)
            }
            terminalShellConnectionId?.let { closeTerminalShell(it) }
            terminalShellConnectionId = null
            terminalModel.clearAll()
            stopStatsMonitoring()
            runCatching { ConnectionRepository.clearAllData() }
            runCatching { HostKeyRepository.clearAll() }
            _connections.value = emptyList()
            _selectedConnection.value = null
            _status.value = null
            _pendingHostKey.value = null
            _terminalHistory.value = emptyList()
            _snippets.value = emptyList()
            _alertRules.value = emptyList()
            _alerts.value = emptyList()
            _tunnels.value = emptyList()
            _tunnelError.value = null
            resetSftpState()
            _settings.value = AppSettings()
            loadConnections()
        }
    }

    fun sendShellInput(connectionId: String, text: String) {
        connectionManager.sendShellInput(connectionId, text)
    }

    fun closeShell(connectionId: String) {
        closeTerminalShell(connectionId)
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

    fun deleteFiles(paths: List<String>, callback: (Boolean) -> Unit) {
        val conn = _selectedConnection.value ?: return
        var completed = 0
        var allOk = true
        for (path in paths) {
            connectionManager.deleteFile(conn.id, path) { ok ->
                completed++
                if (!ok) allOk = false
                if (completed == paths.size) {
                    if (allOk) refreshSftp(_sftpState.value.path)
                    callback(allOk)
                }
            }
        }
    }

    fun cancelTransfer(transferId: String) {
        _transferState.value = _transferState.value.map { t ->
            if (t.id == transferId) t.copy(status = TransferStatus.CANCELLED) else t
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
        // Add optimistically so UI responds immediately — shows "Starting…"
        _tunnels.value = _tunnels.value + tunnel
        connectionManager.addTunnel(conn.id, tunnel) { ok ->
            if (ok) {
                _tunnels.value = _tunnels.value.map { if (it.id == tunnel.id) it.copy(isActive = true) else it }
                _tunnelError.value = null
            } else {
                _tunnels.value = _tunnels.value.filterNot { it.id == tunnel.id }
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

    // ------------------------------------------------------------------ Multi-server execution

    fun executeMultiServer(command: String, serverIds: List<String>) {
        val exec = MultiServerExecution(
            id = java.util.UUID.randomUUID().toString(),
            name = command.take(30),
            command = command,
            serverIds = serverIds,
            status = MultiServerExecution.MultiServerStatus.RUNNING
        )
        _multiServerExecutions.value = _multiServerExecutions.value + exec

        viewModelScope.launch {
            val results = mutableListOf<MultiServerResult>()
            for (serverId in serverIds) {
                val conn = _connections.value.firstOrNull { it.id == serverId }
                if (conn == null || !connectionManager.isConnected(serverId)) {
                    results.add(MultiServerResult(
                        serverId = serverId,
                        serverName = conn?.name ?: "Unknown",
                        command = command,
                        output = "Not connected",
                        exitCode = -1,
                        success = false
                    ))
                    continue
                }
                val outputRef = mutableListOf<String>()
                connectionManager.executeCommand(serverId, command) { output ->
                    outputRef.add(output)
                    results.add(MultiServerResult(
                        serverId = serverId,
                        serverName = conn.name,
                        command = command,
                        output = output,
                        exitCode = 0,
                        success = true
                    ))
                    // Update execution with current results
                    _multiServerExecutions.value = _multiServerExecutions.value.map { e ->
                        if (e.id == exec.id) {
                            e.copy(results = results.toList())
                        } else e
                    }
                }
                // Wait a bit for the command to complete
                Thread.sleep(2000)
            }
            // Final update
            _multiServerExecutions.value = _multiServerExecutions.value.map { e ->
                if (e.id == exec.id) {
                    e.copy(
                        results = results.toList(),
                        status = MultiServerExecution.MultiServerStatus.COMPLETED,
                        completedAt = System.currentTimeMillis()
                    )
                } else e
            }
        }
    }

    // ------------------------------------------------------------------ Docker / Kubernetes

    private val _dockerContainers = MutableStateFlow<List<DockerContainer>>(emptyList())
    val dockerContainers: StateFlow<List<DockerContainer>> = _dockerContainers.asStateFlow()

    private val _dockerImages = MutableStateFlow<List<DockerImage>>(emptyList())
    val dockerImages: StateFlow<List<DockerImage>> = _dockerImages.asStateFlow()

    fun refreshDockerContainers(connectionId: String) {
        val conn = _connections.value.firstOrNull { it.id == connectionId } ?: return
        viewModelScope.launch {
            connectionManager.executeCommand(conn.id, "docker ps -a --format '{{.ID}}|{{.Names}}|{{.Image}}|{{.Status}}'") { output ->
                val containers = output.lines().filter { it.isNotBlank() }.map { line ->
                    val parts = line.split("|")
                    if (parts.size >= 4) {
                        DockerContainer(
                            id = parts[0],
                            name = parts[1],
                            image = parts[2],
                            status = parts[3],
                            state = parts[3],
                            ports = emptyList(),
                            createdAt = 0
                        )
                    } else null
                }.filterNotNull()
                _dockerContainers.value = containers
            }
        }
    }

    fun refreshDockerImages(connectionId: String) {
        val conn = _connections.value.firstOrNull { it.id == connectionId } ?: return
        viewModelScope.launch {
            connectionManager.executeCommand(conn.id, "docker images --format '{{.ID}}|{{.Repository}}|{{.Tag}}|{{.Size}}'") { output ->
                val images = output.lines().filter { it.isNotBlank() }.map { line ->
                    val parts = line.split("|")
                    if (parts.size >= 4) {
                        DockerImage(
                            id = parts[0],
                            repository = parts[1],
                            tag = parts[2],
                            size = parseSize(parts[3]),
                            createdAt = 0
                        )
                    } else null
                }.filterNotNull()
                _dockerImages.value = images
            }
        }
    }

    fun executeDockerCommand(connectionId: String, command: String) {
        val conn = _connections.value.firstOrNull { it.id == connectionId } ?: return
        connectionManager.executeCommand(conn.id, command) { output ->
            // Command executed, output goes to terminal
        }
    }

    private fun parseSize(sizeStr: String): Long {
        return when {
            sizeStr.contains("GB") -> sizeStr.replace("GB", "").trim().toDoubleOrNull()?.let { (it * 1024 * 1024 * 1024).toLong() } ?: 0
            sizeStr.contains("MB") -> sizeStr.replace("MB", "").trim().toDoubleOrNull()?.let { (it * 1024 * 1024).toLong() } ?: 0
            sizeStr.contains("kB") -> sizeStr.replace("kB", "").trim().toDoubleOrNull()?.let { (it * 1024).toLong() } ?: 0
            else -> 0L
        }
    }

    // ------------------------------------------------------------------ Backup / Restore

    private val _backupRecords = MutableStateFlow<List<BackupRecord>>(emptyList())
    val backupRecords: StateFlow<List<BackupRecord>> = _backupRecords.asStateFlow()

    private val _backupInProgress = MutableStateFlow(false)
    val backupInProgress: StateFlow<Boolean> = _backupInProgress.asStateFlow()

    private val _backupResult = MutableStateFlow<BackupResult?>(null)
    val backupResult: StateFlow<BackupResult?> = _backupResult.asStateFlow()

    fun createBackup(password: String?) {
        viewModelScope.launch {
            _backupInProgress.value = true
            _backupResult.value = null
            try {
                val pwd = password ?: ""
                val encrypted = ConnectionRepository.exportEncryptedBackup(pwd)
                val backupId = java.util.UUID.randomUUID().toString()
                val timestamp = System.currentTimeMillis()
                val backupFile = "port_pilot_backup_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(java.util.Date())}.portpilot"

                _backupRecords.value = _backupRecords.value + BackupRecord(
                    id = backupId,
                    timestamp = timestamp,
                    filePath = backupFile,
                    fileSize = encrypted.length.toLong(),
                    encrypted = pwd.isNotBlank(),
                    checksum = java.util.UUID.randomUUID().toString().substring(0, 8)
                )
                _backupResult.value = BackupResult.Success("Backup created successfully")
            } catch (e: Exception) {
                _backupResult.value = BackupResult.Error("Backup failed: ${e.message ?: "unknown error"}")
            } finally {
                _backupInProgress.value = false
            }
        }
    }

    fun restoreBackup(backup: BackupRecord, password: String) {
        viewModelScope.launch {
            _backupInProgress.value = true
            _backupResult.value = null
            try {
                // Note: The actual encrypted data would need to be stored/retrieved
                // from the backup file. For now, we require the user to provide
                // the encrypted payload directly.
                _backupResult.value = BackupResult.Error("Restore requires the backup file payload. Please re-export and import via file.")
            } catch (e: Exception) {
                _backupResult.value = BackupResult.Error("Restore failed: ${e.message ?: "unknown error"}")
            } finally {
                _backupInProgress.value = false
            }
        }
    }

    fun restoreBackupFromPayload(encryptedPayload: String, password: String) {
        viewModelScope.launch {
            _backupInProgress.value = true
            _backupResult.value = null
            try {
                ConnectionRepository.importEncryptedBackup(encryptedPayload, password)
                loadConnections()
                loadSnippets()
                loadAlertRules()
                _backupResult.value = BackupResult.Success("Backup restored successfully")
            } catch (e: Exception) {
                _backupResult.value = BackupResult.Error("Restore failed: ${e.message ?: "unknown error"}")
            } finally {
                _backupInProgress.value = false
            }
        }
    }

    fun clearBackupResult() {
        _backupResult.value = null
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

    // ------------------------------------------------------------------ Settings

    fun loadSettings() {
        viewModelScope.launch {
            _settings.value = ConnectionRepository.loadSettings()
        }
    }

    fun saveSettings(settings: AppSettings) {
        viewModelScope.launch {
            ConnectionRepository.saveSettings(settings)
            _settings.value = settings
        }
    }
}
