package com.zeropc.portpilot

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zeropc.portpilot.data.SshHost
import com.zeropc.portpilot.data.ThemeMode
import com.zeropc.portpilot.data.TunnelRule
import com.zeropc.portpilot.ssh.SessionHandle
import com.zeropc.portpilot.ssh.SessionState
import com.zeropc.portpilot.ssh.SftpEntry
import com.zeropc.portpilot.ssh.joinRemote
import com.zeropc.portpilot.ssh.parentRemote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class SftpUiState(
    val path: String = "",
    val entries: List<SftpEntry> = emptyList(),
    val loading: Boolean = false,
    val busy: String = "",
    val error: String? = null,
    val notice: String? = null,
    val loaded: Boolean = false,
)

class PortPilotViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as PortPilotApp).container

    val hosts: StateFlow<List<SshHost>> = container.sshManager.hosts
    val sessions = container.sshManager.sessions
    val activeSession: StateFlow<SessionHandle?> = container.sshManager.activeSession
    val activeSessionId: StateFlow<String?> = container.sshManager.activeSessionId
    val tunnelRules: StateFlow<List<TunnelRule>> = container.tunnelManager.rules
    val tunnelStatuses = container.tunnelManager.statuses

    private val _themeMode = MutableStateFlow(container.prefs.themeMode)
    val themeMode: StateFlow<ThemeMode> = _themeMode

    private val _terminalFontSp = MutableStateFlow(container.prefs.terminalFontSp)
    val terminalFontSp: StateFlow<Float> = _terminalFontSp

    private val _keepScreenOn = MutableStateFlow(container.prefs.keepScreenOn)
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn

    private val _knownHostCount = MutableStateFlow(container.knownHosts.count())
    val knownHostCount: StateFlow<Int> = _knownHostCount

    private val _sftp = MutableStateFlow(SftpUiState())
    val sftp: StateFlow<SftpUiState> = _sftp

    init {
        viewModelScope.launch {
            container.sshManager.activeSession.collect {
                _sftp.value = SftpUiState()
            }
        }
    }

    // --------------------------------------------------------------- hosts

    fun saveHost(host: SshHost): String = container.sshManager.saveHost(host).id

    fun deleteHost(hostId: String) {
        container.sshManager.deleteHost(hostId)
        container.tunnelManager.deleteRulesForHost(hostId)
    }

    fun connect(hostId: String) = container.sshManager.connect(hostId)

    fun selectSession(id: String) = container.sshManager.selectSession(id)

    fun closeSession(id: String) = container.sshManager.closeSession(id)

    fun closeActiveSession() = container.sshManager.closeActiveSession()

    fun reconnectActive() = container.sshManager.reconnectActive()

    fun disconnectAll() {
        container.tunnelManager.stopAll()
        container.sshManager.disconnectAll()
    }

    fun sessionForHost(hostId: String, sessions: List<com.zeropc.portpilot.ssh.SessionInfo>): com.zeropc.portpilot.ssh.SessionInfo? =
        sessions.firstOrNull { it.hostId == hostId && (it.state == SessionState.CONNECTED || it.state == SessionState.CONNECTING) }
            ?: sessions.firstOrNull { it.hostId == hostId }

    // ------------------------------------------------------------ settings

    fun setTheme(mode: ThemeMode) {
        _themeMode.value = mode
        container.prefs.themeMode = mode
    }

    fun setTerminalFont(sp: Float) {
        val v = sp.coerceIn(10f, 20f)
        _terminalFontSp.value = v
        container.prefs.terminalFontSp = v
    }

    fun setKeepScreenOn(on: Boolean) {
        _keepScreenOn.value = on
        container.prefs.keepScreenOn = on
    }

    fun forgetKnownHosts() {
        container.knownHosts.forgetAll()
        _knownHostCount.value = 0
    }

    fun refreshKnownHostCount() {
        _knownHostCount.value = container.knownHosts.count()
    }

    // ------------------------------------------------------------- tunnels

    fun saveTunnelRule(rule: TunnelRule) {
        container.tunnelManager.saveRule(rule)
    }

    fun deleteTunnelRule(id: String) {
        container.tunnelManager.deleteRule(id)
    }

    fun startTunnel(rule: TunnelRule) {
        val handle = container.sshManager.activeSession.value ?: return
        container.tunnelManager.start(rule, handle)
    }

    fun stopTunnel(id: String) = container.tunnelManager.stop(id)

    // ---------------------------------------------------------------- SFTP

    private fun connectedHandle(): SessionHandle? {
        val h = container.sshManager.activeSession.value ?: return null
        return if (h.state.value == SessionState.CONNECTED) h else null
    }

    fun sftpOpen(path: String? = null) {
        val target = path ?: _sftp.value.path.ifBlank { "." }
        loadSftp(target, keepNotice = false)
    }

    fun sftpRefresh() {
        loadSftp(_sftp.value.path.ifBlank { "." }, keepNotice = true)
    }

    fun sftpHome() {
        loadSftp(".", keepNotice = false)
    }

    fun sftpUp() {
        val path = _sftp.value.path
        if (path.isBlank() || path == "/") return
        loadSftp(parentRemote(path), keepNotice = false)
    }

    private fun loadSftp(target: String, keepNotice: Boolean) {
        val handle = connectedHandle()
        if (handle == null) {
            _sftp.update {
                it.copy(
                    loading = false,
                    error = "Connect to a host first.",
                    entries = emptyList(),
                    loaded = false,
                )
            }
            return
        }
        _sftp.update {
            it.copy(
                loading = true,
                error = null,
                notice = if (keepNotice) it.notice else null,
            )
        }
        viewModelScope.launch {
            try {
                val abs = handle.sftpRealpath(target)
                val list = handle.sftpList(abs)
                if (container.sshManager.activeSession.value?.id == handle.id) {
                    _sftp.update {
                        it.copy(
                            path = abs,
                            entries = list,
                            loading = false,
                            loaded = true,
                            error = null,
                        )
                    }
                }
            } catch (e: Exception) {
                if (container.sshManager.activeSession.value?.id == handle.id) {
                    _sftp.update {
                        it.copy(
                            loading = false,
                            error = e.message ?: "Could not list directory",
                        )
                    }
                }
            }
        }
    }

    private fun displayName(uri: Uri): String {
        var name = "upload.bin"
        try {
            val resolver = getApplication<Application>().contentResolver
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val value = c.getString(idx)
                        if (!value.isNullOrBlank()) name = value
                    }
                }
            }
        } catch (_: Exception) {
        }
        return name.substringAfterLast('/').ifBlank { "upload.bin" }
    }

    private fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun sftpUpload(uri: Uri) {
        val handle = connectedHandle()
        if (handle == null) {
            _sftp.update { it.copy(error = "Connect to a host first.") }
            return
        }
        if (_sftp.value.busy.isNotBlank()) return
        val dir = _sftp.value.path.ifBlank { "." }
        val name = displayName(uri)
        _sftp.update { it.copy(busy = "Uploading $name…", error = null, notice = null) }
        viewModelScope.launch {
            try {
                val resolver = getApplication<Application>().contentResolver
                val stream = resolver.openInputStream(uri)
                    ?: throw IllegalStateException("Could not open the selected file")
                stream.use { input -> handle.sftpUpload(dir, name, input) }
                _sftp.update { it.copy(busy = "", notice = "Uploaded $name to $dir") }
                loadSftp(dir, keepNotice = true)
            } catch (e: Exception) {
                _sftp.update { it.copy(busy = "", error = e.message ?: "Upload failed") }
            }
        }
    }

    fun sftpDownload(entry: SftpEntry) {
        val handle = connectedHandle()
        if (handle == null) {
            _sftp.update { it.copy(error = "Connect to a host first.") }
            return
        }
        if (entry.isDir || _sftp.value.busy.isNotBlank()) return
        _sftp.update { it.copy(busy = "Downloading ${entry.name}…", error = null, notice = null) }
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val savedLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = app.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, entry.name)
                        put(MediaStore.Downloads.MIME_TYPE, mimeOf(entry.name))
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PortPilot")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Could not create a download file")
                    try {
                        val out = resolver.openOutputStream(uri)
                            ?: throw IllegalStateException("Could not open the download file")
                        out.use { stream -> handle.sftpDownload(entry.path, stream) }
                        val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                        resolver.update(uri, done, null, null)
                    } catch (e: Exception) {
                        try {
                            resolver.delete(uri, null, null)
                        } catch (_: Exception) {
                        }
                        throw e
                    }
                    "Downloads/PortPilot/${entry.name}"
                } else {
                    val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "PortPilot")
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, entry.name)
                    file.outputStream().use { stream -> handle.sftpDownload(entry.path, stream) }
                    file.absolutePath
                }
                _sftp.update { it.copy(busy = "", notice = "Saved to $savedLabel") }
            } catch (e: Exception) {
                _sftp.update { it.copy(busy = "", error = e.message ?: "Download failed") }
            }
        }
    }

    fun sftpMkdir(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains('/')) {
            _sftp.update { it.copy(error = "Folder name cannot be empty or contain /") }
            return
        }
        val dir = _sftp.value.path.ifBlank { "." }
        val target = joinRemote(dir, clean)
        runSftpOp("Creating folder…", "Created $clean") { handle -> handle.sftpMkdir(target) }
    }

    fun sftpDelete(entry: SftpEntry) {
        runSftpOp("Deleting ${entry.name}…", "Deleted ${entry.name}") { handle -> handle.sftpDelete(entry.path) }
    }

    fun sftpRename(entry: SftpEntry, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.contains('/')) {
            _sftp.update { it.copy(error = "Name cannot be empty or contain /") }
            return
        }
        if (clean == entry.name) return
        val target = joinRemote(parentRemote(entry.path), clean)
        runSftpOp("Renaming ${entry.name}…", "Renamed to $clean") { handle -> handle.sftpRename(entry.path, target) }
    }

    private fun runSftpOp(desc: String, notice: String, block: suspend (SessionHandle) -> Unit) {
        val handle = connectedHandle()
        if (handle == null) {
            _sftp.update { it.copy(error = "Connect to a host first.") }
            return
        }
        if (_sftp.value.busy.isNotBlank()) return
        _sftp.update { it.copy(busy = desc, error = null, notice = null) }
        viewModelScope.launch {
            try {
                block(handle)
                _sftp.update { it.copy(busy = "", notice = notice) }
                loadSftp(_sftp.value.path.ifBlank { "." }, keepNotice = true)
            } catch (e: Exception) {
                _sftp.update { it.copy(busy = "", error = e.message ?: "SFTP operation failed") }
            }
        }
    }
}
