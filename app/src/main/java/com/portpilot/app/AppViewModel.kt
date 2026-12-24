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
import com.portpilot.app.service.SshConnectionManager
import com.portpilot.app.service.SshService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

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

    private var statsJob: Job? = null
    private var statsInFlight = false
    private var sftpRequestId = 0L

    init {
        ConnectionRepository.initialize(application)
        HostKeyRepository.initialize(application)
        loadConnections()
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

    fun clearTerminal() {
        _terminalHistory.value = emptyList()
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
