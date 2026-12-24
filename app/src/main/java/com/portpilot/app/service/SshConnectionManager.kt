package com.portpilot.app.service

import android.content.Context
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ConnectionStatus
import com.portpilot.app.data.HostKeyRepository
import com.portpilot.app.data.PendingHostKey
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.SftpFile
import com.portpilot.app.data.Tunnel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext

/**
 * Owns all live SSH sessions. A single instance is shared between the foreground
 * service and the UI so connections survive configuration changes and backgrounding.
 */
class SshConnectionManager private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var instance: SshConnectionManager? = null

        fun getInstance(context: Context): SshConnectionManager =
            instance ?: synchronized(this) {
                instance ?: SshConnectionManager(context.applicationContext).also { instance = it }
            }

        private const val MAX_COMMAND_OUTPUT_CHARS = 256 * 1024
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val holders = ConcurrentHashMap<String, SessionHolder>()
    private val connectJobs = ConcurrentHashMap<String, Job>()
    private val connectingClients = ConcurrentHashMap<String, SSHClient>()
    private val stateLock = Any()

    inner class SessionHolder {
        var client: SSHClient? = null
        val activeTunnels = ConcurrentHashMap<String, TunnelHandle>()

        fun close() {
            activeTunnels.values.forEach { it.close() }
            activeTunnels.clear()
            client?.let(::closeClient)
            client = null
        }
    }

    class TunnelHandle(
        private val forwarder: LocalPortForwarder,
        private val serverSocket: ServerSocket
    ) {
        fun close() {
            runCatching { forwarder.close() }
            runCatching { serverSocket.close() }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /**
     * Starts a connection attempt. Any previous attempt/session for the same
     * connection id is cancelled first, so disconnecting during a slow connect
     * cannot later resurrect a stale session.
     */
    fun connect(connection: Connection, callback: (ConnectionStatus) -> Unit) {
        synchronized(stateLock) {
            connectJobs.remove(connection.id)?.cancel()
            connectingClients.remove(connection.id)?.let(::closeClient)
            holders.remove(connection.id)?.close()
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val status = performConnect(connection)
                withContext(Dispatchers.Main) { callback(status) }
            } catch (_: CancellationException) {
                // Replaced by a newer attempt or explicitly disconnected. No stale callback.
            }
        }
        connectJobs[connection.id] = job
        job.invokeOnCompletion { connectJobs.remove(connection.id, job) }
        job.start()
    }

    private suspend fun performConnect(connection: Connection): ConnectionStatus {
        coroutineContext.ensureActive()

        when (val crypto = SshCrypto.ensureReady()) {
            is SshCrypto.Status.Unavailable -> {
                return failedStatus(connection, "SSH cryptography unavailable: ${crypto.reason}")
            }
            is SshCrypto.Status.Ready -> Unit
        }

        val knownKey = runCatching { HostKeyRepository.find(connection.host, connection.port) }.getOrNull()
        val verifier = SshHostKeyVerifier(connection.id, knownKey)
        val client = SSHClient()

        synchronized(stateLock) {
            if (coroutineContext[Job]?.isActive != true) throw CancellationException("Connection cancelled")
            connectingClients[connection.id] = client
        }

        var keepOpen = false
        try {
            client.addHostKeyVerifier(verifier)
            client.connectTimeout = connection.connectTimeoutSeconds.coerceIn(5, 120) * 1000
            runCatching {
                client.connection.keepAlive.keepAliveInterval = connection.keepAliveSeconds.coerceIn(0, 600)
            }

            client.connect(connection.host, connection.port)
            coroutineContext.ensureActive()

            when (connection.authMethod) {
                Connection.AuthMethod.PASSWORD -> {
                    client.authPassword(connection.username, connection.password ?: "")
                }
                Connection.AuthMethod.SSH_KEY -> {
                    val provider = loadKeyProvider(client, connection)
                    client.authPublickey(connection.username, provider)
                }
            }
            coroutineContext.ensureActive()

            val holder = SessionHolder()
            holder.client = client
            val stored = synchronized(stateLock) {
                if (coroutineContext[Job]?.isActive == true && connectingClients[connection.id] === client) {
                    holders[connection.id] = holder
                    connectingClients.remove(connection.id)
                    keepOpen = true
                    true
                } else {
                    false
                }
            }
            if (!stored) throw CancellationException("Connection cancelled")

            runCatching { ConnectionRepository.setConnectionStatus(connection.id, true) }
            return ConnectionStatus(connection.id, true, "connected")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rejectedHostKey = verifier.rejection
            if (rejectedHostKey != null) {
                ConnectionRepository.setConnectionStatus(connection.id, false)
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "host_key_unverified",
                    errorMessage = hostKeyMessage(rejectedHostKey),
                    pendingHostKey = rejectedHostKey
                )
            }

            ConnectionRepository.setConnectionStatus(connection.id, false)
            return failedStatus(connection, e.message?.takeIf { it.isNotBlank() } ?: "Connection failed")
        } finally {
            connectingClients.remove(connection.id, client)
            if (!keepOpen) closeClient(client)
        }
    }

    /**
     * Dry-run connection test: attempts to connect and authenticate, then
     * immediately disconnects without saving any session or mutating state.
     * Used for "Test Connection" before saving.
     */
    suspend fun testConnection(connection: Connection): ConnectionStatus {
        when (val crypto = SshCrypto.ensureReady()) {
            is SshCrypto.Status.Unavailable -> {
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "error",
                    errorMessage = "SSH cryptography unavailable: ${crypto.reason}"
                )
            }
            is SshCrypto.Status.Ready -> Unit
        }

        val knownKey = runCatching { HostKeyRepository.find(connection.host, connection.port) }.getOrNull()
        val verifier = SshHostKeyVerifier(connection.id, knownKey)
        val client = SSHClient()

        coroutineContext.ensureActive()

        try {
            client.addHostKeyVerifier(verifier)
            client.connectTimeout = connection.connectTimeoutSeconds.coerceIn(5, 120) * 1000
            runCatching {
                client.connection.keepAlive.keepAliveInterval = connection.keepAliveSeconds.coerceIn(0, 600)
            }

            client.connect(connection.host, connection.port)
            coroutineContext.ensureActive()

            when (connection.authMethod) {
                Connection.AuthMethod.PASSWORD -> {
                    client.authPassword(connection.username, connection.password ?: "")
                }
                Connection.AuthMethod.SSH_KEY -> {
                    val provider = loadKeyProvider(client, connection)
                    client.authPublickey(connection.username, provider)
                }
            }
            coroutineContext.ensureActive()

            val rejectedHostKey = verifier.rejection
            if (rejectedHostKey != null) {
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "host_key_unverified",
                    errorMessage = hostKeyMessage(rejectedHostKey),
                    pendingHostKey = rejectedHostKey
                )
            }

            return ConnectionStatus(connection.id, true, "connected")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ConnectionStatus(
                connectionId = connection.id,
                isConnected = false,
                status = "error",
                errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "Connection failed"
            )
        } finally {
            runCatching { client.disconnect() }
            runCatching { client.close() }
        }
    }

    private suspend fun failedStatus(connection: Connection, message: String): ConnectionStatus {
        ConnectionRepository.setConnectionStatus(connection.id, false)
        return ConnectionStatus(connection.id, false, "error", message)
    }

    private fun hostKeyMessage(pending: PendingHostKey): String =
        if (pending.isChanged) {
            "Server host key has changed for ${pending.host}:${pending.port}"
        } else {
            "Server host key for ${pending.host}:${pending.port} is not trusted yet"
        }

    fun disconnect(connectionId: String) {
        synchronized(stateLock) {
            connectJobs.remove(connectionId)?.cancel()
            connectingClients.remove(connectionId)?.let(::closeClient)
            holders.remove(connectionId)?.close()
        }
    }

    fun isConnected(connectionId: String): Boolean = holders.containsKey(connectionId)

    fun getConnectedConnectionIds(): List<String> = holders.keys.toList()

    private fun closeClient(client: SSHClient) {
        runCatching { client.disconnect() }
        runCatching { client.close() }
    }

    private fun loadKeyProvider(client: SSHClient, connection: Connection): KeyProvider {
        val passwordFinder = connection.keyPassphrase
            ?.takeIf { it.isNotEmpty() }
            ?.let { PasswordUtils.createOneOff(it.toCharArray()) }

        // Load pasted key material directly from memory. No temporary private-key
        // file is written to cache or external storage anymore.
        val keyText = connection.privateKey?.takeIf { it.isNotBlank() }
        if (keyText != null) {
            val normalized = if (keyText.endsWith("\n")) keyText else "$keyText\n"
            return client.loadKeys(normalized, null, passwordFinder)
        }

        val path = connection.keyFilePath?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("No private key provided")
        return client.loadKeys(path, passwordFinder)
    }

    // ------------------------------------------------------------------ commands

    fun executeCommand(connectionId: String, command: String, callback: (String) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback("Not connected")
            return
        }
        scope.launch {
            val result = runCatching { runCommand(holder, command) }
                .getOrElse { "Error: ${it.message ?: "Command failed"}" }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    private fun runCommand(holder: SessionHolder, command: String, timeoutSeconds: Long = 20): String {
        val client = holder.client ?: throw IllegalStateException("No client")
        val session = client.startSession()
        try {
            // Set TERM so commands like `clear`, `tput`, `less` work correctly.
            val termCommand = "export TERM=xterm-256color; $command"
            val cmd = session.exec(termCommand)

            // Drain stdout and stderr concurrently while the command runs. Waiting
            // before reading can deadlock when a chatty command fills a pipe buffer.
            val stdout = AtomicReference("")
            val stderr = AtomicReference("")
            val outReader = thread(isDaemon = true, name = "portpilot-stdout") {
                stdout.set(readLimited(cmd.inputStream))
            }
            val errReader = thread(isDaemon = true, name = "portpilot-stderr") {
                stderr.set(readLimited(cmd.errorStream))
            }

            cmd.join(timeoutSeconds, TimeUnit.SECONDS)
            val timedOut = cmd.isOpen
            if (timedOut) runCatching { cmd.close() }

            runCatching { outReader.join(2000) }
            runCatching { errReader.join(2000) }
            val out = stdout.get()
            val err = stderr.get()

            if (timedOut) {
                val partial = listOf(out, err).filter { it.isNotBlank() }.joinToString("\n").trim()
                val notice = "[command timed out after ${timeoutSeconds}s]"
                return if (partial.isEmpty()) notice else "$partial\n$notice"
            }

            return when {
                out.isBlank() && err.isNotBlank() -> err.trim()
                err.isNotBlank() -> out.trimEnd() + "\n" + err.trim()
                else -> out.trimEnd()
            }
        } finally {
            runCatching { session.close() }
        }
    }

    private fun readLimited(stream: InputStream): String {
        val builder = StringBuilder()
        var truncated = false
        try {
            stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    val remaining = MAX_COMMAND_OUTPUT_CHARS - builder.length
                    if (remaining > 0) {
                        val take = minOf(read, remaining)
                        builder.append(buffer, 0, take)
                        if (take < read) truncated = true
                    } else {
                        truncated = true
                    }
                }
            }
        } catch (_: Exception) {
            // Stream closed on timeout/cancellation; keep whatever was captured.
        }
        if (truncated) builder.append("\n[output truncated]")
        return builder.toString()
    }

    // ------------------------------------------------------------------ server stats

    fun getServerStats(connectionId: String, callback: (ServerStats?) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(null)
            return
        }
        scope.launch {
            val stats = runCatching { collectServerStats(holder) }.getOrNull()
            withContext(Dispatchers.Main) { callback(stats) }
        }
    }

    private fun collectServerStats(holder: SessionHolder): ServerStats {
        val hostname = runCommand(holder, "hostname 2>/dev/null || echo unknown").trim().ifBlank { "unknown" }
        val kernel = runCommand(holder, "uname -r 2>/dev/null || echo unknown").trim().ifBlank { "unknown" }
        val uptimeSeconds = runCommand(holder, "cut -d. -f1 /proc/uptime 2>/dev/null || echo 0")
            .trim()
            .toLongOrNull() ?: 0L

        // CPU usage: sample /proc/stat twice.
        val cpu1 = parseCpuTimes(runCommand(holder, "head -1 /proc/stat"))
        Thread.sleep(200)
        val cpu2 = parseCpuTimes(runCommand(holder, "head -1 /proc/stat"))
        val cpuPercent = computeCpuPercent(cpu1, cpu2)

        // Memory (values are in kB).
        val memInfo = runCommand(holder, "cat /proc/meminfo 2>/dev/null || true")
        val memTotalKB = extractMemValue(memInfo, "MemTotal")
        val memAvailableKB = extractMemValue(memInfo, "MemAvailable").let {
            if (it > 0) it else extractMemValue(memInfo, "MemFree")
        }
        val memUsedKB = (memTotalKB - memAvailableKB).coerceAtLeast(0)
        val ramPercent = if (memTotalKB > 0) memUsedKB.toDouble() / memTotalKB * 100.0 else 0.0

        // Disk usage of the root filesystem (1K blocks).
        val diskLine = runCommand(holder, "df -kP / 2>/dev/null | tail -1").trim()
        val diskParts = diskLine.split(Regex("\\s+"))
        val diskTotalKB = diskParts.getOrNull(1)?.toLongOrNull() ?: 0L
        val diskUsedKB = diskParts.getOrNull(2)?.toLongOrNull() ?: 0L
        val diskPercent = if (diskTotalKB > 0) diskUsedKB.toDouble() / diskTotalKB * 100.0 else 0.0

        // Load average.
        val loadStr = runCommand(holder, "cat /proc/loadavg 2>/dev/null || true").trim()
        val loadAvg = loadStr.split(Regex("\\s+")).take(3).mapNotNull { it.toDoubleOrNull() }

        // Process count (minus header line, clamped to zero).
        val procCount = (runCommand(holder, "ps -e 2>/dev/null | wc -l").trim().toIntOrNull() ?: 1)
            .minus(1)
            .coerceAtLeast(0)

        return ServerStats(
            hostname = hostname,
            kernel = kernel,
            uptimeSeconds = uptimeSeconds,
            cpuPercent = cpuPercent,
            ramTotalMB = memTotalKB / 1024,
            ramUsedMB = memUsedKB / 1024,
            ramPercent = ramPercent,
            diskTotalMB = diskTotalKB / 1024,
            diskUsedMB = diskUsedKB / 1024,
            diskPercent = diskPercent,
            loadAverage = loadAvg,
            processCount = procCount
        )
    }

    private fun parseCpuTimes(statLine: String): List<Long>? {
        val parts = statLine.trim().split(Regex("\\s+"))
        if (parts.size < 8) return null
        return parts.subList(1, 8).mapNotNull { it.toLongOrNull() }.takeIf { it.size == 7 }
    }

    private fun computeCpuPercent(a: List<Long>?, b: List<Long>?): Double {
        if (a == null || b == null) return 0.0
        val totalA = a.sum()
        val totalB = b.sum()
        val idleA = a[3] + a[4]
        val idleB = b[3] + b[4]
        val totalDelta = totalB - totalA
        val idleDelta = idleB - idleA
        return if (totalDelta > 0) {
            ((totalDelta - idleDelta).toDouble() / totalDelta * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }
    }

    private fun extractMemValue(memInfo: String, key: String): Long {
        val line = memInfo.lineSequence().firstOrNull { it.startsWith("$key:") } ?: return 0L
        return line.substringAfter(":").trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: 0L
    }

    // ------------------------------------------------------------------ SFTP

    fun listFiles(connectionId: String, path: String, callback: (Result<List<SftpFile>>) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        scope.launch {
            val result = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                val sftp = client.newSFTPClient()
                try {
                    sftp.ls(path)
                        .asSequence()
                        .filter { it.name != "." && it.name != ".." }
                        .map { info ->
                            val attrs = info.attributes
                            SftpFile(
                                name = info.name,
                                path = info.path,
                                isDirectory = info.isDirectory,
                                size = attrs.size,
                                permissions = attrs.permissions?.joinToString(" ") { it.name } ?: "",
                                modifiedAt = attrs.mtime * 1000L
                            )
                        }
                        .sortedWith(
                            compareByDescending<SftpFile> { it.isDirectory }.thenBy { it.name.lowercase() }
                        )
                        .toList()
                } finally {
                    runCatching { sftp.close() }
                }
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    // ------------------------------------------------------------------ port forwarding

    fun addTunnel(connectionId: String, tunnel: Tunnel, callback: (Boolean) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(false)
            return
        }
        scope.launch {
            val ok = runCatching {
                val client = holder.client ?: return@runCatching false
                val serverSocket = ServerSocket(tunnel.localPort, 0, InetAddress.getByName("127.0.0.1"))
                val params = Parameters("127.0.0.1", tunnel.localPort, tunnel.remoteHost, tunnel.remotePort)
                val forwarder = client.newLocalPortForwarder(params, serverSocket)
                // listen() blocks while accepting connections, so run it on its own daemon thread.
                thread(name = "portpilot-tunnel-${tunnel.localPort}", isDaemon = true) {
                    runCatching { forwarder.listen() }
                }
                holder.activeTunnels[tunnel.id] = TunnelHandle(forwarder, serverSocket)
                true
            }.getOrDefault(false)

            withContext(Dispatchers.Main) { callback(ok) }
        }
    }

    fun removeTunnel(connectionId: String, tunnelId: String) {
        holders[connectionId]?.activeTunnels?.remove(tunnelId)?.close()
    }
}
