package com.portpilot.app.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hierynomus.sshj.SSHClient
import com.hierynomus.sshj.connection.channel.Channel.Session
import com.hierynomus.sshj.connection.channel.DirectTcpipChannel
import com.hierynomus.sshj.transport.verification.PromiscuousVerifier
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import com.portpilot.app.data.ServerStats
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SshConnectionManager(private val context: Context) : CoroutineScope by CoroutineScope(Dispatchers.IO) {

    private val connections = mutableMapOf<String, SshSessionHolder>()

    fun connect(connection: Connection, callback: (ConnectionStatus) -> Unit) {
        launch {
            try {
                val holder = SshSessionHolder()
                holder.client = SSHClient()
                holder.client.addHostKeyVerifier(PromiscuousVerifier())

                holder.client.connect(connection.host, connection.port)

                when (connection.authMethod) {
                    Connection.AuthMethod.PASSWORD -> {
                        holder.client.authPassword(connection.username, connection.password ?: "")
                    }
                    Connection.AuthMethod.SSH_KEY -> {
                        val key = connection.privateKey ?: connection.keyFilePath?.let { readKeyFile(it) }
                            ?: throw Exception("No private key provided")
                        holder.client.authPublickey(connection.username, key, connection.keyPassphrase)
                    }
                }

                holder.session = holder.client.startSession()

                connections[connection.id] = holder

                withContext(Dispatchers.Main) {
                    callback(ConnectionStatus(connection.id, true, "connected"))
                }
                ConnectionRepository.setConnectionStatus(connection.id, true, "connected")

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    callback(ConnectionStatus(connection.id, false, "error", e.message ?: "Connection failed"))
                }
                ConnectionRepository.setConnectionStatus(connection.id, false, "error", e.message)
            }
        }
    }

    fun disconnect(connectionId: String) {
        val holder = connections.remove(connectionId)
        holder?.close()
        ConnectionRepository.setConnectionStatus(connectionId, false, "disconnected")
    }

    fun executeCommand(connectionId: String, command: String, callback: (String) -> Unit) {
        val holder = connections[connectionId] ?: return
        launch {
            try {
                val session = holder.session!!
                val output = ByteArrayOutputStream()
                val error = ByteArrayOutputStream()

                session.exec(command, output, error)
                session.join()

                val result = output.toString(StandardCharsets.UTF_8)
                val errResult = error.toString(StandardCharsets.UTF_8)
                val fullResult = if (errResult.isNotBlank()) result + "\n[ERROR]\n" + errResult else result

                withContext(Dispatchers.Main) {
                    callback(fullResult)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    callback("Error: ${e.message ?: "Command failed"}")
                }
            }
        }
    }

    fun openShell(connectionId: String, callback: (Session, SSHClient) -> Unit) {
        val holder = connections[connectionId] ?: return
        try {
            val session = holder.client.startSession()
            session.allocatePTY("xterm", 80, 24, 800, 600, emptyMap())
            session.startShell()
            holder.session = session
            callback(session, holder.client)
        } catch (e: Exception) {
            // Shell open failed
        }
    }

    fun sendToShell(connectionId: String, data: String) {
        val holder = connections[connectionId] ?: return
        try {
            holder.session!!.write(data.toByteArray(StandardCharsets.UTF_8))
            holder.session!!.flush()
        } catch (e: Exception) {
            // Ignore write errors
        }
    }

    fun closeShell(connectionId: String) {
        val holder = connections[connectionId] ?: return
        try {
            holder.session?.close()
        } catch (e: Exception) {
            // Ignore
        }
    }

    fun getServerStats(connectionId: String, callback: (ServerStats?) -> Unit) {
        val holder = connections[connectionId] ?: return
        launch {
            try {
                val session = holder.session!!
                val stats = collectServerStats(session)
                withContext(Dispatchers.Main) { callback(stats) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(null) }
            }
        }
    }

    private fun collectServerStats(session: Session): ServerStats {
        val getCmd = { cmd: String ->
            val out = ByteArrayOutputStream()
            val err = ByteArrayOutputStream()
            session.exec(cmd, out, err)
            session.join()
            out.toString(StandardCharsets.UTF_8).trim()
        }

        val hostname = getCmd("hostname").ifBlank { "unknown" }
        val kernel = getCmd("uname -r").ifBlank { "unknown" }
        val uptimeStr = getCmd("cat /proc/uptime | awk '{print int($1)}'")
        val uptimeSeconds = uptimeStr.toLongOrNull() ?: 0

        // CPU usage from /proc/stat
        val cpuStat1 = getCmd("head -1 /proc/stat")
        val cpuUsage = calculateCpuUsage(cpuStat1)

        // RAM from /proc/meminfo
        val memInfo = getCmd("cat /proc/meminfo")
        val memTotal = extractMemValue(memInfo, "MemTotal")
        val memAvailable = extractMemValue(memInfo, "MemAvailable")
        val memUsed = memTotal - memAvailable
        val ramPercent = if (memTotal > 0) (memUsed.toDouble() / memTotal) * 100 else 0.0

        // Disk
        val diskInfo = getCmd("df / | tail -1 | awk '{print $2, $3, $5}'")
        val diskParts = diskInfo.split(" ").filter { it.isNotBlank() }
        val diskTotal = diskParts.getOrNull(0)?.toLongOrNull() ?: 0
        val diskUsed = diskParts.getOrNull(1)?.toLongOrNull() ?: 0
        val diskPercent = if (diskTotal > 0) (diskUsed.toDouble() / diskTotal) * 100 else 0.0

        // Load average
        val loadStr = getCmd("cat /proc/loadavg")
        val loadParts = loadStr.split(" ").filter { it.isNotBlank() }
        val loadAvg = loadParts.take(3).mapNotNull { it.toDoubleOrNull() }

        // Process count
        val procCount = getCmd("ps -e | wc -l").toIntOrNull() ?: 0

        return ServerStats(
            hostname = hostname,
            kernel = kernel,
            uptimeSeconds = uptimeSeconds,
            cpuPercent = cpuUsage,
            ramTotalMB = memTotal / 1024,
            ramUsedMB = memUsed / 1024,
            ramPercent = ramPercent,
            diskTotalMB = diskTotal / 1024,
            diskUsedMB = diskUsed / 1024,
            diskPercent = diskPercent,
            loadAverage = loadAvg,
            processCount = procCount
        )
    }

    private var lastCpuTimes: List<Long>? = null

    private fun calculateCpuUsage(cpuStat: String): Double {
        val parts = cpuStat.split(" ").filter { it.isNotBlank() }
        if (parts.size < 8) return 0.0

        // user, nice, system, idle, iowait, irq, softirq, steal
        val times = parts.take(8).mapNotNull { it.toLongOrNull() }
        if (times.size < 8) return 0.0

        val total = times.sum()
        val idle = times[3] + times[4] // idle + iowait

        lastCpuTimes?.let { prev ->
            val totalDelta = total - prev[0]
            val idleDelta = idle - prev[1]
            return if (totalDelta > 0) ((totalDelta - idleDelta).toDouble() / totalDelta) * 100 else 0.0
        }

        lastCpuTimes = listOf(total, idle)
        return 0.0
    }

    private fun extractMemValue(memInfo: String, key: String): Long {
        val line = memInfo.lines().firstOrNull { it.startsWith("$key:") } ?: return 0
        return line.split(":")[1].trim().removeSuffix(" kB").toLongOrNull() ?: 0
    }

    private fun readKeyFile(path: String): String {
        val file = java.io.File(path)
        return file.readText()
    }

    fun isConnected(connectionId: String): Boolean {
        return connections[connectionId] != null
    }

    fun getConnectedConnectionIds(): List<String> {
        return connections.keys.toList()
    }

    inner class SshSessionHolder {
        var client: SSHClient? = null
        var session: Session? = null

        fun close() {
            try { session?.close() } catch (_: Exception) {}
            try { client?.disconnect() } catch (_: Exception) {}
            try { client?.close() } catch (_: Exception) {}
        }
    }
}
