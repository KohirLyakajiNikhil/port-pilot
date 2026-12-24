package com.zeropc.portpilot.ssh

import android.content.Context
import android.util.Log
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import com.zeropc.portpilot.data.AuthType
import com.zeropc.portpilot.data.HostStore
import com.zeropc.portpilot.data.SshHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class SessionState { CONNECTING, CONNECTED, FAILED, CLOSED }

data class SessionInfo(
    val id: String,
    val hostId: String,
    val hostName: String,
    val username: String,
    val host: String,
    val port: Int,
    val state: SessionState,
    val error: String = "",
)

data class SftpEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val isLink: Boolean,
    val size: Long,
    val modifiedMs: Long,
    val permissions: String,
)

fun joinRemote(dir: String, name: String): String {
    val base = dir.trimEnd('/')
    return if (base.isEmpty()) "/$name" else "$base/$name"
}

fun parentRemote(path: String): String {
    val p = path.trimEnd('/')
    val idx = p.lastIndexOf('/')
    return if (idx <= 0) "/" else p.substring(0, idx)
}

private class PasswordUserInfo(private val password: String) : UserInfo, UIKeyboardInteractive {
    override fun getPassphrase(): String? = null
    override fun getPassword(): String = password
    override fun promptPassword(message: String?): Boolean = true
    override fun promptPassphrase(message: String?): Boolean = true
    override fun promptYesNo(message: String?): Boolean = true
    override fun showMessage(message: String?) {}
    override fun promptKeyboardInteractive(
        destination: String?,
        name: String?,
        instruction: String?,
        prompt: Array<out String>?,
        echo: BooleanArray?,
    ): Array<String>? = Array(prompt?.size ?: 0) { password }
}

/**
 * One live SSH connection with a shell, lazy SFTP channel, exec helper for
 * monitoring and direct-tcpip channels for SOCKS5 forwarding.
 */
