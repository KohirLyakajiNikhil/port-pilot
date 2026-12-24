package com.portpilot.app.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.portpilot.app.service.SshConnectionManager
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val connectionManager = SshConnectionManager(application)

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

    private var statsJob: Job? = null

    init {
        viewModelScope.launch {
            loadConnections()
        }
    }

    fun loadConnections() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val conns = ConnectionRepository.loadConnections()
                _connections.value = conns
                val lastActive = ConnectionRepository.getLastActive()
                if (lastActive != null) {
                    _selectedConnection.value = conns.find { it.id == lastActive }
                }
            } catch (e: Exception) {
                // Error loading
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
            ConnectionRepository.deleteConnection(id)
            loadConnections()
            if (_selectedConnection.value?.id == id) {
                _selectedConnection.value = null
            }
        }
    }

    fun selectConnection(connection: Connection) {
        _selectedConnection.value = connection
        ConnectionRepository.setLastActive(connection.id)
    }

    fun connect(connection: Connection) {
        viewModelScope.launch {
            _status.value = ConnectionStatus(connection.id, false, "connecting")
            connectionManager.connect(connection) { status ->
                _status.value = status
                loadConnections()
                if (status.isConnected) {
                    startStatsMonitoring(connection.id)
                } else {
                    stopStatsMonitoring()
                }
            }
        }
    }

    fun disconnect() {
        val conn = _selectedConnection.value ?: return
        viewModelScope.launch {
            connectionManager.disconnect(conn.id)
            _status.value = ConnectionStatus(conn.id, false, "disconnected")
            stopStatsMonitoring()
            loadConnections()
        }
    }

    fun executeCommand(command: String, callback: (String) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.executeCommand(conn.id, command, callback)
    }

    fun openShell(callback: (com.hierynomus.sshj.connection.channel.Channel.Session, com.hierynomus.sshj.SSHClient) -> Unit) {
        val conn = _selectedConnection.value ?: return
        connectionManager.openShell(conn.id, callback)
    }

    fun sendToShell(data: String) {
        val conn = _selectedConnection.value ?: return
        connectionManager.sendToShell(conn.id, data)
    }

    fun closeShell() {
        val conn = _selectedConnection.value ?: return
        connectionManager.closeShell(conn.id)
    }

    fun refreshStats() {
        val conn = _selectedConnection.value ?: return
        connectionManager.getServerStats(conn.id) { stats ->
            _serverStats.value = stats
        }
    }

    private fun startStatsMonitoring(connectionId: String) {
        stopStatsMonitoring()
        statsJob = viewModelScope.launch {
            while (isActive) {
                connectionManager.getServerStats(connectionId) { stats ->
                    _serverStats.value = stats
                }
                delay(5000) // Refresh every 5 seconds
            }
        }
    }

    private fun stopStatsMonitoring() {
        statsJob?.cancel()
        statsJob = null
        _serverStats.value = null
    }

    fun isConnected(connectionId: String): Boolean {
        return connectionManager.isConnected(connectionId)
    }

    override fun onCleared() {
        super.onCleared()
        stopStatsMonitoring()
    }
}
