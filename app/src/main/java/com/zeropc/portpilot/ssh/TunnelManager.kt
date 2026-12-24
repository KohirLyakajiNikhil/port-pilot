package com.zeropc.portpilot.ssh

import android.content.Context
import android.util.Log
import com.zeropc.portpilot.data.TunnelRule
import com.zeropc.portpilot.data.TunnelStore
import com.zeropc.portpilot.data.TunnelType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class TunnelStatus(
    val running: Boolean = false,
    val message: String = "",
    val connections: Int = 0,
    val isError: Boolean = false,
)

/**
 * Runs local (-L), remote (-R) and dynamic SOCKS5 (-D) forwards on top of a
 * connected SessionHandle. Local and remote forwards use JSch's built-in
 * forwarding; SOCKS5 is implemented directly with direct-tcpip channels.
 */
class TunnelManager(context: Context) {
    private val store = TunnelStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val active = HashMap<String, ActiveTunnel>()
    private val pending = HashSet<String>()

    private val _rules = MutableStateFlow(store.load())
    val rules: StateFlow<List<TunnelRule>> = _rules

    private val _statuses = MutableStateFlow<Map<String, TunnelStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, TunnelStatus>> = _statuses

    private class ActiveTunnel(
        val rule: TunnelRule,
        val sessionId: String,
        val stopAction: () -> Unit,
    )

    fun saveRule(ruleIn: TunnelRule): TunnelRule {
        val rule = ruleIn.copy(
            bindHost = ruleIn.bindHost.trim().ifBlank { "127.0.0.1" },
            bindPort = ruleIn.bindPort.coerceIn(1, 65535),
            targetHost = ruleIn.targetHost.trim().ifBlank { "127.0.0.1" },
            targetPort = ruleIn.targetPort.coerceIn(1, 65535),
            id = ruleIn.id.ifBlank { UUID.randomUUID().toString() },
        )
        val current = _rules.value.toMutableList()
        val idx = current.indexOfFirst { it.id == rule.id }
        if (idx >= 0) current[idx] = rule else current.add(rule)
        _rules.value = current
        store.save(current)
        return rule
    }

    fun deleteRule(id: String) {
        stop(id)
        val current = _rules.value.filterNot { it.id == id }
        _rules.value = current
        store.save(current)
        _statuses.value = _statuses.value - id
    }

    fun stopForHost(hostId: String) {
        val ids = _rules.value.filter { it.hostId == hostId }.map { it.id }
        ids.forEach { stop(it) }
    }

    fun deleteRulesForHost(hostId: String) {
        stopForHost(hostId)
        val current = _rules.value.filterNot { it.hostId == hostId }
        _rules.value = current
        store.save(current)
    }

    fun autoStartForHost(hostId: String, handle: SessionHandle) {
        val rules = _rules.value.filter { it.hostId == hostId && it.autoStart }
        rules.forEach { start(it, handle) }
    }

    fun start(rule: TunnelRule, handle: SessionHandle) {
        if (handle.state.value != SessionState.CONNECTED) return
        if (rule.hostId != handle.host.id) {
            setStatus(rule.id, TunnelStatus(false, "Connect ${handle.host.displayName} first", 0, true))
            return
        }
        synchronized(lock) {
            if (active.containsKey(rule.id) || pending.contains(rule.id)) return
            pending.add(rule.id)
        }
        setStatus(rule.id, TunnelStatus(true, "Starting…"))
        scope.launch {
            try {
                val runtime: ActiveTunnel = when (rule.type) {
                    TunnelType.LOCAL -> startLocal(rule, handle)
                    TunnelType.REMOTE -> startRemote(rule, handle)
                    TunnelType.DYNAMIC -> startDynamic(rule, handle)
                }
                synchronized(lock) {
                    active[rule.id] = runtime
                    pending.remove(rule.id)
                }
                setStatus(rule.id, TunnelStatus(true, runtimeMessage(rule, handle)))
            } catch (e: Exception) {
                synchronized(lock) { pending.remove(rule.id) }
                setStatus(rule.id, TunnelStatus(false, friendlyTunnelError(e), 0, true))
            }
        }
    }