class SessionHandle(
    val id: String,
    val host: SshHost,
    private val appContext: Context,
    private val knownHosts: KnownHosts,
    private val mainScope: CoroutineScope,
    private val onChanged: (SessionHandle) -> Unit,
    private val onConnected: (SessionHandle) -> Unit,
    private val onInactive: (SessionHandle) -> Unit,
) {
    val state = MutableStateFlow(SessionState.CONNECTING)
    val error = MutableStateFlow("")

    private val bufferLock = Any()
    private val buffer = TerminalBuffer(80, 24)
    private val _frame = MutableStateFlow(buffer.snapshot())
    val frame: StateFlow<TerminalFrame> = _frame

    private val job = SupervisorJob()
    private val ioScope = CoroutineScope(job + Dispatchers.IO)
    private val sftpMutex = Mutex()
    private val frameScheduled = AtomicBoolean(false)
    private val metricsSampler = MetricsSampler()

    @Volatile
    private var jsch: JSch? = null

    @Volatile
    private var session: Session? = null

    @Volatile
    private var shell: ChannelShell? = null

    @Volatile
    private var shellInput: OutputStream? = null

    @Volatile
    private var sftp: ChannelSftp? = null

    @Volatile
    private var ptyCols = 80

    @Volatile
    private var ptyRows = 24

    fun info(): SessionInfo = SessionInfo(
        id = id,
        hostId = host.id,
        hostName = host.displayName,
        username = host.username,
        host = host.host,
        port = host.port,
        state = state.value,
        error = error.value,
    )

    fun connect() {
        ioScope.launch {
            try {
                state.value = SessionState.CONNECTING
                error.value = ""
                onChanged(this@SessionHandle)

                val j = JSch()
                j.hostKeyRepository = knownHosts
                val s = j.getSession(host.username, host.host, host.port)
                s.setConfig("StrictHostKeyChecking", "yes")
                s.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive")
                s.setServerAliveInterval(30_000)
                s.setServerAliveCountMax(3)
                if (host.authType == AuthType.KEY) {
                    val raw = host.privateKey.trim()
                    if (raw.isEmpty()) throw JSchException("No private key configured for this host")
                    val kp = KeyPair.load(j, raw.toByteArray(Charsets.UTF_8), null)
                    if (kp.isEncrypted) {
                        val pp = host.passphrase
                        if (pp.isEmpty() || !kp.decrypt(pp)) {
                            throw JSchException("Private key passphrase is missing or incorrect")
                        }
                    }
                    j.addIdentity("portpilot-$id", kp, null)
                    s.setUserInfo(PasswordUserInfo(host.passphrase))
                } else {
                    s.setPassword(host.password)
                    s.setUserInfo(PasswordUserInfo(host.password))
                }
                jsch = j
                s.connect(15_000)
                session = s

                val ch = s.openChannel("shell") as ChannelShell
                ch.setPtyType("xterm-256color")
                ch.setPtySize(ptyCols, ptyRows, 0, 0)
                try {
                    ch.setEnv("TERM", "xterm-256color")
                    ch.setEnv("COLORTERM", "truecolor")
                } catch (_: Exception) {
                }
                val out = ch.outputStream
                val inp = ch.inputStream
                ch.connect(10_000)
                shell = ch
                shellInput = out
                synchronized(bufferLock) {
                    buffer.onResponse = { text -> sendInputInternal(text) }
                }
                state.value = SessionState.CONNECTED
                onConnected(this@SessionHandle)
                onChanged(this@SessionHandle)
                readLoop(inp)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (state.value == SessionState.CONNECTING) {
                    error.value = friendlyConnectError(e)
                    state.value = SessionState.FAILED
                    onChanged(this@SessionHandle)
                    onInactive(this@SessionHandle)
                    cleanup()
                }
            }
        }
    }

    private suspend fun readLoop(input: InputStream) {
        val reader = InputStreamReader(input, Charsets.UTF_8)
        val buf = CharArray(4096)
        try {
            while (currentCoroutineContext().isActive) {
                val n = reader.read(buf)
                if (n < 0) break
                if (n == 0) continue
                synchronized(bufferLock) { buffer.feed(String(buf, 0, n)) }
                invalidateFrame()
                if (state.value != SessionState.CONNECTED) break
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("PortPilot", "SSH read loop ended: ${e.message}")
        }
        if (state.value == SessionState.CONNECTED) {
            error.value = "Connection closed by the remote host."
            state.value = SessionState.CLOSED
            onChanged(this@SessionHandle)
            onInactive(this@SessionHandle)
        }
    }

    fun close() {
        val wasActive = state.value == SessionState.CONNECTING || state.value == SessionState.CONNECTED
        if (state.value != SessionState.CLOSED) {
            state.value = SessionState.CLOSED
            error.value = ""
            onChanged(this@SessionHandle)
        }
        if (wasActive || shell != null || session != null) onInactive(this@SessionHandle)
        cleanup()
        job.cancel()
    }

    private fun cleanup() {
        try {
            sftp?.disconnect()
        } catch (_: Exception) {
        }
        sftp = null
        try {
            shell?.disconnect()
        } catch (_: Exception) {
        }
        shell = null
        shellInput = null
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
        session = null
    }

    private fun invalidateFrame() {
        if (frameScheduled.compareAndSet(false, true)) {
            mainScope.launch {
                frameScheduled.set(false)
                val snap = synchronized(bufferLock) { buffer.snapshot() }
                _frame.value = snap
            }
        }
    }

    fun sendInput(text: String) {
        if (state.value != SessionState.CONNECTED) return
        synchronized(bufferLock) {
            buffer.scrollToBottom()
            sendInputInternal(text)
        }
        invalidateFrame()
    }

    private fun sendInputInternal(text: String) {
        val out = shellInput ?: return
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        } catch (e: Exception) {
            Log.d("PortPilot", "write failed: ${e.message}")
        }
    }

    fun resize(cols: Int, rows: Int) {
        ptyCols = cols.coerceAtLeast(20)
        ptyRows = rows.coerceAtLeast(5)
        synchronized(bufferLock) { buffer.resize(ptyCols, ptyRows) }
        try {
            shell?.setPtySize(ptyCols, ptyRows, 0, 0)
        } catch (_: Exception) {
        }
        invalidateFrame()
    }

    fun scrollByLines(delta: Int) {
        synchronized(bufferLock) { buffer.scrollBy(delta) }
        invalidateFrame()
    }

    fun scrollToBottom() {
        synchronized(bufferLock) { buffer.scrollToBottom() }
        invalidateFrame()
    }

    fun terminalText(): String = synchronized(bufferLock) { buffer.allText() }

    // ------------------------------------------------------------------ SFTP

    private fun ensureSftp(): ChannelSftp {
        val existing = sftp
        if (existing != null && existing.isConnected) return existing
        val s = session ?: throw IllegalStateException("Not connected")
        if (!s.isConnected) throw IllegalStateException("Not connected")
        val ch = s.openChannel("sftp") as ChannelSftp
        ch.connect(10_000)
        sftp = ch
        return ch
    }

    private suspend fun <T> withSftp(block: (ChannelSftp) -> T): T {
        if (state.value != SessionState.CONNECTED) throw IllegalStateException("Not connected")
        return withContext(Dispatchers.IO) {
            sftpMutex.withLock {
                try {
                    block(ensureSftp())
                } catch (e: SftpException) {
                    throw Exception(friendlySftpError(e))
                } catch (e: JSchException) {
                    throw Exception(e.message ?: "SFTP connection failed")
                }
            }
        }
    }

    suspend fun sftpRealpath(path: String): String = withSftp { it.realpath(path) }

    suspend fun sftpList(path: String): List<SftpEntry> = withSftp { ch ->
        val abs = ch.realpath(path)
        val entries: List<ChannelSftp.LsEntry> = ch.ls(abs) ?: emptyList()
        val out = ArrayList<SftpEntry>(entries.size)
        for (e in entries) {
            val name = e.filename ?: continue
            if (name == "." || name == "..") continue
            val a = e.attrs ?: continue
            out.add(
                SftpEntry(
                    name = name,
                    path = joinRemote(abs, name),
                    isDir = a.isDir,
                    isLink = a.isLink,
                    size = a.size,
                    modifiedMs = a.mTime.toLong() * 1000L,
                    permissions = a.permissionsString ?: "",
                )
            )
        }
        out.sortedWith(compareByDescending<SftpEntry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    suspend fun sftpUpload(dir: String, name: String, input: InputStream) {
        withSftp { ch -> ch.put(input, joinRemote(dir, name)) }
    }

    suspend fun sftpDownload(remotePath: String, out: OutputStream) {
        withSftp { ch -> ch.get(remotePath, out) }
    }

    suspend fun sftpMkdir(path: String) {
        withSftp { ch -> ch.mkdir(path) }
    }

    suspend fun sftpDelete(path: String) {
        withSftp { ch -> ch.rm(path) }
    }

    suspend fun sftpRename(oldPath: String, newPath: String) {
        withSftp { ch -> ch.rename(oldPath, newPath) }
    }

    // ------------------------------------------------------- exec / tunnels

    fun sessionForForwarding(): Session {
        val s = session ?: throw IllegalStateException("Not connected")
        if (state.value != SessionState.CONNECTED || !s.isConnected) throw IllegalStateException("Not connected")
        return s
    }

    fun openDirectTcp(
        host: String,
        port: Int,
        input: InputStream,
        output: OutputStream,
    ): ChannelDirectTCPIP {
        val s = sessionForForwarding()
        val ch = s.openChannel("direct-tcpip") as ChannelDirectTCPIP
        ch.setHost(host)
        ch.setPort(port)
        ch.setOrgIPAddress("127.0.0.1")
        ch.setOrgPort(1080)
        ch.setInputStream(input)
        ch.setOutputStream(output)
        ch.connect(15_000)
        return ch
    }

    suspend fun execCapture(command: String, timeoutMs: Int = 9000): String = withContext(Dispatchers.IO) {
        val s = sessionForForwarding()
        val ch = s.openChannel("exec") as ChannelExec
        ch.setCommand(command)
        ch.setInputStream(null)
        ch.setErrStream(ByteArrayOutputStream())
        val input = ch.inputStream
        ch.connect(8_000)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            while (true) {
                var readAny = false
                try {
                    while (input.available() > 0) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) {
                            out.write(buf, 0, n)
                            readAny = true
                        }
                    }
                } catch (_: Exception) {
                }
                if (ch.isClosed && input.available() <= 0) break
                if (System.currentTimeMillis() > deadline) break
                if (!readAny) Thread.sleep(25)
            }
        } finally {
            try {
                ch.disconnect()
            } catch (_: Exception) {
            }
        }
        String(out.toByteArray(), Charsets.UTF_8)
    }

    suspend fun collectMetrics(): ServerMetrics = metricsSampler.collect(this)

    private fun friendlySftpError(e: SftpException): String = when (e.id) {
        2 -> "No such file or directory"
        3 -> "Permission denied"
        4 -> "SFTP operation failed"
        else -> e.message ?: "SFTP error"
    }

    private fun friendlyConnectError(e: Throwable): String {
        val raw = (e.message ?: e.javaClass.simpleName).trim()
        val low = raw.lowercase()
        return when {
            low.contains("auth fail") || low.contains("userauth") ->
                "Authentication failed. Check the username, password or key (and passphrase)."
            low.contains("hostkey") && low.contains("changed") ->
                "Server host key changed! Connection blocked. If you trust the new key, open Settings → Forget known hosts and reconnect."
            low.contains("timeout") || low.contains("timed out") ->
                "Connection timed out. Check the address, port, network and that the server is running."
            low.contains("connection refused") || low.contains("connect failed") ->
                "Connection refused or unreachable. Check the host, port and firewall."
            low.contains("unknownhost") || low.contains("name or service not known") ->
                "Host not found. Check the server address."
            low.contains("passphrase") || low.contains("private key") || low.contains("algorithm") -> raw
            else -> raw.ifBlank { "Connection failed" }
        }
    }
}

