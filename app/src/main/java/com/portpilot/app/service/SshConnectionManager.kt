package com.portpilot.app.service

import android.content.Context
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ConnectionStatus
import com.portpilot.app.data.ServerStats
import com.portpilot.app.data.SftpFile
import com.portpilot.app.data.Tunnel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val holders = ConcurrentHashMap<String, SessionHolder>()

    inner class SessionHolder {
        var client: SSHClient? = null
        val activeTunnels = ConcurrentHashMap<String, TunnelHandle>()

        fun close() {
            activeTunnels.values.forEach { it.close() }
            activeTunnels.clear()
            runCatching { client?.disconnect() }
            runCatching { client?.close() }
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

    fun connect(connection: Connection, callback: (ConnectionStatus) -> Unit) {
        // Drop any previous session for this connection before reconnecting.
        holders.remove(connection.id)?.close()

        scope.launch {
            val client = SSHClient()
            try {
                client.addHostKeyVerifier(PromiscuousVerifier())
                client.connectTimeout = 15000
                client.connect(connection.host, connection.port)

                when (connection.authMethod) {
                    Connection.AuthMethod.PASSWORD -> {
                        client.authPassword(connection.username, connection.password ?: "")
                    }
                    Connection.AuthMethod.SSH_KEY -> {
                        val provider = loadKeyProvider(client, connection)
                        client.authPublickey(connection.username, provider)
                    }
                }

                val holder = SessionHolder()
                holder.client = client
                holders[connection.id] = holder
                runCatching { ConnectionRepository.setConnectionStatus(connection.id, true, "connected") }
                withContext(Dispatchers.Main) {
                    callback(ConnectionStatus(connection.id, true, "connected"))
                }
            } catch (e: Exception) {
                runCatching { client.disconnect() }
                runCatching { client.close() }
                runCatching { ConnectionRepository.setConnectionStatus(connection.id, false, "error") }
                withContext(Dispatchers.Main) {
                    callback(
                        ConnectionStatus(
                            connectionId = connection.id,
                            isConnected = false,
                            status = "error",
                            errorMessage = e.message ?: "Connection failed"
                        )
                    )
                }
            }
        }
    }

    fun disconnect(connectionId: String) {
        holders.remove(connectionId)?.close()
    }

    fun isConnected(connectionId: String): Boolean = holders.containsKey(connectionId)

    fun getConnectedConnectionIds(): List<String> = holders.keys.toList()

    private fun loadKeyProvider(client: SSHClient, connection: Connection): KeyProvider {
        val passphrase = connection.keyPassphrase
        val keyText = connection.privateKey?.takeIf { it.isNotBlank() }

        if (keyText != null) {
            val normalized = if (keyText.endsWith("\n")) keyText else "$keyText\n"
            val tmp = File.createTempFile("portpilot_key_", ".pem", context.cacheDir)
            tmp.writeText(normalized)
            tmp.deleteOnExit()
            return if (passphrase.isNullOrBlank()) {
                client.loadKeys(tmp.absolutePath)
            } else {
                client.loadKeys(tmp.absolutePath, passphrase)
            }
        }

        val path = connection.keyFilePath
        if (!path.isNullOrBlank()) {
            return if (passphrase.isNullOrBlank()) {
                client.loadKeys(path)
            } else {
                client.loadKeys(path, passphrase)
            }
        }

        throw IllegalStateException("No private key provided")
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
            val cmd = session.exec(command)
            // Wait for the remote command to finish (or time out) before draining output.
            cmd.join(timeoutSeconds, TimeUnit.SECONDS)
            val timedOut = cmd.isOpen
            if (timedOut) runCatching { cmd.close() }

            val out = cmd.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val err = cmd.errorStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }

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

    fun listFiles(connectionId: String, path: String, callback: (List<SftpFile>) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(emptyList())
            return
        }
        scope.launch {
            val files = runCatching {
                val client = holder.client ?: return@runCatching emptyList<SftpFile>()
                val sftp = client.newSFTPClient()
                try {
                    sftp.ls(path).map { info ->
                        val attrs = info.attributes
                        SftpFile(
                            name = info.name,
                            path = info.path,
                            isDirectory = info.isDirectory,
                            size = attrs.size,
                            permissions = attrs.permissions?.joinToString(" ") { it.name } ?: "",
                            modifiedAt = attrs.mtime * 1000L
                        )
                    }.sortedWith(
                        compareByDescending<SftpFile> { it.isDirectory }.thenBy { it.name.lowercase() }
                    )
                } finally {
                    runCatching { sftp.close() }
                }
            }.getOrNull() ?: emptyList()

            withContext(Dispatchers.Main) { callback(files) }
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