    private fun startLocal(rule: TunnelRule, handle: SessionHandle): ActiveTunnel {
        val session = handle.sessionForForwarding()
        val bind = rule.bindHost.ifBlank { "127.0.0.1" }
        val targetHost = rule.targetHost.ifBlank { "127.0.0.1" }
        val bound = session.setPortForwardingL(bind, rule.bindPort, targetHost, rule.targetPort)
        return ActiveTunnel(rule, handle.id) {
            try {
                session.delPortForwardingL(bind, bound)
            } catch (e: Exception) {
                Log.d("PortPilot", "delPortForwardingL: ${e.message}")
            }
        }
    }

    private fun startRemote(rule: TunnelRule, handle: SessionHandle): ActiveTunnel {
        val session = handle.sessionForForwarding()
        val bind = rule.bindHost.ifBlank { "127.0.0.1" }
        val targetHost = rule.targetHost.ifBlank { "127.0.0.1" }
        session.setPortForwardingR(bind, rule.bindPort, targetHost, rule.targetPort)
        return ActiveTunnel(rule, handle.id) {
            try {
                session.delPortForwardingR(bind, rule.bindPort)
            } catch (e: Exception) {
                Log.d("PortPilot", "delPortForwardingR: ${e.message}")
            }
        }
    }

    private fun startDynamic(rule: TunnelRule, handle: SessionHandle): ActiveTunnel {
        val bind = rule.bindHost.ifBlank { "127.0.0.1" }
        val server = Socks5Server(bind, rule.bindPort, handle) { count ->
            val current = _statuses.value[rule.id]
            if (current != null && current.running) {
                setStatus(
                    rule.id,
                    current.copy(connections = count),
                )
            }
        }
        server.start()
        return ActiveTunnel(rule, handle.id) { server.stop() }
    }

    private fun runtimeMessage(rule: TunnelRule, handle: SessionHandle): String = when (rule.type) {
        TunnelType.LOCAL -> {
            val bind = rule.bindHost.ifBlank { "127.0.0.1" }
            "Listening on $bind:${rule.bindPort} → ${rule.targetHost}:${rule.targetPort}"
        }
        TunnelType.REMOTE -> "Server ${rule.bindHost}:${rule.bindPort} → ${rule.targetHost}:${rule.targetPort}"
        TunnelType.DYNAMIC -> {
            val bind = rule.bindHost.ifBlank { "127.0.0.1" }
            "SOCKS5 proxy on $bind:${rule.bindPort}"
        }
    }

    fun stop(ruleId: String) {
        val runtime: ActiveTunnel?
        synchronized(lock) {
            pending.remove(ruleId)
            runtime = active.remove(ruleId)
        }
        try {
            runtime?.stopAction?.invoke()
        } catch (e: Exception) {
            Log.d("PortPilot", "stop tunnel failed: ${e.message}")
        }
        _statuses.value = _statuses.value - ruleId
    }

    fun stopForSession(sessionId: String) {
        val toStop: List<ActiveTunnel>
        synchronized(lock) {
            toStop = active.values.filter { it.sessionId == sessionId }
            toStop.forEach { active.remove(it.rule.id) }
        }
        toStop.forEach { runtime ->
            try {
                runtime.stopAction()
            } catch (_: Exception) {
            }
            // Hide statuses for rules that were running on this session.
            val st = _statuses.value[runtime.rule.id]
            if (st != null && !st.isError) {
                _statuses.value = _statuses.value - runtime.rule.id
            }
        }
    }

    fun stopAll() {
        val all = synchronized(lock) {
            val copy = active.values.toList()
            active.clear()
            pending.clear()
            copy
        }
        all.forEach {
            try {
                it.stopAction()
            } catch (_: Exception) {
            }
        }
        _statuses.value = emptyMap()
    }

    private fun setStatus(id: String, status: TunnelStatus) {
        _statuses.value = _statuses.value + (id to status)
    }

    private fun friendlyTunnelError(e: Exception): String {
        val raw = (e.message ?: e.javaClass.simpleName).trim()
        val low = raw.lowercase()
        return when {
            low.contains("address already in use") || low.contains("bind failed") ->
                "Port is already in use: $raw"
            low.contains("forwarding") && low.contains("fail") ->
                "Server refused the forward: $raw"
            low.contains("session is down") || low.contains("not connected") ->
                "SSH session is not connected"
            low.contains("permission") -> "Permission denied: $raw"
            else -> raw.ifBlank { "Tunnel failed" }
        }
    }
}