/**
 * Application-scoped owner of saved hosts and live sessions. Survives Activity
 * recreation so sessions stay connected while switching apps.
 */
class SshManager(
    private val appContext: Context,
    private val hostStore: HostStore,
    private val knownHosts: KnownHosts,
    private val tunnelManager: TunnelManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handles = LinkedHashMap<String, SessionHandle>()

    private val _hosts = MutableStateFlow(hostStore.load())
    val hosts: StateFlow<List<SshHost>> = _hosts

    private val _sessions = MutableStateFlow<List<SessionInfo>>(emptyList())
    val sessions: StateFlow<List<SessionInfo>> = _sessions

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId

    private val _activeSession = MutableStateFlow<SessionHandle?>(null)
    val activeSession: StateFlow<SessionHandle?> = _activeSession

    @Synchronized
    fun saveHost(host: SshHost): SshHost {
        val clean = host.copy(
            name = host.name.trim().ifBlank { "${host.username.trim()}@${host.host.trim()}" },
            host = host.host.trim(),
            username = host.username.trim(),
            port = host.port.coerceIn(1, 65535),
        )
        val current = _hosts.value.toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) current[idx] = clean else current.add(clean)
        _hosts.value = current
        hostStore.save(current)
        return clean
    }

    @Synchronized
    fun deleteHost(hostId: String) {
        val affected = handles.values.filter { it.host.id == hostId }.map { it.id }
        affected.forEach { closeSessionLocked(it) }
        val current = _hosts.value.filterNot { it.id == hostId }
        _hosts.value = current
        hostStore.save(current)
        tunnelManager.stopForHost(hostId)
    }

    fun hostById(id: String): SshHost? = _hosts.value.firstOrNull { it.id == id }

    @Synchronized
    fun connect(hostId: String) {
        val host = _hosts.value.firstOrNull { it.id == hostId } ?: return
        val existing = handles.values.firstOrNull {
            it.host.id == hostId && (it.state.value == SessionState.CONNECTED || it.state.value == SessionState.CONNECTING)
        }
        if (existing != null) {
            setActiveLocked(existing.id)
            return
        }
        // Drop stale failed/closed handles for this host before reconnecting.
        handles.values
            .filter { it.host.id == hostId && it.state.value != SessionState.CONNECTED && it.state.value != SessionState.CONNECTING }
            .map { it.id }
            .forEach { id ->
                val stale = handles.remove(id)
                stale?.close()
            }

        val handle = SessionHandle(
            id = UUID.randomUUID().toString(),
            host = host,
            appContext = appContext,
            knownHosts = knownHosts,
            mainScope = scope,
            onChanged = { handleChanged(it) },
            onConnected = { handleConnected(it) },
            onInactive = { handleInactive(it) },
        )
        handles[handle.id] = handle
        _activeSessionId.value = handle.id
        _activeSession.value = handle
        publish()
        SshSessionService.sync(appContext)
        handle.connect()
    }

    @Synchronized
    fun selectSession(id: String) {
        if (handles.containsKey(id)) setActiveLocked(id)
    }

    private fun setActiveLocked(id: String) {
        _activeSessionId.value = id
        _activeSession.value = handles[id]
    }

    @Synchronized
    fun closeSession(id: String) {
        closeSessionLocked(id)
    }

    private fun closeSessionLocked(id: String) {
        val h = handles.remove(id) ?: return
        h.close()
        if (_activeSessionId.value == id) {
            val next = handles.values.lastOrNull {
                it.state.value == SessionState.CONNECTED || it.state.value == SessionState.CONNECTING
            } ?: handles.values.lastOrNull()
            _activeSessionId.value = next?.id
            _activeSession.value = next
        }
        publish()
    }

    @Synchronized
    fun closeActiveSession() {
        val id = _activeSessionId.value ?: return
        closeSessionLocked(id)
    }

    @Synchronized
    fun reconnectActive() {
        val h = _activeSession.value ?: return
        val hostId = h.host.id
        closeSessionLocked(h.id)
        val current = _hosts.value.firstOrNull { it.id == hostId }
        if (current != null) {
            // connect() is synchronized and reentrant on the same thread.
            connect(hostId)
        }
    }

    @Synchronized
    fun disconnectAll() {
        val ids = handles.keys.toList()
        ids.forEach { id ->
            val h = handles.remove(id)
            h?.close()
        }
        _activeSessionId.value = null
        _activeSession.value = null
        publish()
    }

    @Synchronized
    private fun publish() {
        _sessions.value = handles.values.map { it.info() }
        SshSessionService.sync(appContext)
    }

    @Synchronized
    private fun handleChanged(handle: SessionHandle) {
        _sessions.value = handles.values.map { it.info() }
        SshSessionService.sync(appContext)
    }

    private fun handleConnected(handle: SessionHandle) {
        tunnelManager.autoStartForHost(handle.host.id, handle)
    }

    @Synchronized
    private fun handleInactive(handle: SessionHandle) {
        tunnelManager.stopForSession(handle.id)
        _sessions.value = handles.values.map { it.info() }
        SshSessionService.sync(appContext)
    }

    @Synchronized
    fun runningSessions(): List<SessionInfo> = handles.values
        .filter { it.state.value == SessionState.CONNECTED || it.state.value == SessionState.CONNECTING }
        .map { it.info() }
}
