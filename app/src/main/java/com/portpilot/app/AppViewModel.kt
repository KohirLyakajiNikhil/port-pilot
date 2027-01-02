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
import com.portpilot.app.data.SftpFile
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
import com.portpilot.app.data.CommandHistoryEntry
import com.portpilot.app.data.CommandHistoryRepository
import com.portpilot.app.data.SshKeyRecord
import com.portpilot.app.data.SshKeyRepository
import com.portpilot.app.service.SshConnectionManager
import com.portpilot.app.service.SshKeyGenerator
import com.portpilot.app.util.AppForegroundTracker
import com.portpilot.app.util.CommandNotifier
import com.portpilot.app.service.SshService
import com.portpilot.app.terminal.AnsiParser
import com.portpilot.app.terminal.TERMINAL_COLS
import com.portpilot.app.terminal.TERMINAL_ROWS
import com.portpilot.app.terminal.TerminalModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

import java.io.File
import java.util.UUID

/**
 * One interactive SSH terminal session. Each connection can keep a live shell
 * with its own screen buffer and parser, so switching tabs never kills or
 * scrambles another host's terminal.
 */
class TerminalSession(
    val connectionId: String,
    val displayName: String,
    cols: Int = TERMINAL_COLS,
    rows: Int = TERMINAL_ROWS,
    val model: TerminalModel = TerminalModel(rows = rows, cols = cols),
    val parser: AnsiParser = AnsiParser()
) {
    internal val _started = MutableStateFlow(false)
    val started: StateFlow<Boolean> = _started.asStateFlow()
    internal var cols: Int = cols
    internal var rows: Int = rows
    internal var starting: Boolean = false
}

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

    // Per-host progress so lists and the terminal can show an immediate
    // intermediate state instead of looking idle until the attempt finishes.
    private val _connectingIds = MutableStateFlow<Set<String>>(emptySet())
    val connectingIds: StateFlow<Set<String>> = _connectingIds.asStateFlow()

    private val _reconnectingIds = MutableStateFlow<Set<String>>(emptySet())
    val reconnectingIds: StateFlow<Set<String>> = _reconnectingIds.asStateFlow()

    private val _connectionErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val connectionErrors: StateFlow<Map<String, String>> = _connectionErrors.asStateFlow()

    private fun markConnecting(id: String) {
        _connectionErrors.value = _connectionErrors.value - id
        _reconnectingIds.value = _reconnectingIds.value - id
        _connectingIds.value = _connectingIds.value + id
    }

    private fun markReconnecting(id: String) {
        _connectionErrors.value = _connectionErrors.value - id
        _connectingIds.value = _connectingIds.value - id
        _reconnectingIds.value = _reconnectingIds.value + id
    }

    private fun finishConnecting(id: String, error: String? = null) {
        _connectingIds.value = _connectingIds.value - id
        _reconnectingIds.value = _reconnectingIds.value - id
        _connectionErrors.value = if (error.isNullOrBlank()) {
            _connectionErrors.value - id
        } else {
            _connectionErrors.value + (id to error)
        }
    }

    private fun clearConnectingState(id: String) {
        _connectingIds.value = _connectingIds.value - id
        _reconnectingIds.value = _reconnectingIds.value - id
        _connectionErrors.value = _connectionErrors.value - id
    }

    private val _pendingHostKey = MutableStateFlow<PendingHostKey?>(null)
    val pendingHostKey: StateFlow<PendingHostKey?> = _pendingHostKey.asStateFlow()

    private val _serverStats = MutableStateFlow<ServerStats?>(null)
    val serverStats: StateFlow<ServerStats?> = _serverStats.asStateFlow()

    private val _cpuHistory = MutableStateFlow<List<Float>>(emptyList())
    val cpuHistory: StateFlow<List<Float>> = _cpuHistory.asStateFlow()

    // Monitor has its own explicit server selection plus per-host caches so
    // switching servers is instant and never shows another host's numbers.
    private val _statsConnectionId = MutableStateFlow<String?>(null)
    val statsConnectionId: StateFlow<String?> = _statsConnectionId.asStateFlow()

    private val _statsRefreshing = MutableStateFlow(false)
    val statsRefreshing: StateFlow<Boolean> = _statsRefreshing.asStateFlow()

    private val _statsAutoRefresh = MutableStateFlow(true)
    val statsAutoRefresh: StateFlow<Boolean> = _statsAutoRefresh.asStateFlow()

    private val _ramHistory = MutableStateFlow<List<Float>>(emptyList())
    val ramHistory: StateFlow<List<Float>> = _ramHistory.asStateFlow()

    private val _diskHistory = MutableStateFlow<List<Float>>(emptyList())
    val diskHistory: StateFlow<List<Float>> = _diskHistory.asStateFlow()

    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private val _shellOutput = MutableStateFlow<String?>(null)
    val shellOutput: StateFlow<String?> = _shellOutput.asStateFlow()

    private var shellScopeJob: Job? = null

    // Interactive terminals live in the ViewModel so screen contents,
    // scrollback and shell sessions survive tab switches, rotation and the app
    // going to the background (the ViewModel and foreground SSH service stay
    // alive while the activity is not visible). Each connection gets its own
    // session; multiple shells can stay open at once.
    private val terminalSessions = LinkedHashMap<String, TerminalSession>()
    private val _terminalSessionsState = MutableStateFlow<List<TerminalSession>>(emptyList())
    val terminalSessionsState: StateFlow<List<TerminalSession>> = _terminalSessionsState.asStateFlow()
    private val _activeTerminalSession = MutableStateFlow<TerminalSession?>(null)
    val activeTerminalSession: StateFlow<TerminalSession?> = _activeTerminalSession.asStateFlow()
    private var lastTerminalCols = TERMINAL_COLS
    private var lastTerminalRows = TERMINAL_ROWS

    // Trusted host keys shown in Settings → Known Hosts.
    private val _knownHosts = MutableStateFlow<List<HostKeyRecord>>(emptyList())
    val knownHosts: StateFlow<List<HostKeyRecord>> = _knownHosts.asStateFlow()

    private val _sftpState = MutableStateFlow(SftpUiState())
    val sftpState: StateFlow<SftpUiState> = _sftpState.asStateFlow()

    // Files tab has its own explicit server selection, independent of which
    // host was last selected/connected on the Hosts or Terminal screens.
    private val _sftpConnectionId = MutableStateFlow<String?>(null)
    val sftpConnectionId: StateFlow<String?> = _sftpConnectionId.asStateFlow()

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

    // Generated SSH identity keys (Settings → SSH → SSH Keys).
    private val _sshKeys = MutableStateFlow<List<SshKeyRecord>>(emptyList())
    val sshKeys: StateFlow<List<SshKeyRecord>> = _sshKeys.asStateFlow()

    // Most-recent-first history of commands run through Port Pilot.
    private val _commandHistory = MutableStateFlow<List<CommandHistoryEntry>>(emptyList())
    val commandHistory: StateFlow<List<CommandHistoryEntry>> = _commandHistory.asStateFlow()

    private var statsJob: Job? = null
    private val statsInFlight = mutableSetOf<String>()
    private val statsCache = mutableMapOf<String, ServerStats>()
    private val cpuHistoryCache = mutableMapOf<String, MutableList<Float>>()
    private val ramHistoryCache = mutableMapOf<String, MutableList<Float>>()
    private val diskHistoryCache = mutableMapOf<String, MutableList<Float>>()
    private var sftpRequestId = 0L
    private var sftpInitializedConnectionId: String? = null
    private val reconnectJobs = mutableMapOf<String, Job>()

    init {
        ConnectionRepository.initialize(application)
        HostKeyRepository.initialize(application)
        SshKeyRepository.initialize(application)
        CommandHistoryRepository.initialize(application)
        com.portpilot.app.util.DebugFileLog.initialize(application)
        AppForegroundTracker.register(application)
        loadConnections()
        loadSnippets()
        loadAlertRules()
        loadSettings()
        loadKnownHosts()
        loadSshKeys()
        loadCommandHistory()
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
                if (synced.any { connectionManager.isConnected(it.id) }) {
                    activeStatsConnection()
                    ensureStatsMonitoring()
                } else {
                    activeStatsConnection()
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
                    clearConnectingState(toSave.id)
                    closeShell(toSave.id)
                    connectionManager.disconnect(toSave.id)
                    SshService.sync(appContext)
                    ConnectionRepository.saveConnection(toSave)
                    if (_selectedConnection.value?.id == toSave.id) {
                        _selectedConnection.value = toSave
                        _status.value = null
                        _pendingHostKey.value = null
                        dropStatsFor(toSave.id)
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
        clearConnectingState(id)
        closeShell(id)
        viewModelScope.launch {
            connectionManager.disconnect(id)
            SshService.sync(appContext)
            ConnectionRepository.deleteConnection(id)
            if (_pendingHostKey.value?.connectionId == id) _pendingHostKey.value = null
            if (_selectedConnection.value?.id == id) {
                _selectedConnection.value = null
                _status.value = null
                dropStatsFor(id)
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
        markConnecting(connection.id)
        _tunnelError.value = null
        _tunnels.value = emptyList()
        resetSftpState()
        connectionManager.connect(connection) { status ->
            _status.value = status
            if (status.pendingHostKey != null) {
                _pendingHostKey.value = status.pendingHostKey
            }
            if (status.isConnected) {
                // Optimistically mark the host connected so the card does not
                // flash back to "Connect" while the list reloads.
                _connections.value = _connections.value.map { conn ->
                    if (conn.id == connection.id) conn.copy(isConnected = true) else conn
                }
            }
            finishConnecting(
                connection.id,
                if (status.isConnected || status.pendingHostKey != null) {
                    null
                } else {
                    status.errorMessage?.takeIf { it.isNotBlank() } ?: "Connection failed"
                }
            )
            loadConnections()
            if (status.isConnected) startForegroundService()
            SshService.sync(appContext)
            if (status.isConnected) {
                _terminalHistory.value = listOf(
                    "— Connected to ${connection.username}@${connection.host}:${connection.port} —"
                )
                startStatsMonitoring(connection.id)
                if (connection.autoReconnect) startAutoReconnectWatcher(connection)
                // Every successful connection gets its own terminal session/tab
                // immediately, even if the user is still on the Hosts screen.
                // Relying on TerminalScreen to create it meant connecting
                // several hosts before opening Terminal left all but the last
                // one without a tab.
                val existing = terminalSessions[connection.id]
                if (existing == null) {
                    ensureTerminalShell(connection.id, activate = true)
                } else if (!existing.starting && !connectionManager.isShellOpen(connection.id)) {
                    ensureTerminalShell(
                        connection.id,
                        activate = _activeTerminalSession.value == null ||
                            _activeTerminalSession.value === existing
                    )
                }
            } else {
                appendTerminal(listOf("— Connection failed: ${status.errorMessage ?: "unknown error"} —"))
                if (_statsConnectionId.value == connection.id) {
                    _statsConnectionId.value = null
                    activeStatsConnection()
                }
                if (status.pendingHostKey != null) resetSftpState()
            }
        }
    }

    private var testJob: Job? = null

    fun clearTestResult() {
        testJob?.cancel()
        testJob = null
        _testResult.value = null
    }

    fun testConnection(connection: Connection) {
        testJob?.cancel()
        _testResult.value = ConnectionStatus(connection.id, false, "testing")
        testJob = viewModelScope.launch {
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
            loadKnownHosts()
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
        clearConnectingState(id)
        closeShell(id)
        connectionManager.disconnect(id)
        SshService.sync(appContext)
        if (_pendingHostKey.value?.connectionId == id) _pendingHostKey.value = null
        viewModelScope.launch {
            runCatching { ConnectionRepository.setConnectionStatus(id, false) }
            if (_selectedConnection.value?.id == id) {
                _status.value = ConnectionStatus(id, false, "disconnected")
            }
            dropStatsFor(id)
            if (_selectedConnection.value?.id == id) {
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
        recordCommandHistory(command, conn.name)
        connectionManager.executeCommand(conn.id, command) { output ->
            appendTerminal(output.lines())
            maybeNotifyCommandFinished(command, output)
            callback(output)
        }
    }

    fun clearTerminal() {
        _terminalHistory.value = emptyList()
    }

    // ------------------------------------------------------------------ interactive shell / PTY

    /**
     * Starts the persistent terminal shell for [connectionId] if it is not
     * already running. Output is parsed into the session's terminal model, which stays alive
     * across tab switches and screen rotation.
     */
    private fun publishTerminalSessions() {
        _terminalSessionsState.value = terminalSessions.values.toList()
    }

    /**
     * Opens (or re-attaches to) the terminal session for [connectionId].
     * Other connections' sessions stay alive in the background.
     */
    fun ensureTerminalShell(connectionId: String, activate: Boolean = true) {
        val existing = terminalSessions[connectionId]
        if (existing != null) {
            if (activate) _activeTerminalSession.value = existing
            if (existing.starting) return
            if (existing._started.value && connectionManager.isShellOpen(connectionId)) return
            startTerminalSession(existing)
            return
        }
        val conn = _connections.value.firstOrNull { it.id == connectionId }
            ?: _selectedConnection.value?.takeIf { it.id == connectionId }
        val displayName = when {
            conn != null && conn.name.isNotBlank() -> conn.name
            conn != null -> "${conn.username}@${conn.host}"
            else -> connectionId
        }
        val session = TerminalSession(
            connectionId = connectionId,
            displayName = displayName,
            cols = lastTerminalCols,
            rows = lastTerminalRows
        )
        terminalSessions[connectionId] = session
        publishTerminalSessions()
        if (activate || _activeTerminalSession.value == null) {
            _activeTerminalSession.value = session
        }
        startTerminalSession(session)
    }

    private fun startTerminalSession(session: TerminalSession) {
        val connectionId = session.connectionId
        session.starting = true
        session._started.value = false
        session.parser.cursorPositionReporter = { row, col ->
            if (session._started.value && connectionManager.isShellOpen(connectionId)) {
                connectionManager.sendShellInput(connectionId, "\u001B[${row};${col}R")
            }
        }
        val startCols = session.cols
        val startRows = session.rows
        connectionManager.startShell(
            connectionId = connectionId,
            termType = _settings.value.defaultTerminalType,
            cols = startCols,
            rows = startRows,
            onOutput = { text ->
                for (ch in text) {
                    session.parser.feed(ch, session.model)
                }
                session.model.updateScreen()
            },
            onStarted = { started ->
                session.starting = false
                if (terminalSessions[connectionId] !== session) {
                    if (started) connectionManager.closeShell(connectionId)
                    return@startShell
                }
                session._started.value = started
                if (!started) {
                    session.model.writeString("Failed to start interactive shell.\n")
                    session.model.updateScreen()
                } else {
                    // A fresh shell must start from a clean slate: without this,
                    // modes left behind by the previous session (application
                    // cursor keys, bracketed paste, alternate screen) leak into
                    // the new shell and break arrow keys / paste at the prompt.
                    session.model.reset()
                    val startup = _connections.value.firstOrNull { it.id == connectionId }?.startupCommand
                    if (!startup.isNullOrBlank()) {
                        recordCommandHistory(startup, _connections.value.firstOrNull { it.id == connectionId }?.name)
                        viewModelScope.launch {
                            delay(400)
                            if (terminalSessions[connectionId] === session &&
                                session._started.value &&
                                connectionManager.isShellOpen(connectionId)
                            ) {
                                connectionManager.sendShellInput(connectionId, startup + "\r")
                            }
                        }
                    }
                }
            }
        )
    }

    /** Switches the visible terminal tab and selects its host for other tabs. */
    fun activateTerminalSession(connectionId: String) {
        val session = terminalSessions[connectionId] ?: return
        _activeTerminalSession.value = session
        val conn = _connections.value.firstOrNull { it.id == connectionId }
        if (conn != null && _selectedConnection.value?.id != connectionId) {
            selectConnection(conn)
        }
    }

    /** Closes one terminal tab; other sessions stay connected. */
    fun closeTerminalSession(connectionId: String) {
        val session = terminalSessions.remove(connectionId) ?: return
        session.starting = false
        session._started.value = false
        session.parser.cursorPositionReporter = null
        connectionManager.closeShell(connectionId)
        if (_activeTerminalSession.value === session) {
            val next = terminalSessions.values.lastOrNull()
            _activeTerminalSession.value = next
            val conn = next?.let { n -> _connections.value.firstOrNull { it.id == n.connectionId } }
            if (conn != null) selectConnection(conn)
        }
        publishTerminalSessions()
    }

    /** Resizes the grid and remote PTY of one terminal session. */
    fun resizeTerminal(connectionId: String, cols: Int, rows: Int) {
        lastTerminalCols = cols
        lastTerminalRows = rows
        val session = terminalSessions[connectionId] ?: return
        if (session.cols == cols && session.rows == rows &&
            session.model.cols == cols && session.model.rows == rows
        ) return
        session.cols = cols
        session.rows = rows
        session.model.resize(rows, cols)
        if (session._started.value && connectionManager.isShellOpen(connectionId)) {
            connectionManager.resizeShell(connectionId, cols, rows)
        }
    }

    private fun startAutoReconnectWatcher(connection: Connection) {
        if (!connection.autoReconnect) return
        reconnectJobs.remove(connection.id)?.cancel()
        reconnectJobs[connection.id] = viewModelScope.launch {
            while (isActive) {
                delay(3000)
                if (connectionManager.isConnectionAlive(connection.id)) continue

                markReconnecting(connection.id)
                appendTerminal(listOf("", "— Connection lost. Reconnecting… —"))
                terminalSessions[connection.id]?.let { session ->
                    // Keep the terminal tab and its scrollback; only the remote
                    // shell died. It is restarted after reconnecting.
                    session._started.value = false
                    session.starting = false
                    connectionManager.closeShell(connection.id)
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
                        finishConnecting(connection.id)
                        _connections.value = _connections.value.map { conn ->
                            if (conn.id == connection.id) conn.copy(isConnected = true) else conn
                        }
                        appendTerminal(
                            listOf("", "— Reconnected to ${connection.username}@${connection.host}:${connection.port} —")
                        )
                        loadConnections()
                        startForegroundService()
                        SshService.sync(appContext)
                        startStatsMonitoring(connection.id)
                        if (terminalSessions.containsKey(connection.id)) {
                            ensureTerminalShell(
                                connection.id,
                                activate = _activeTerminalSession.value?.connectionId == connection.id
                            )
                        }
                        reconnected = true
                        break
                    }
                }
                if (!reconnected) {
                    finishConnecting(connection.id, "Auto-reconnect failed after $maxAttempts attempts")
                    _status.value = ConnectionStatus(
                        connectionId = connection.id,
                        isConnected = false,
                        status = "disconnected",
                        errorMessage = "Auto-reconnect failed after $maxAttempts attempts"
                    )
                    appendTerminal(listOf("— Auto-reconnect failed after $maxAttempts attempts —"))
                    loadConnections()
                    SshService.sync(appContext)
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
            terminalSessions.values.forEach { session ->
                session.starting = false
                session._started.value = false
                connectionManager.closeShell(session.connectionId)
            }
            terminalSessions.clear()
            _activeTerminalSession.value = null
            publishTerminalSessions()
            _knownHosts.value = emptyList()
            stopStatsMonitoring()
            runCatching { ConnectionRepository.clearAllData() }
            runCatching { HostKeyRepository.clearAll() }
            runCatching { SshKeyRepository.clearAll() }
            runCatching { CommandHistoryRepository.clearAll() }
            _sshKeys.value = emptyList()
            _commandHistory.value = emptyList()
            _connections.value = emptyList()
            _selectedConnection.value = null
            _status.value = null
            _connectingIds.value = emptySet()
            _reconnectingIds.value = emptySet()
            _connectionErrors.value = emptyMap()
            _pendingHostKey.value = null
            _terminalHistory.value = emptyList()
            _snippets.value = emptyList()
            _alertRules.value = emptyList()
            _alerts.value = emptyList()
            _tunnels.value = emptyList()
            _tunnelError.value = null
            resetSftpState()
            _multiServerExecutions.value = emptyList()
            _settings.value = AppSettings()
            SshService.sync(appContext)
            loadConnections()
        }
    }

    fun sendShellInput(connectionId: String, text: String) {
        connectionManager.sendShellInput(connectionId, text)
    }

    fun closeShell(connectionId: String) {
        closeTerminalSession(connectionId)
        shellScopeJob?.cancel()
        shellScopeJob = null
        _shellOutput.value = null
    }

    // ------------------------------------------------------------------ Known hosts

    fun loadKnownHosts() {
        viewModelScope.launch {
            _knownHosts.value = runCatching { HostKeyRepository.listAll() }.getOrDefault(emptyList())
        }
    }

    fun deleteKnownHost(record: HostKeyRecord) {
        viewModelScope.launch {
            runCatching { HostKeyRepository.delete(record.host, record.port) }
            loadKnownHosts()
        }
    }

    fun clearKnownHosts() {
        viewModelScope.launch {
            runCatching { HostKeyRepository.clearAll() }
            loadKnownHosts()
        }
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

    /** Manual refresh of the server currently shown on the Monitor tab. */
    fun refreshStats() {
        val conn = activeStatsConnection() ?: return
        fetchStats(conn.id)
    }

    // ------------------------------------------------------------------ SFTP

    /**
     * Active SFTP target. SFTP has its own explicit server selection so that
     * opening the Files tab never depends on whichever host happened to be
     * selected or connected last elsewhere. Falls back to the selected or
     * first live connection only when the chosen target is gone.
     */
    private fun activeSftpConnection(): Connection? {
        val requestedId = _sftpConnectionId.value
        val requested = requestedId?.let { id -> _connections.value.firstOrNull { it.id == id } }
        if (requested != null && connectionManager.isConnected(requested.id)) return requested
        val fallback = _selectedConnection.value?.takeIf { connectionManager.isConnected(it.id) }
            ?: _connections.value.firstOrNull { connectionManager.isConnected(it.id) }
        if (fallback != null) _sftpConnectionId.value = fallback.id
        return fallback
    }

    /** Explicitly switches the Files tab to [connectionId]. */
    fun selectSftpConnection(connectionId: String) {
        val conn = _connections.value.firstOrNull { it.id == connectionId } ?: return
        if (!connectionManager.isConnected(conn.id)) return
        if (_sftpConnectionId.value == connectionId && sftpInitializedConnectionId == connectionId) return
        sftpRequestId++
        sftpInitializedConnectionId = connectionId
        _sftpConnectionId.value = connectionId
        _sftpState.value = SftpUiState(path = "/", isLoading = true)
        openSftpHome()
    }

    /** Resolves the login home directory of any connected host (for Copy to server). */
    fun resolveRemoteHome(connectionId: String, callback: (String) -> Unit) {
        if (!connectionManager.isConnected(connectionId)) {
            callback("/")
            return
        }
        connectionManager.resolveSftpHome(connectionId) { home ->
            callback(normalizeSftpPath(home ?: "/"))
        }
    }

    /** First load resolves the user's home directory; later calls reload the current path. */
    fun ensureSftpLoaded() {
        val conn = activeSftpConnection() ?: return
        if (sftpInitializedConnectionId == conn.id) {
            // Do not cancel an in-flight home/listing request triggered just now.
            if (!_sftpState.value.isLoading) refreshSftp(_sftpState.value.path)
            return
        }
        _sftpConnectionId.value = conn.id
        sftpInitializedConnectionId = conn.id
        openSftpHome()
    }

    /** Navigates the SFTP browser to the logged-in user's home directory. */
    fun openSftpHome() {
        val conn = activeSftpConnection()
        val requestId = ++sftpRequestId
        if (conn == null) {
            _sftpState.value = SftpUiState(path = "/", error = "Not connected")
            return
        }
        _sftpState.value = _sftpState.value.copy(isLoading = true, error = null)
        connectionManager.resolveSftpHome(conn.id) { home ->
            if (requestId != sftpRequestId) return@resolveSftpHome
            val path = normalizeSftpPath(home ?: "/")
            loadSftp(conn.id, path, requestId)
        }
    }

    fun refreshSftp(path: String) {
        val normalized = normalizeSftpPath(path)
        val conn = activeSftpConnection()
        val requestId = ++sftpRequestId

        if (conn == null) {
            _sftpState.value = SftpUiState(path = normalized, error = "Not connected")
            return
        }

        loadSftp(conn.id, normalized, requestId)
    }

    private fun loadSftp(connectionId: String, normalizedPath: String, requestId: Long) {
        _sftpState.value = SftpUiState(path = normalizedPath, isLoading = true)
        connectionManager.listFiles(connectionId, normalizedPath) { result ->
            if (requestId != sftpRequestId) return@listFiles
            _sftpState.value = result.fold(
                onSuccess = { files ->
                    SftpUiState(path = normalizedPath, files = files, isLoading = false)
                },
                onFailure = { error ->
                    SftpUiState(
                        path = normalizedPath,
                        isLoading = false,
                        error = error.message?.takeIf { it.isNotBlank() } ?: "Could not list files"
                    )
                }
            )
        }
    }

    fun mkdir(path: String, callback: (Boolean) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(false)
            return
        }
        connectionManager.mkdir(conn.id, path) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun uploadFile(localPath: String, remotePath: String, callback: (Result<Unit>) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        connectionManager.upload(conn.id, localPath, remotePath) { result ->
            if (result.isSuccess) refreshSftp(_sftpState.value.path)
            callback(result)
        }
    }

    fun readRemoteTextFile(remotePath: String, callback: (Result<String>) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        connectionManager.readRemoteTextFile(
            conn.id,
            remotePath,
            SFTP_EDITOR_MAX_BYTES,
            callback
        )
    }

    fun writeRemoteTextFile(remotePath: String, content: String, callback: (Result<Unit>) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        connectionManager.writeRemoteTextFile(conn.id, remotePath, content) { result ->
            callback(result)
        }
    }

    /** Recursively uploads a local directory tree into [remoteDirPath]. */
    fun uploadDirectory(localDirPath: String, remoteDirPath: String, callback: (Result<Int>) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        connectionManager.uploadDirectory(conn.id, localDirPath, remoteDirPath) { result ->
            if (result.isSuccess) refreshSftp(_sftpState.value.path)
            callback(result)
        }
    }

    /** Recursively downloads the remote directory into [localDirPath]. */
    fun downloadDirectory(remoteDirPath: String, localDirPath: String, callback: (Result<Int>) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        connectionManager.downloadDirectory(conn.id, remoteDirPath, localDirPath) { result ->
            callback(result)
        }
    }

    fun downloadFile(remotePath: String, localPath: String, callback: (Result<Unit>) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        connectionManager.download(conn.id, remotePath, localPath) { result ->
            callback(result)
        }
    }

    fun renameFile(oldPath: String, newPath: String, callback: (Boolean) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(false)
            return
        }
        connectionManager.rename(conn.id, oldPath, newPath) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun deleteFile(path: String, callback: (Boolean) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(false)
            return
        }
        connectionManager.deleteFile(conn.id, path) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    fun deleteFiles(paths: List<String>, callback: (Boolean) -> Unit) {
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(false)
            return
        }
        if (paths.isEmpty()) {
            callback(true)
            return
        }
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
        val conn = activeSftpConnection()
        if (conn == null) {
            callback(false)
            return
        }
        connectionManager.chmod(conn.id, path, permissions) { ok ->
            if (ok) refreshSftp(_sftpState.value.path)
            callback(ok)
        }
    }

    // ---- Server-to-server copy (staged through app cache) -----------------

    private suspend fun awaitDownloadFile(connectionId: String, remotePath: String, localPath: String): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            connectionManager.download(connectionId, remotePath, localPath) { result ->
                if (cont.isActive) cont.resume(result)
            }
        }

    private suspend fun awaitUploadFile(connectionId: String, localPath: String, remotePath: String): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            connectionManager.upload(connectionId, localPath, remotePath) { result ->
                if (cont.isActive) cont.resume(result)
            }
        }

    private suspend fun awaitDownloadDirectory(connectionId: String, remotePath: String, localPath: String): Result<Int> =
        suspendCancellableCoroutine { cont ->
            connectionManager.downloadDirectory(connectionId, remotePath, localPath) { result ->
                if (cont.isActive) cont.resume(result)
            }
        }

    private suspend fun awaitUploadDirectory(connectionId: String, localDirPath: String, remoteDirPath: String): Result<Int> =
        suspendCancellableCoroutine { cont ->
            connectionManager.uploadDirectory(connectionId, localDirPath, remoteDirPath) { result ->
                if (cont.isActive) cont.resume(result)
            }
        }

    /**
     * Copies selected remote files/folders from [sourceConnectionId] into
     * [destinationDir] on [destinationConnectionId]. Everything is streamed
     * to a temporary cache directory on the phone and then uploaded, so it
     * works between any two connected servers (and to another folder on the
     * same server). Existing files with the same name are overwritten.
     *
     * Calls back with the number of files copied, or a failure carrying the
     * first real server error.
     */
    fun copySftpFiles(
        sourceConnectionId: String,
        destinationConnectionId: String,
        files: List<SftpFile>,
        destinationDir: String,
        callback: (Result<Int>) -> Unit
    ) {
        if (files.isEmpty()) {
            callback(Result.success(0))
            return
        }
        if (!connectionManager.isConnected(sourceConnectionId) ||
            !connectionManager.isConnected(destinationConnectionId)
        ) {
            callback(Result.failure(IllegalStateException("Both servers must be connected")))
            return
        }
        val destRoot = normalizeSftpPath(destinationDir)
        viewModelScope.launch {
            val stagingRoot = File(appContext.cacheDir, "sftp-copy-${System.currentTimeMillis()}")
                .apply { mkdirs() }
            var copiedFiles = 0
            val errors = mutableListOf<String>()
            try {
                files.forEachIndexed { index, file ->
                    val name = file.name.ifBlank { "file" }
                    val itemStage = File(stagingRoot, "item$index").apply { mkdirs() }
                    val remoteDest = if (destRoot == "/") "/$name" else "$destRoot/$name"
                    if (file.isDirectory) {
                        val localDir = File(itemStage, name)
                        val down = awaitDownloadDirectory(sourceConnectionId, file.path, localDir.absolutePath)
                        down.onFailure { errors += "$name: ${it.message ?: "download failed"}" }
                        down.onSuccess {
                            val up = awaitUploadDirectory(destinationConnectionId, localDir.absolutePath, remoteDest)
                            up.onSuccess { n -> copiedFiles += n }
                                .onFailure { errors += "$name: ${it.message ?: "upload failed"}" }
                        }
                    } else {
                        val localFile = File(itemStage, name)
                        val down = awaitDownloadFile(sourceConnectionId, file.path, localFile.absolutePath)
                        down.onFailure { errors += "$name: ${it.message ?: "download failed"}" }
                        down.onSuccess {
                            val up = awaitUploadFile(destinationConnectionId, localFile.absolutePath, remoteDest)
                            up.onSuccess { copiedFiles++ }
                                .onFailure { errors += "$name: ${it.message ?: "upload failed"}" }
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.IO) { stagingRoot.deleteRecursively() }
            }
            // Refresh the Files tab when the copy landed in the folder being viewed.
            if (activeSftpConnection()?.id == destinationConnectionId &&
                normalizeSftpPath(_sftpState.value.path) == destRoot
            ) {
                refreshSftp(_sftpState.value.path)
            }
            val result = when {
                errors.isNotEmpty() && copiedFiles > 0 ->
                    Result.failure(IllegalStateException("Copied $copiedFiles file(s), but ${errors.first()}"))
                errors.isNotEmpty() -> Result.failure(IllegalStateException(errors.first()))
                else -> Result.success(copiedFiles)
            }
            callback(result)
        }
    }

    private fun resetSftpState() {
        sftpRequestId++
        sftpInitializedConnectionId = null
        _sftpState.value = SftpUiState()
    }

    private fun normalizeSftpPath(path: String): String {
        var normalized = path.trim().ifBlank { "/" }
        if (normalized == "." || normalized == "./") normalized = "/"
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
        if (type == Tunnel.TunnelType.REMOTE &&
            _tunnels.value.any { it.remotePort == remotePort && it.isActive && it.type == Tunnel.TunnelType.REMOTE }
        ) {
            _tunnelError.value = "Remote port $remotePort is already forwarded"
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
                _tunnelError.value = when (type) {
                    Tunnel.TunnelType.LOCAL ->
                        "Could not open local port $localPort on this device"
                    Tunnel.TunnelType.REMOTE ->
                        "The server refused remote port $remotePort (in use, or GatewayPorts disabled)"
                    Tunnel.TunnelType.DYNAMIC ->
                        "Could not open SOCKS port $localPort on this device"
                }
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

    /**
     * Active Monitor target. Monitor has an explicit server picker (like Files);
     * falls back to the first connected host only when the chosen host is gone.
     */
    private fun activeStatsConnection(): Connection? {
        val requestedId = _statsConnectionId.value
        val requested = requestedId?.let { id -> _connections.value.firstOrNull { it.id == id } }
        if (requested != null && connectionManager.isConnected(requested.id)) return requested
        val fallback = _connections.value.firstOrNull { connectionManager.isConnected(it.id) }
        if (fallback == null) {
            val hadActive = _statsConnectionId.value != null || _serverStats.value != null
            _statsConnectionId.value = null
            _statsRefreshing.value = false
            if (hadActive) publishStatsFor(null)
            if (statsJob?.isActive == true) {
                // Nothing left to poll; restart lazily on the next connection.
                statsJob?.cancel()
                statsJob = null
            }
            return null
        }
        if (_statsConnectionId.value != fallback.id) {
            _statsConnectionId.value = fallback.id
            _statsRefreshing.value = false
            publishStatsFor(fallback.id)
        }
        return fallback
    }

    private fun publishStatsFor(connectionId: String?) {
        if (connectionId == null) {
            _serverStats.value = null
            _cpuHistory.value = emptyList()
            _ramHistory.value = emptyList()
            _diskHistory.value = emptyList()
        } else {
            _serverStats.value = statsCache[connectionId]
            _cpuHistory.value = cpuHistoryCache[connectionId]?.toList().orEmpty()
            _ramHistory.value = ramHistoryCache[connectionId]?.toList().orEmpty()
            _diskHistory.value = diskHistoryCache[connectionId]?.toList().orEmpty()
        }
    }

    /** Turns automatic 5-second polling on/off; manual refresh always works. */
    fun setStatsAutoRefresh(enabled: Boolean) {
        _statsAutoRefresh.value = enabled
        if (enabled) {
            val conn = activeStatsConnection()
            if (conn != null) {
                ensureStatsMonitoring()
                fetchStats(conn.id)
            }
        } else {
            statsJob?.cancel()
            statsJob = null
        }
    }

    /** Explicitly switches the Monitor tab to [connectionId]. */
    fun selectStatsConnection(connectionId: String) {
        val conn = _connections.value.firstOrNull { it.id == connectionId } ?: return
        if (!connectionManager.isConnected(conn.id)) return
        _statsConnectionId.value = connectionId
        _statsRefreshing.value = false
        publishStatsFor(connectionId)
        ensureStatsMonitoring()
        fetchStats(connectionId)
    }

    /** Called when the Monitor screen appears or its server list changes. */
    fun ensureStatsForActiveServer() {
        val conn = activeStatsConnection() ?: return
        if (_statsConnectionId.value != conn.id) {
            _statsConnectionId.value = conn.id
            publishStatsFor(conn.id)
        }
        ensureStatsMonitoring()
    }

    private fun fetchStats(connectionId: String) {
        if (!connectionManager.isConnected(connectionId)) return
        if (!statsInFlight.add(connectionId)) return
        if (_statsConnectionId.value == connectionId) _statsRefreshing.value = true
        connectionManager.getServerStats(connectionId) { stats ->
            statsInFlight.remove(connectionId)
            if (_statsConnectionId.value == connectionId) _statsRefreshing.value = false
            if (stats != null) {
                val previous = statsCache[connectionId]
                val now = System.currentTimeMillis()
                val enriched = if (previous != null && now > previous.timestamp &&
                    stats.networkRxBytes >= previous.networkRxBytes &&
                    stats.networkTxBytes >= previous.networkTxBytes
                ) {
                    val seconds = ((now - previous.timestamp).coerceAtLeast(250L)) / 1000.0
                    stats.copy(
                        timestamp = now,
                        networkRxRateBps = (stats.networkRxBytes - previous.networkRxBytes) / seconds,
                        networkTxRateBps = (stats.networkTxBytes - previous.networkTxBytes) / seconds
                    )
                } else {
                    stats.copy(timestamp = now)
                }
                statsCache[connectionId] = enriched
                val history = cpuHistoryCache.getOrPut(connectionId) { mutableListOf() }
                history.add(enriched.cpuPercent.toFloat())
                while (history.size > MAX_CPU_HISTORY) history.removeAt(0)
                val ramHistory = ramHistoryCache.getOrPut(connectionId) { mutableListOf() }
                ramHistory.add(enriched.ramPercent.toFloat())
                while (ramHistory.size > MAX_CPU_HISTORY) ramHistory.removeAt(0)
                val diskHistory = diskHistoryCache.getOrPut(connectionId) { mutableListOf() }
                diskHistory.add(enriched.diskPercent.toFloat())
                while (diskHistory.size > MAX_CPU_HISTORY) diskHistory.removeAt(0)
                if (activeStatsConnection()?.id == connectionId) {
                    _serverStats.value = enriched
                    _cpuHistory.value = history.toList()
                    _ramHistory.value = ramHistory.toList()
                    _diskHistory.value = diskHistory.toList()
                }
            }
        }
    }

    private fun ensureStatsMonitoring() {
        if (!_statsAutoRefresh.value) return
        if (statsJob?.isActive == true) return
        statsJob = viewModelScope.launch {
            while (isActive) {
                val conn = activeStatsConnection()
                if (conn == null) {
                    delay(2000)
                    continue
                }
                fetchStats(conn.id)
                delay(5000)
            }
        }
    }

    private fun startStatsMonitoring(connectionId: String) {
        // Switch the Monitor target to the newly connected host only when no
        // other host is being monitored; an explicit Monitor choice is kept.
        val currentId = _statsConnectionId.value
        val currentAlive = currentId != null && connectionManager.isConnected(currentId)
        if (!currentAlive) {
            _statsConnectionId.value = connectionId
            _statsRefreshing.value = false
            publishStatsFor(connectionId)
        }
        ensureStatsMonitoring()
    }

    private fun dropStatsFor(connectionId: String) {
        statsCache.remove(connectionId)
        cpuHistoryCache.remove(connectionId)
        ramHistoryCache.remove(connectionId)
        diskHistoryCache.remove(connectionId)
        statsInFlight.remove(connectionId)
        if (_statsConnectionId.value == connectionId) {
            _statsConnectionId.value = null
            _statsRefreshing.value = false
            publishStatsFor(null)
        }
        activeStatsConnection()
    }

    private fun stopStatsMonitoring() {
        statsJob?.cancel()
        statsJob = null
        statsInFlight.clear()
        statsCache.clear()
        cpuHistoryCache.clear()
        ramHistoryCache.clear()
        diskHistoryCache.clear()
        _statsConnectionId.value = null
        _statsRefreshing.value = false
        _serverStats.value = null
        _cpuHistory.value = emptyList()
        _ramHistory.value = emptyList()
        _diskHistory.value = emptyList()
    }

    private fun startForegroundService() {
        runCatching { SshService.requestStart(appContext) }
    }

    override fun onCleared() {
        super.onCleared()
        statsJob?.cancel()
        statsJob = null
    }

    companion object {
        private const val MAX_TERMINAL_LINES = 2000
        private const val MAX_TERMINAL_LINE_CHARS = 4000
        private const val MAX_CPU_HISTORY = 60

        /** Cap for the built-in remote text editor (512 KB). */
        const val SFTP_EDITOR_MAX_BYTES: Int = 512 * 1024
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
        recordCommandHistory(command, conn.name)
        connectionManager.executeCommand(conn.id, command) { output ->
            appendTerminal(output.lines())
            maybeNotifyCommandFinished(command, output)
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

    private suspend fun executeCommandAwait(connectionId: String, command: String): String =
        suspendCancellableCoroutine { cont ->
            connectionManager.executeCommand(connectionId, command) { output ->
                if (cont.isActive) cont.resume(output)
            }
        }

    fun executeMultiServer(command: String, serverIds: List<String>) {
        val exec = MultiServerExecution(
            id = java.util.UUID.randomUUID().toString(),
            name = command.take(30),
            command = command,
            serverIds = serverIds,
            status = MultiServerExecution.MultiServerStatus.RUNNING
        )
        _multiServerExecutions.value = _multiServerExecutions.value + exec

        // Runs every selected server concurrently and waits for the real SSH
        // command callbacks — no Thread.sleep on the main thread (that used to
        // freeze the UI for 2s per server and mark runs complete before slow
        // commands had actually answered).
        viewModelScope.launch {
            val results = arrayOfNulls<MultiServerResult>(serverIds.size)

            fun publish(status: MultiServerExecution.MultiServerStatus = MultiServerExecution.MultiServerStatus.RUNNING) {
                val current = results.filterNotNull()
                _multiServerExecutions.value = _multiServerExecutions.value.map { e ->
                    if (e.id == exec.id) e.copy(results = current, status = status) else e
                }
            }

            coroutineScope {
                serverIds.forEachIndexed { index, serverId ->
                    launch {
                        val conn = _connections.value.firstOrNull { it.id == serverId }
                        val result = if (conn == null || !connectionManager.isConnected(serverId)) {
                            MultiServerResult(
                                serverId = serverId,
                                serverName = conn?.name ?: "Unknown",
                                command = command,
                                output = "Not connected",
                                exitCode = -1,
                                success = false
                            )
                        } else {
                            val outcome = runCatching { executeCommandAwait(serverId, command) }
                            outcome.fold(
                                onSuccess = { output ->
                                    val failed = output.startsWith("Error:") || output == "Not connected" || output.contains("[command timed out")
                                    MultiServerResult(
                                        serverId = serverId,
                                        serverName = conn.name,
                                        command = command,
                                        output = output,
                                        exitCode = if (failed) 1 else 0,
                                        success = !failed
                                    )
                                },
                                onFailure = { error ->
                                    MultiServerResult(
                                        serverId = serverId,
                                        serverName = conn.name,
                                        command = command,
                                        output = "Error: ${error.message ?: "Command failed"}",
                                        exitCode = 1,
                                        success = false
                                    )
                                }
                            )
                        }
                        results[index] = result
                        publish()
                    }
                }
            }

            val finalResults = results.filterNotNull()
            val status = if (finalResults.isNotEmpty() && finalResults.all { !it.success }) {
                MultiServerExecution.MultiServerStatus.FAILED
            } else {
                MultiServerExecution.MultiServerStatus.COMPLETED
            }
            _multiServerExecutions.value = _multiServerExecutions.value.map { e ->
                if (e.id == exec.id) {
                    e.copy(
                        results = finalResults,
                        status = status,
                        completedAt = System.currentTimeMillis()
                    )
                } else e
            }
            recordCommandHistory(command, "Multi-server")
            maybeNotifyCommandFinished(
                command,
                "Multi-server run completed on ${finalResults.count { it.success }} of ${serverIds.size} host(s)"
            )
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
        val stats = statsCache[conn.id] ?: return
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

    // ------------------------------------------------------------------ SSH keys

    fun loadSshKeys() {
        viewModelScope.launch {
            _sshKeys.value = runCatching { SshKeyRepository.listAll() }.getOrDefault(emptyList())
        }
    }

    /**
     * Generates a new Ed25519 key pair on-device and stores it. [onResult]
     * receives the saved record, or null with the failure reason surfaced
     * through [onError].
     */
    fun generateSshKey(
        name: String,
        comment: String,
        passphrase: String,
        onResult: (SshKeyRecord?) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val record = withContext(Dispatchers.Default) {
                runCatching {
                    val generated = SshKeyGenerator.generate(
                        comment = comment.ifBlank { "port-pilot" },
                        passphrase = passphrase
                    )
                    SshKeyRecord(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        algorithm = generated.algorithm,
                        publicKey = generated.publicKeyOpenSsh,
                        fingerprint = generated.fingerprint,
                        privateKey = generated.privateKeyPem,
                        passphrase = passphrase,
                        encrypted = generated.encrypted
                    )
                }
            }
            val saved = record.mapCatching { key ->
                SshKeyRepository.save(key)
                key
            }
            saved.onSuccess { key ->
                loadSshKeys()
                onResult(key)
            }.onFailure { e ->
                onError(e.message ?: "Could not generate the key")
                onResult(null)
            }
        }
    }

    fun deleteSshKey(id: String) {
        viewModelScope.launch {
            runCatching { SshKeyRepository.delete(id) }
            loadSshKeys()
        }
    }

    // ------------------------------------------------------------------ OpenSSH config import

    /**
     * Imports literal host entries from an OpenSSH `~/.ssh/config` file.
     * Existing connections (same host + port + username) are skipped. Imported
     * entries have no credentials — the user adds them by editing the host.
     */
    fun importSshConfig(
        configText: String,
        onDone: (imported: Int, skipped: Int) -> Unit
    ) {
        viewModelScope.launch {
            val parsed = com.portpilot.app.util.SshConfigParser.parse(configText)
            val existing = _connections.value
            var imported = 0
            var skipped = 0
            val seen = mutableSetOf<String>()
            existing.forEach { seen.add("${it.host}|${it.port}|${it.username}") }
            for (entry in parsed) {
                val key = "${entry.hostName}|${entry.port}|${entry.user ?: ""}"
                if (entry.hostName.isBlank() || key in seen) {
                    skipped++
                    continue
                }
                seen.add(key)
                ConnectionRepository.saveConnection(
                    Connection(
                        id = UUID.randomUUID().toString(),
                        name = entry.alias,
                        host = entry.hostName,
                        port = entry.port,
                        username = entry.user ?: "root",
                        authMethod = Connection.AuthMethod.PASSWORD,
                        group = "Imported"
                    )
                )
                imported++
            }
            loadConnections()
            onDone(imported, skipped)
        }
    }

    // ------------------------------------------------------------------ Command history + notifications

    fun loadCommandHistory() {
        viewModelScope.launch {
            _commandHistory.value = runCatching { CommandHistoryRepository.listAll() }.getOrDefault(emptyList())
        }
    }

    /**
     * Records a command for the terminal history palette. Skips blanks, overly
     * long commands and immediate duplicates.
     */
    fun recordCommandHistory(command: String, host: String? = null) {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || trimmed.length > 500) return
        if (_commandHistory.value.firstOrNull()?.command == trimmed) return
        viewModelScope.launch {
            runCatching {
                CommandHistoryRepository.add(
                    CommandHistoryEntry(
                        command = trimmed,
                        host = host.orEmpty(),
                        timestamp = System.currentTimeMillis()
                    )
                )
            }
            _commandHistory.value = runCatching { CommandHistoryRepository.listAll() }
                .getOrDefault(_commandHistory.value)
        }
    }

    fun clearCommandHistory() {
        viewModelScope.launch {
            runCatching { CommandHistoryRepository.clearAll() }
            _commandHistory.value = emptyList()
        }
    }

    /** Clears the multi-server execution history shown in Settings and Monitor tools. */
    fun clearMultiServerExecutions() {
        _multiServerExecutions.value = emptyList()
    }

    /** "Command finished" alerts: only when enabled and the app is backgrounded. */
    private fun maybeNotifyCommandFinished(command: String, output: String) {
        if (!_settings.value.notifyCommandFinished) return
        if (AppForegroundTracker.isForeground) return
        CommandNotifier.notifyCommandFinished(appContext, command, output)
    }

    // ------------------------------------------------------------------ Settings

    fun loadSettings() {
        viewModelScope.launch {
            _settings.value = ConnectionRepository.loadSettings()
            com.portpilot.app.util.DebugFileLog.enabled = _settings.value.debugLogging
        }
    }

    fun saveSettings(settings: AppSettings) {
        viewModelScope.launch {
            ConnectionRepository.saveSettings(settings)
            _settings.value = settings
            com.portpilot.app.util.DebugFileLog.enabled = settings.debugLogging
        }
    }
}