/** Buffers remote bytes until the SOCKS5 success reply has been written. */
private class GateOutputStream(private val delegate: OutputStream) : OutputStream() {
    private val pending = ByteArrayOutputStream()
    private var released = false

    @Synchronized
    override fun write(b: Int) {
        if (released) delegate.write(b) else pending.write(b)
    }

    @Synchronized
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (released) {
            delegate.write(b, off, len)
            delegate.flush()
        } else {
            pending.write(b, off, len)
        }
    }

    @Synchronized
    override fun flush() {
        if (released) delegate.flush()
    }

    @Synchronized
    fun release() {
        released = true
        if (pending.size() > 0) {
            delegate.write(pending.toByteArray())
            pending.reset()
        }
        delegate.flush()
    }
}

/**
 * Minimal no-auth SOCKS5 CONNECT proxy (RFC 1928) whose outbound connections
 * travel through SSH direct-tcpip channels.
 */
class Socks5Server(
    private val bindHost: String,
    private val bindPort: Int,
    private val handle: SessionHandle,
    private val onConnections: (Int) -> Unit,
) {
    @Volatile
    private var running = false
    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val clients = Collections.synchronizedSet(HashSet<Socket>())
    private val connectionCount = AtomicInteger(0)

    @Volatile
    var boundPort: Int = bindPort
        private set

    fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(InetAddress.getByName(bindHost), bindPort))
        server = ss
        boundPort = ss.localPort
        running = true
        acceptThread = Thread({ acceptLoop(ss) }, "portpilot-socks5").also {
            it.isDaemon = true
            it.start()
        }
    }

    fun stop() {
        running = false
        try {
            server?.close()
        } catch (_: Exception) {
        }
        server = null
        val copy = synchronized(clients) { clients.toList() }
        copy.forEach { s ->
            try {
                s.close()
            } catch (_: Exception) {
            }
        }
        clients.clear()
        acceptThread?.interrupt()
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running && !ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (e: Exception) {
                break
            }
            clients.add(client)
            Thread({ handleClient(client) }, "portpilot-socks5-client").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 20_000
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(socket.getOutputStream())

            val ver = input.readUnsignedByte()
            if (ver != 5) return
            val nMethods = input.readUnsignedByte()
            repeat(nMethods) { input.readUnsignedByte() }
            output.write(byteArrayOf(5, 0))
            output.flush()

            val ver2 = input.readUnsignedByte()
            val cmd = input.readUnsignedByte()
            input.readUnsignedByte() // reserved
            if (ver2 != 5 || cmd != 1) {
                writeReply(output, 7)
                return
            }

            val atyp = input.readUnsignedByte()
            val targetHost: String = when (atyp) {
                1 -> {
                    val b = ByteArray(4)
                    input.readFully(b)
                    b.joinToString(".") { (it.toInt() and 0xFF).toString() }
                }
                3 -> {
                    val len = input.readUnsignedByte()
                    val b = ByteArray(len)
                    input.readFully(b)
                    String(b, Charsets.UTF_8)
                }
                4 -> {
                    val b = ByteArray(16)
                    input.readFully(b)
                    InetAddress.getByAddress(b).hostAddress ?: ""
                }
                else -> {
                    writeReply(output, 8)
                    return
                }
            }
            if (targetHost.isBlank()) {
                writeReply(output, 8)
                return
            }
            val targetPort = input.readUnsignedShort()
            if (targetPort !in 1..65535) {
                writeReply(output, 2)
                return
            }

            val gate = GateOutputStream(socket.getOutputStream())
            val channel = try {
                handle.openDirectTcp(targetHost, targetPort, input, gate)
            } catch (e: Exception) {
                writeReply(output, 4)
                return
            }
            socket.soTimeout = 0
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            gate.release()
            onConnections(connectionCount.incrementAndGet())

            while (running && channel.isConnected) {
                Thread.sleep(200)
            }
            try {
                channel.disconnect()
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        } finally {
            clients.remove(socket)
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun writeReply(output: DataOutputStream, code: Int) {
        output.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        output.flush()
    }
}
