package com.portpilot.app

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ConnectionStatus
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.SftpFile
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

    private val _serverStats = MutableStateFlow<ServerStats?>(null)
    val serverStats: StateFlow<ServerStats?> = _serverStats.asStateFlow()

    private val _cpuHistory = MutableStateFlow<List<Float>>(emptyList())
    val cpuHistory: StateFlow<List<Float>> = _cpuHistory.asStateFlow()

    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private val _sftpFiles = MutableStateFlow<List<SftpFile>>(emptyList())
    val sftpFiles: StateFlow<List<SftpFile>> = _sftpFiles.asStateFlow()

    private val _tunnels = MutableStateFlow<List<Tunnel>>(emptyList())
    val tunnels: StateFlow<List<Tunnel>> = _tunnels.asStateFlow()

    private var statsJob: Job? = null
    private var statsInFlight = false

    init {
        ConnectionRepository.initialize(application)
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
            ConnectionRepository.saveConnection(connection)
            loadConnections()
        }
    }

    fun deleteConnection(id: String) {
        viewModelScope.launch {
            connectionManager.disconnect(id)
            ConnectionRepository.deleteConnection(id)
            if (_selectedConnection.value?.id == id) {
                _selectedConnection.value = null
                _status.value = null
                stopStatsMonitoring()
                _sftpFiles.value = emptyList()
                _tunnels.value = emptyList()
                _terminalHistory.value = emptyList()
            }
            loadConnections()
        }
    }

    fun selectConnection(connection: Connection) {
        _selectedConnection.value = connection
        viewModelScope.launch { ConnectionRepository.setLastActive(connection.id) }
    }

    fun connect(connection: Connection) {
        _selectedConnection.value = connection
        _status.value = ConnectionStatus(connection.id, false, "connecting")
        _serverStats.value = null
        _cpuHistory.value = emptyList()
        startForegroundService()
        connectionManager.connect(connection) { status ->
            _status.value = status
            loadConnections()
            if (status.isConnected) {
                _terminalHistory.value = listOf(
                    "— Connected to ${connection.username}@${connection.host}:${connection.port} —"
                )
                startStatsMonitoring(connection.id)
            } else {
                _terminalHistory.value = _terminalHistory.value + listOf(
                    "— Connection failed: ${status.errorMessage ?: "unknown error"} —"
                )
                stopStatsMonitoring()
            }
        }
    }

    fun disconnect(connectionId: String? = null) {
        val id = connectionId ?: _selectedConnection.value?.id ?: return
        connectionManager.disconnect(id)
        viewModelScope.launch {
            runCatching { ConnectionRepository.setConnectionStatus(id, false, "disconnected") }
            if (_selectedConnection.value?.id == id) {
                _status.value = ConnectionStatus(id, false, "disconnected")
                stopStatsMonitoring()
                _sftpFiles.value = emptyList()
                _tunnels.value = emptyList()
                _terminalHistory.value = _terminalHistory.value + listOf("", "— Disconnected —")
            }
            loadConnections()
        }
    }

    fun executeCommand(command: String, callback: (String) -> Unit = {}) {
        val conn = _selectedConnection.value ?: return
        _terminalHistory.value = _terminalHistory.value + ("\$ $command")
        connectionManager.executeCommand(conn.id, command) { output ->
            _terminalHistory.value = _terminalHistory.value + output.lines()
            callback(output)
        }
    }

    fun clearTerminal() {
        _terminalHistory.value = emptyList()
    }

    fun refreshStats() {
        val conn = _selectedConnection.value ?: return
        fetchStats(conn.id)
    }

    fun refreshSftp(path: String) {
        val conn = _selectedConnection.value ?: return
        connectionManager.listFiles(conn.id, path) { files -> _sftpFiles.value = files }
    }

    fun addTunnel(localPort: Int, remoteHost: String, remotePort: Int) {
        val conn = _selectedConnection.value ?: return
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
            }
        }
    }

    fun removeTunnel(id: String) {
        val conn = _selectedConnection.value
        if (conn != null) connectionManager.removeTunnel(conn.id, id)
        _tunnels.value = _tunnels.value.filterNot { it.id == id }
    }

    fun isConnected(connectionId: String): Boolean {
        if (connectionId.isBlank()) return false
        return connectionManager.isConnected(connectionId)
    }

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
        refreshSftp("/")
        statsJob = viewModelScope.launch {
            while (isActive) {
                fetchStats(connectionId)
                delay(5000)
            }
        }
    }

    private fun startStatsMonitoring(connectionId: String) {
        stopStatsMonitoring()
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
}
