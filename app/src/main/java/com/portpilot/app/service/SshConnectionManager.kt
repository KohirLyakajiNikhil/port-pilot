package com.portpilot.app.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.portpilot.app.data.AppSettings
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
import com.portpilot.app.data.Tunnel
import com.portpilot.app.util.PortPilotLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.Channel
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.connection.channel.direct.SessionChannel
import net.schmizz.sshj.connection.channel.forwarded.ConnectListener
import net.schmizz.sshj.connection.channel.forwarded.RemotePortForwarder
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileWriter
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.EnumSet
import java.io.PrintWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext

/**
 * Owns all live SSH sessions. A single instance is shared between the foreground
 * service and the UI so connections survive configuration changes and backgrounding.
 *
 * Supports:
 * - Direct and jump-host (bastion) connections via sshj ProxyJump-like behavior
 * - Local, remote, and dynamic SOCKS port forwarding
 * - Automatic reconnection with exponential backoff
 * - Compression
 * - Cancellable connection attempts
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

        /** Guards for recursive SFTP transfers (folder upload/download). */
        private const val MAX_TRANSFER_DEPTH = 20
        private const val MAX_TRANSFER_FILES = 5000
    }

    /**
     * Appends a debug message through [DebugFileLog] so connection failures
     * land in the same Documents/portpilot-debug.log as the rest of the app
     * (including MediaStore fallback and the debug-logging toggle).
     */
    private fun debugLog(message: String) {
        runCatching { com.portpilot.app.util.DebugFileLog.log(message) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val holders = ConcurrentHashMap<String, SessionHolder>()
    private val connectJobs = ConcurrentHashMap<String, Job>()
    private val connectingClients = ConcurrentHashMap<String, SSHClient>()
    private val stateLock = Any()

    inner class SessionHolder {
        var client: SSHClient? = null
        // When connecting through a bastion (jump host), the jump SSH client
        // must stay open for the lifetime of the target session.
        var jumpClient: SSHClient? = null
        var termType: String = "xterm-256color"
        val activeTunnels = ConcurrentHashMap<String, TunnelHandle>()
        var reconnectJob: Job? = null

        fun close() {
            reconnectJob?.cancel()
            reconnectJob = null
            activeTunnels.values.forEach { it.close() }
            activeTunnels.clear()
            client?.let(::closeClient)
            client = null
            jumpClient?.let(::closeClient)
            jumpClient = null
        }
    }

    class TunnelHandle(
        private val forwarder: LocalPortForwarder?,
        private val serverSocket: ServerSocket?,
        val type: Tunnel.TunnelType,
        private val remoteForwarder: RemotePortForwarder? = null,
        private val remoteForward: RemotePortForwarder.Forward? = null,
        private val socksServerSocket: ServerSocket? = null
    ) {
        fun close() {
            runCatching { forwarder?.close() }
            runCatching { serverSocket?.close() }
            runCatching { socksServerSocket?.close() }
            runCatching { remoteForwarder?.cancel(remoteForward) }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /**
     * Starts a connection attempt. Any previous attempt/session for the same
     * connection id is cancelled first.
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
            }
        }
        connectJobs[connection.id] = job
        job.invokeOnCompletion { connectJobs.remove(connection.id, job) }
        job.start()
    }

    /**
     * SOCKS5 proxy support: sshj dials through a java.net.Proxy-backed socket
     * factory. Proxy credentials are provided via a thread-local
     * Authenticator (java.net.Proxy has no per-socket credential API).
     */
    private val proxyCredentials = ThreadLocal<Pair<String, String>?>()
    @Volatile private var authenticatorInstalled = false

    private fun ensureProxyAuthenticator() {
        if (authenticatorInstalled) return
        synchronized(this) {
            if (authenticatorInstalled) return
            java.net.Authenticator.setDefault(object : java.net.Authenticator() {
                override fun getPasswordAuthentication(): java.net.PasswordAuthentication? {
                    val creds = proxyCredentials.get() ?: return null
                    return java.net.PasswordAuthentication(creds.first, creds.second.toCharArray())
                }
            })
            authenticatorInstalled = true
        }
    }

    private fun proxyConfigured(connection: Connection): Boolean =
        !connection.proxyHost.isNullOrBlank() && connection.proxyPort in 1..65535

    private fun applySocksProxy(connection: Connection, client: SSHClient) {
        if (!proxyConfigured(connection)) return
        ensureProxyAuthenticator()
        val address = java.net.InetSocketAddress(connection.proxyHost, connection.proxyPort)
        val proxy = java.net.Proxy(java.net.Proxy.Type.SOCKS, address)
        client.setSocketFactory(object : javax.net.SocketFactory() {
            override fun createSocket(): java.net.Socket = java.net.Socket(proxy)
            override fun createSocket(host: String?, port: Int): java.net.Socket =
                java.net.Socket(proxy).apply { connect(java.net.InetSocketAddress(host, port)) }
            override fun createSocket(host: String?, port: Int, localHost: java.net.InetAddress?, localPort: Int): java.net.Socket =
                createSocket(host, port)
            override fun createSocket(host: java.net.InetAddress?, port: Int): java.net.Socket =
                java.net.Socket(proxy).apply { connect(java.net.InetSocketAddress(host, port)) }
            override fun createSocket(host: java.net.InetAddress?, port: Int, localHost: java.net.InetAddress?, localPort: Int): java.net.Socket =
                createSocket(host, port)
        })
        val user = connection.proxyUsername?.takeIf { it.isNotBlank() }
        val pass = connection.proxyPassword
        if (user != null) {
            proxyCredentials.set(user to (pass ?: ""))
        }
    }

    /** Tunnel through a bastion: jump client + direct-tcpip channel to the target. */
    private class JumpTunnel(val client: SSHClient, val direct: net.schmizz.sshj.connection.channel.direct.DirectConnection)

    private class JumpOutcome(val tunnel: JumpTunnel?, val pending: PendingHostKey?, val blocked: Boolean)

    private suspend fun connectJump(connection: Connection, settings: AppSettings, hostKeyMode: String): JumpOutcome {
        val jumpHost = connection.jumpHost?.takeIf { it.isNotBlank() } ?: return JumpOutcome(null, null, false)
        val jumpPort = connection.jumpPort
        val jumpUser = connection.jumpUsername?.takeIf { it.isNotBlank() } ?: connection.username
        val jumpKnownKey = runCatching { HostKeyRepository.find(jumpHost, jumpPort) }.getOrNull()
        val jumpVerifier = SshHostKeyVerifier(connection.id, jumpKnownKey, hostKeyMode)
        val jumpClient = SSHClient()
        try {
            jumpClient.addHostKeyVerifier(jumpVerifier)
            jumpClient.connectTimeout = connection.connectTimeoutSeconds.coerceIn(5, 120) * 1000
            applyKeepAlive(jumpClient, connection.keepAliveSeconds)
            // The proxy (if any) applies to the outermost hop.
            applySocksProxy(connection, jumpClient)
            debugLog("jump connect host=$jumpHost:$jumpPort user=$jumpUser target=${connection.host}:${connection.port}")
            jumpClient.connect(jumpHost, jumpPort)

            jumpVerifier.policyBlocked?.let { blocked ->
                runCatching { jumpClient.disconnect() }
                return JumpOutcome(null, blocked, true)
            }
            jumpVerifier.rejection?.let { rejected ->
                runCatching { jumpClient.disconnect() }
                return JumpOutcome(null, rejected, false)
            }

            when (connection.jumpAuthMethod) {
                Connection.AuthMethod.PASSWORD -> {
                    jumpClient.authPassword(jumpUser, connection.jumpPassword ?: "")
                }
                Connection.AuthMethod.SSH_KEY -> {
                    val jumpCreds = connection.copy(
                        privateKey = connection.jumpPrivateKey,
                        keyPassphrase = connection.jumpKeyPassphrase,
                        keyFilePath = null
                    )
                    val provider = loadKeyProvider(jumpClient, jumpCreds)
                    jumpClient.authPublickey(jumpUser, provider)
                }
            }

            val direct = jumpClient.newDirectConnection(connection.host, connection.port)
            return JumpOutcome(JumpTunnel(jumpClient, direct), null, false)
        } catch (e: CancellationException) {
            runCatching { jumpClient.disconnect() }
            throw e
        } catch (e: Exception) {
            runCatching { jumpClient.disconnect() }
            debugLog("jump connect FAILED host=$jumpHost:$jumpPort error=${describeError(e)}")
            throw IllegalStateException(
                "Jump host $jumpHost:$jumpPort failed: ${describeError(e)}", e
            )
        }
    }

    private suspend fun performConnect(connection: Connection): ConnectionStatus {
        coroutineContext.ensureActive()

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

        val settings = runCatching { ConnectionRepository.loadSettings() }.getOrDefault(AppSettings())
        val knownKey = runCatching { HostKeyRepository.find(connection.host, connection.port) }.getOrNull()
        val verifier = SshHostKeyVerifier(connection.id, knownKey, settings.hostKeyChecking)
        val client = SSHClient()

        synchronized(stateLock) {
            if (coroutineContext[Job]?.isActive != true) throw CancellationException("Connection cancelled")
            connectingClients[connection.id] = client
        }

        var keepOpen = false
        var jumpTunnel: JumpTunnel? = null
        try {
            client.addHostKeyVerifier(verifier)
            client.connectTimeout = connection.connectTimeoutSeconds.coerceIn(5, 120) * 1000
            applyKeepAlive(client, connection.keepAliveSeconds)

            // Bastion first: the target client dials through the jump channel.
            if (!connection.jumpHost.isNullOrBlank()) {
                val outcome = connectJump(connection, settings, settings.hostKeyChecking)
                if (outcome.blocked && outcome.pending != null) {
                    ConnectionRepository.setConnectionStatus(connection.id, false)
                    return ConnectionStatus(
                        connectionId = connection.id,
                        isConnected = false,
                        status = "error",
                        errorMessage = "Host key for ${outcome.pending.host}:${outcome.pending.port} is not trusted. " +
                            "Host key checking is set to \"${HostKeyMode.REJECT}\" in Settings."
                    )
                }
                if (outcome.pending != null) {
                    ConnectionRepository.setConnectionStatus(connection.id, false)
                    return ConnectionStatus(
                        connectionId = connection.id,
                        isConnected = false,
                        status = "host_key_unverified",
                        errorMessage = hostKeyMessage(outcome.pending),
                        pendingHostKey = outcome.pending
                    )
                }
                jumpTunnel = outcome.tunnel
            }

            if (jumpTunnel != null) {
                client.connectVia(jumpTunnel.direct)
            } else {
                applySocksProxy(connection, client)
                client.connect(connection.host, connection.port)
            }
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
            holder.jumpClient = jumpTunnel?.client
            holder.termType = settings.defaultTerminalType.ifBlank { "xterm-256color" }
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

            verifier.autoAccepted?.let { accepted ->
                runCatching {
                    HostKeyRepository.save(
                        HostKeyRecord(
                            host = accepted.host,
                            port = accepted.port,
                            keyType = accepted.keyType,
                            fingerprint = accepted.fingerprint
                        )
                    )
                }
            }

            ConnectionRepository.setConnectionStatus(connection.id, true)
            debugLog("connect OK host=${connection.host}:${connection.port} user=${connection.username} id=${connection.id}")
            return ConnectionStatus(connection.id, true, "connected")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugLog(
                "connect FAILED host=${connection.host}:${connection.port} user=${connection.username} " +
                    "auth=${connection.authMethod} error=${describeError(e)}"
            )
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
            val blockedHostKey = verifier.policyBlocked
            if (blockedHostKey != null) {
                ConnectionRepository.setConnectionStatus(connection.id, false)
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "error",
                    errorMessage = "Host key for ${blockedHostKey.host}:${blockedHostKey.port} is not trusted. " +
                        "Host key checking is set to \"${HostKeyMode.REJECT}\" in Settings."
                )
            }

            ConnectionRepository.setConnectionStatus(connection.id, false)
            return failedStatus(connection, e.message?.takeIf { it.isNotBlank() } ?: "Connection failed")
        } finally {
            connectingClients.remove(connection.id, client)
            if (!keepOpen) {
                closeClient(client)
                jumpTunnel?.client?.let(::closeClient)
            }
            proxyCredentials.remove()
        }
    }

    /**
     * Dry-run connection test: attempts to connect and authenticate, then
     * immediately disconnects without saving any session or mutating state.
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

        val settings = runCatching { ConnectionRepository.loadSettings() }.getOrDefault(AppSettings())
        val knownKey = runCatching { HostKeyRepository.find(connection.host, connection.port) }.getOrNull()
        // A test must not persist trust, but it also should not report failure
        // just because the host key is not trusted yet: in Ask mode accept an
        // unknown key transiently and tell the user it will be verified on the
        // first real Connect. A *changed* known key still stays unverified.
        val testHostKeyMode = if (settings.hostKeyChecking == HostKeyMode.ASK && knownKey == null) {
            HostKeyMode.ACCEPT
        } else {
            settings.hostKeyChecking
        }
        val verifier = SshHostKeyVerifier(connection.id, knownKey, testHostKeyMode)
        val client = SSHClient()
        var jumpTunnel: JumpTunnel? = null
        debugLog(
            "testConnection start host=${connection.host}:${connection.port} user=${connection.username} " +
                "auth=${connection.authMethod} hostKeyChecking=${settings.hostKeyChecking} " +
                "knownHostKey=${knownKey != null} keyFile=${connection.keyFilePath != null} " +
                "jumpHost=${connection.jumpHost ?: "none"} proxy=${if (proxyConfigured(connection)) "socks5" else "none"}"
        )

        coroutineContext.ensureActive()

        try {
            client.addHostKeyVerifier(verifier)
            client.connectTimeout = connection.connectTimeoutSeconds.coerceIn(5, 120) * 1000
            applyKeepAlive(client, connection.keepAliveSeconds)

            if (!connection.jumpHost.isNullOrBlank()) {
                val outcome = connectJump(connection, settings, testHostKeyMode)
                if (outcome.blocked && outcome.pending != null) {
                    return ConnectionStatus(
                        connectionId = connection.id,
                        isConnected = false,
                        status = "error",
                        errorMessage = "Host key for ${outcome.pending.host}:${outcome.pending.port} is not trusted. " +
                            "Host key checking is set to \"${HostKeyMode.REJECT}\" in Settings."
                    )
                }
                if (outcome.pending != null) {
                    return ConnectionStatus(
                        connectionId = connection.id,
                        isConnected = false,
                        status = "host_key_unverified",
                        errorMessage = hostKeyMessage(outcome.pending),
                        pendingHostKey = outcome.pending
                    )
                }
                jumpTunnel = outcome.tunnel
            }

            if (jumpTunnel != null) {
                client.connectVia(jumpTunnel.direct)
            } else {
                applySocksProxy(connection, client)
                client.connect(connection.host, connection.port)
            }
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
                debugLog("testConnection host key unverified host=${connection.host}:${connection.port}")
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "host_key_unverified",
                    errorMessage = hostKeyMessage(rejectedHostKey),
                    pendingHostKey = rejectedHostKey
                )
            }
            val blockedHostKey = verifier.policyBlocked
            if (blockedHostKey != null) {
                debugLog("testConnection host key blocked by policy host=${connection.host}:${connection.port}")
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "error",
                    errorMessage = "Host key for ${blockedHostKey.host}:${blockedHostKey.port} is not trusted. " +
                        "Host key checking is set to \"${HostKeyMode.REJECT}\" in Settings."
                )
            }

            val newHostKey = verifier.autoAccepted
            val newJumpKey = jumpTunnel != null && settings.hostKeyChecking == HostKeyMode.ASK
            val note = if ((newHostKey != null || newJumpKey) && settings.hostKeyChecking == HostKeyMode.ASK) {
                "Host key not trusted yet — you'll be asked to verify it on first Connect."
            } else null
            debugLog(
                "testConnection OK host=${connection.host}:${connection.port} user=${connection.username}" +
                    (if (newHostKey != null) " newHostKey=${newHostKey.fingerprint}" else "")
            )
            return ConnectionStatus(connection.id, true, "connected", errorMessage = note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rejectedHostKey = verifier.rejection
            if (rejectedHostKey != null) {
                debugLog(
                    "testConnection host key unverified host=${connection.host}:${connection.port} " +
                        "changed=${rejectedHostKey.isChanged} error=${describeError(e)}"
                )
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "host_key_unverified",
                    errorMessage = hostKeyMessage(rejectedHostKey),
                    pendingHostKey = rejectedHostKey
                )
            }
            val blockedHostKey = verifier.policyBlocked
            if (blockedHostKey != null) {
                debugLog("testConnection host key blocked by policy host=${connection.host}:${connection.port}")
                return ConnectionStatus(
                    connectionId = connection.id,
                    isConnected = false,
                    status = "error",
                    errorMessage = "Host key for ${blockedHostKey.host}:${blockedHostKey.port} is not trusted. " +
                        "Host key checking is set to \"${HostKeyMode.REJECT}\" in Settings."
                )
            }
            val message = e.message?.takeIf { it.isNotBlank() } ?: "Connection failed"
            debugLog(
                "testConnection FAILED host=${connection.host}:${connection.port} user=${connection.username} " +
                    "auth=${connection.authMethod} error=${describeError(e)}"
            )
            return ConnectionStatus(
                connectionId = connection.id,
                isConnected = false,
                status = "error",
                errorMessage = message
            )
        } finally {
            runCatching { client.disconnect() }
            runCatching { client.close() }
            jumpTunnel?.client?.let { jump ->
                runCatching { jump.disconnect() }
                runCatching { jump.close() }
            }
            proxyCredentials.remove()
        }
    }

    private suspend fun failedStatus(connection: Connection, message: String): ConnectionStatus {
        ConnectionRepository.setConnectionStatus(connection.id, false)
        return ConnectionStatus(connection.id, false, "error", message)
    }

    private fun applyKeepAlive(client: SSHClient, keepAliveSeconds: Int) {
        runCatching {
            if (keepAliveSeconds > 0) {
                client.connection.keepAlive.setKeepAliveInterval(keepAliveSeconds)
            }
        }
    }

    private fun hostKeyMessage(pending: PendingHostKey): String =
        if (pending.isChanged) {
            "Server host key has changed for ${pending.host}:${pending.port}"
        } else {
            "Server host key for ${pending.host}:${pending.port} is not trusted yet"
        }

    fun disconnect(connectionId: String) {
        closeShell(connectionId)
        synchronized(stateLock) {
            connectJobs.remove(connectionId)?.cancel()
            connectingClients.remove(connectionId)?.let(::closeClient)
            holders.remove(connectionId)?.close()
        }
    }

    fun isConnected(connectionId: String): Boolean = isConnectionAlive(connectionId)

    /** True when the SSH transport is still connected and authenticated. */
    fun isConnectionAlive(connectionId: String): Boolean {
        val client = holders[connectionId]?.client ?: return false
        return runCatching { client.isConnected && client.isAuthenticated }.getOrDefault(false)
    }

    /**
     * Suspend reconnect used by the auto-reconnect watcher. Replaces any stale
     * holder/client before attempting a fresh connection.
     */
    suspend fun connectNow(connection: Connection): ConnectionStatus = withContext(Dispatchers.IO) {
        synchronized(stateLock) {
            connectJobs.remove(connection.id)?.cancel()
            connectingClients.remove(connection.id)?.let(::closeClient)
            holders.remove(connection.id)?.close()
        }
        performConnect(connection)
    }

    fun getConnectedConnectionIds(): List<String> = holders.keys.toList()

    private fun closeClient(client: SSHClient) {
        runCatching { client.disconnect() }
        runCatching { client.close() }
    }

    private fun loadKeyProvider(client: SSHClient, connection: Connection): KeyProvider {
        val passwordFinder = connection.keyPassphrase
            ?.takeIf { it.isNotEmpty() }
            ?.let { PasswordUtils.createOneOff(it.toCharArray()) }

        val keyText = connection.privateKey?.takeIf { it.isNotBlank() }
        if (keyText != null) {
            val normalized = if (keyText.endsWith("\n")) keyText else "$keyText\n"
            return runCatching {
                client.loadKeys(normalized, null, passwordFinder)
            }.getOrElse { e ->
                val msg = e.message ?: ""
                val hint = if (msg.contains("enough valid bits")) {
                    " The private key may be incomplete, truncated, or in an unsupported format. " +
                        "Ensure the full key (including -----BEGIN/END lines) was pasted."
                } else if (msg.contains("passphrase")) {
                    " The key may require a passphrase."
                } else ""
                throw IllegalStateException("Could not load private key: ${e.message ?: e.javaClass.simpleName}$hint")
            }
        }

        val path = connection.keyFilePath?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("No private key provided")
        return runCatching {
            client.loadKeys(path, passwordFinder)
        }.getOrElse { e ->
            val msg = e.message ?: ""
            val hint = if (msg.contains("enough valid bits")) {
                " The key file may be incomplete or in an unsupported format."
            } else if (msg.contains("passphrase")) {
                " The key file may require a passphrase."
            } else ""
            throw IllegalStateException("Could not load private key from $path: ${e.message ?: e.javaClass.simpleName}$hint")
        }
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
            val term = holder.termType.ifBlank { "xterm-256color" }
            val termCommand = "export TERM=$term COLUMNS=80 LINES=24; $command"
            val cmd = session.exec(termCommand)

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
        }
        if (truncated) builder.append("\n[output truncated]")
        return builder.toString()
    }

    // ------------------------------------------------------------------ interactive shell / PTY

    private val mainHandler = Handler(Looper.getMainLooper())
    private val shellSessions = ConcurrentHashMap<String, ShellSession>()
    private val shellWriter = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "portpilot-shell-writer").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    inner class ShellSession(
        val session: Session,
        val io: Channel,
        var outputCallback: ((String) -> Unit)? = null
    ) {
        @Volatile
        var isClosed = false
            private set

        fun close() {
            if (isClosed) return
            isClosed = true
            PortPilotLog.i("ShellPTY", "Closing shell session")
            runCatching { io.close() }
            runCatching { session.close() }
        }

        fun send(text: String) {
            if (isClosed) {
                PortPilotLog.w("ShellPTY", "send ignored: session closed")
                return
            }
            try {
                val out = io.getOutputStream()
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                PortPilotLog.i("ShellPTY", "wrote ${text.length} chars")
            } catch (t: Throwable) {
                PortPilotLog.e("ShellPTY", "write failed: ${t.javaClass.simpleName}: ${t.message}", t)
            }
        }

        fun resize(cols: Int, rows: Int) {
            if (isClosed) return
            try {
                val channel = session as? SessionChannel
                if (channel == null) {
                    PortPilotLog.w("ShellPTY", "resize ignored: session is not a SessionChannel")
                    return
                }
                channel.changeWindowDimensions(cols, rows, cols * 8, rows * 16)
                PortPilotLog.i("ShellPTY", "resized PTY to ${cols}x$rows")
            } catch (t: Throwable) {
                PortPilotLog.e("ShellPTY", "resize failed: ${t.javaClass.simpleName}: ${t.message}", t)
            }
        }
    }

    /**
     * Starts an interactive shell with a PTY on the given connection.
     * Output is delivered to `onOutput` on the main thread. `onStarted` is called
     * on the main thread with true/false once the shell start attempt completes.
     */
    fun startShell(
        connectionId: String,
        termType: String = "xterm-256color",
        cols: Int = 80,
        rows: Int = 24,
        onOutput: (String) -> Unit,
        onStarted: (Boolean) -> Unit = {}
    ) {
        val holder = holders[connectionId]
        val client = holder?.client
        if (holder == null || client == null) {
            PortPilotLog.w("Shell", "startShell called without an active SSH client")
            mainHandler.post { onStarted(false) }
            return
        }

        closeShell(connectionId)

        scope.launch {
            var shell: ShellSession? = null
            try {
                val terminal = termType.ifBlank { "xterm-256color" }
                val session = client.startSession()
                // The PTY request carries TERM. Do not send a separate env request:
                // OpenSSH rejects it unless AcceptEnv includes TERM, and sshj throws
                // ConnectionException("Request failed") in that case.
                val initialCols = cols.coerceIn(1, 400)
                val initialRows = rows.coerceIn(1, 300)
                session.allocatePTY(terminal, initialCols, initialRows, initialCols * 8, initialRows * 16, emptyMap())
                val io = session.startShell()
                PortPilotLog.i("Shell", "Interactive shell started (TERM=$terminal, ${initialCols}x$initialRows)")

                val shellSession = ShellSession(session, io)
                shell = shellSession
                shellSession.outputCallback = { text ->
                    mainHandler.post { onOutput(text) }
                }
                shellSessions[connectionId] = shellSession

                withContext(Dispatchers.Main) { onStarted(true) }

                // Reader thread: pump PTY output to the callback.
                // kotlin.concurrent.thread starts the thread by default; do NOT call .start() again.
                thread(name = "portpilot-shell-$connectionId", isDaemon = true) {
                    val buffer = ByteArray(8192)
                    val input = io.getInputStream()
                    while (!shellSession.isClosed) {
                        val read = try {
                            input.read(buffer)
                        } catch (t: Throwable) {
                            PortPilotLog.e("ShellPTY", "read failed: ${t.javaClass.simpleName}: ${t.message}", t)
                            -1
                        }
                        if (read < 0) {
                            PortPilotLog.i("ShellPTY", "Reader reached EOF/error")
                            break
                        }
                        if (read > 0) {
                            val text = String(buffer, 0, read, StandardCharsets.UTF_8)
                            PortPilotLog.i("ShellPTY", "RX $read bytes: ${text.replace("\n", "\\n").take(120)}")
                            shellSession.outputCallback?.invoke(text)
                        }
                    }
                    shellSession.close()
                }
            } catch (e: Exception) {
                PortPilotLog.e("Shell", "Failed to start interactive shell: ${e.javaClass.simpleName}: ${e.message}")
                runCatching { shell?.close() }
                shellSessions.remove(connectionId)
                withContext(Dispatchers.Main) { onStarted(false) }
            }
        }
    }

    fun sendShellInput(connectionId: String, text: String) {
        val shell = shellSessions[connectionId]
        PortPilotLog.i("ShellPTY", "TX ${text.length} chars (session=${shell != null}, closed=${shell?.isClosed})")
        if (shell == null) return
        scope.launch(shellWriter) { shell.send(text) }
    }

    fun resizeShell(connectionId: String, cols: Int, rows: Int) {
        val shell = shellSessions[connectionId] ?: return
        scope.launch(shellWriter) { shell.resize(cols, rows) }
    }

    fun closeShell(connectionId: String) {
        PortPilotLog.i("ShellPTY", "closeShell called")
        shellSessions.remove(connectionId)?.close()
    }

    fun isShellOpen(connectionId: String): Boolean {
        val shell = shellSessions[connectionId]
        return shell != null && !shell.isClosed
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

        val cpu1 = parseCpuTimes(runCommand(holder, "head -1 /proc/stat"))
        Thread.sleep(200)
        val cpu2 = parseCpuTimes(runCommand(holder, "head -1 /proc/stat"))
        val cpuPercent = computeCpuPercent(cpu1, cpu2)

        val memInfo = runCommand(holder, "cat /proc/meminfo 2>/dev/null || true")
        val memTotalKB = extractMemValue(memInfo, "MemTotal")
        val memAvailableKB = extractMemValue(memInfo, "MemAvailable").let {
            if (it > 0) it else extractMemValue(memInfo, "MemFree")
        }
        val memUsedKB = (memTotalKB - memAvailableKB).coerceAtLeast(0)
        val ramPercent = if (memTotalKB > 0) memUsedKB.toDouble() / memTotalKB * 100.0 else 0.0

        // Swap
        val swapTotalKB = extractMemValue(memInfo, "SwapTotal")
        val swapFreeKB = extractMemValue(memInfo, "SwapFree")
        val swapUsedKB = (swapTotalKB - swapFreeKB).coerceAtLeast(0)
        val swapPercent = if (swapTotalKB > 0) swapUsedKB.toDouble() / swapTotalKB * 100.0 else 0.0

        // Disk
        val diskLine = runCommand(holder, "df -kP / 2>/dev/null | tail -1").trim()
        val diskParts = diskLine.split(Regex("\\s+"))
        val diskTotalKB = diskParts.getOrNull(1)?.toLongOrNull() ?: 0L
        val diskUsedKB = diskParts.getOrNull(2)?.toLongOrNull() ?: 0L
        val diskPercent = if (diskTotalKB > 0) diskUsedKB.toDouble() / diskTotalKB * 100.0 else 0.0

        // Load average
        val loadStr = runCommand(holder, "cat /proc/loadavg 2>/dev/null || true").trim()
        val loadAvg = loadStr.split(Regex("\\s+")).take(3).mapNotNull { it.toDoubleOrNull() }

        // Process count
        val procCount = (runCommand(holder, "ps -e 2>/dev/null | wc -l").trim().toIntOrNull() ?: 1)
            .minus(1)
            .coerceAtLeast(0)

        // Network throughput
        val netLine = runCommand(holder, "cat /proc/net/dev 2>/dev/null | tail -n +3 | awk '{sum_rx+=$2; sum_tx+=$10} END {print sum_rx, sum_tx}'").trim()
        val netParts = netLine.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val rxBytes = netParts.getOrNull(0)?.toLongOrNull() ?: 0L
        val txBytes = netParts.getOrNull(1)?.toLongOrNull() ?: 0L

        // Service status
        val services = collectServiceStatus(holder)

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
            processCount = procCount,
            swapTotalMB = swapTotalKB / 1024,
            swapUsedMB = swapUsedKB / 1024,
            swapPercent = swapPercent,
            networkRxBytes = rxBytes,
            networkTxBytes = txBytes,
            services = services
        )
    }

    private fun collectServiceStatus(holder: SessionHolder): List<ServiceStatus> {
        val services = mutableListOf<ServiceStatus>()
        val servicesToCheck = listOf("ssh", "docker", "kubelet", "nginx", "apache2", "mysql", "postgresql")
        for (svc in servicesToCheck) {
            val output = runCommand(holder, "systemctl is-active $svc 2>/dev/null || service $svc status 2>/dev/null || echo unknown").trim()
            val isActive = output.contains("active") || output.contains("running")
            services.add(ServiceStatus(name = svc, isRunning = isActive))
        }
        return services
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
                                owner = attrs.uid.toString(),
                                group = attrs.gid.toString(),
                                modifiedAt = attrs.mtime * 1000L,
                                symlinkTarget = null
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
            result.exceptionOrNull()?.let { error ->
                debugLog("SFTP list FAILED: path=$path error=${describeError(error)}")
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    /** Returns the logged-in user's SFTP home directory (e.g. /home/alice). */
    fun resolveSftpHome(connectionId: String, callback: (String?) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            debugLog("SFTP home: not connected")
            callback(null)
            return
        }
        scope.launch {
            val home = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                val sftp = client.newSFTPClient()
                try {
                    sftp.canonicalize(".")
                } finally {
                    runCatching { sftp.close() }
                }
            }.onFailure { error ->
                debugLog("SFTP home FAILED: ${describeError(error)}")
            }.getOrNull()
            debugLog("SFTP home resolved: $home")
            withContext(Dispatchers.Main) { callback(home) }
        }
    }

    fun mkdir(connectionId: String, path: String, callback: (Boolean) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(false)
            return
        }
        scope.launch {
            val ok = runCatching {
                val client = holder.client ?: return@runCatching false
                val sftp = client.newSFTPClient()
                try {
                    sftp.mkdir(path)
                    true
                } finally {
                    runCatching { sftp.close() }
                }
            }.onFailure { error ->
                debugLog("SFTP mkdir FAILED: path=$path error=${describeError(error)}")
            }.getOrDefault(false)
            withContext(Dispatchers.Main) { callback(ok) }
        }
    }

    fun upload(connectionId: String, localPath: String, remotePath: String, callback: (Result<Unit>) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            debugLog("SFTP upload: not connected, remote=$remotePath")
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        scope.launch {
            val localFile = File(localPath)
            debugLog(
                "SFTP upload start: local=${localFile.name} exists=${localFile.isFile} " +
                    "size=${localFile.length()} remote=$remotePath"
            )
            val result = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                if (!localFile.isFile) throw IllegalStateException("Picked file is missing")
                val sftp = client.newSFTPClient()
                try {
                    sftpWriteFile(sftp, localFile, remotePath)
                } finally {
                    runCatching { sftp.close() }
                }
            }
            result.exceptionOrNull()?.let { error ->
                debugLog("SFTP upload FAILED: remote=$remotePath error=${describeError(error)}")
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    /**
     * Streams [localFile] to [remotePath] over SFTP. Streamed directly instead
     * of sshj's put(): put() probes the destination with stat and then sends
     * SETSTAT (chmod/utimes) because preserveAttributes defaults to true. Many
     * servers reject that trailing SETSTAT (or the stat probe), so a fully
     * written file was reported as failed. Opening the destination directly
     * with WRITE|CREAT|TRUNC works on all SFTP servers.
     */
    private fun sftpWriteFile(sftp: net.schmizz.sshj.sftp.SFTPClient, localFile: File, remotePath: String) {
        var written = 0L
        val remote = sftp.open(
            remotePath,
            EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)
        )
        try {
            val chunkSize = runCatching {
                sftp.sftpEngine.subsystem.remoteMaxPacketSize - remote.outgoingPacketOverhead
            }.getOrDefault(32 * 1024).coerceIn(4096, 32 * 1024)
            val buffer = ByteArray(chunkSize)
            localFile.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) {
                        remote.write(written, buffer, 0, read)
                        written += read
                    }
                }
            }
        } finally {
            runCatching { remote.close() }
        }
        val remoteSize = runCatching { sftp.stat(remotePath).size }.getOrNull()
        debugLog("SFTP upload done: remote=$remotePath written=$written remoteSize=$remoteSize")
    }

    /**
     * Recursively uploads a local directory tree to [remoteDirPath], creating
     * remote sub-directories as needed ("already exists" mkdir failures are
     * ignored). Returns the number of files uploaded. Depth and file count are
     * capped to protect against runaway walks.
     */
    fun uploadDirectory(
        connectionId: String,
        localDirPath: String,
        remoteDirPath: String,
        callback: (Result<Int>) -> Unit
    ) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        scope.launch {
            debugLog("SFTP dir upload start: local=$localDirPath remote=$remoteDirPath")
            val result = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                val localRoot = File(localDirPath)
                if (!localRoot.isDirectory) throw IllegalStateException("Picked folder is missing")
                val sftp = client.newSFTPClient()
                var count = 0
                try {
                    fun walk(localDir: File, remoteDir: String, depth: Int) {
                        if (depth > MAX_TRANSFER_DEPTH) return
                        runCatching { sftp.mkdir(remoteDir) } // ignore "exists"
                        for (child in localDir.listFiles().orEmpty()) {
                            if (count >= MAX_TRANSFER_FILES) return
                            val remoteChild = "${remoteDir.trimEnd('/')}/${child.name}"
                            if (child.isDirectory) {
                                walk(child, remoteChild, depth + 1)
                            } else if (child.isFile) {
                                sftpWriteFile(sftp, child, remoteChild)
                                count++
                            }
                        }
                    }
                    walk(localRoot, remoteDirPath, 0)
                } finally {
                    runCatching { sftp.close() }
                }
                count
            }
            result.exceptionOrNull()?.let { error ->
                debugLog("SFTP dir upload FAILED: local=$localDirPath error=${describeError(error)}")
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    /**
     * Recursively downloads the remote directory [remoteDirPath] into the
     * local directory [localDirPath]. Symlinks are skipped so a link loop can
     * never recurse forever. Returns the number of files downloaded.
     */
    fun downloadDirectory(
        connectionId: String,
        remoteDirPath: String,
        localDirPath: String,
        callback: (Result<Int>) -> Unit
    ) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        scope.launch {
            debugLog("SFTP dir download start: remote=$remoteDirPath local=$localDirPath")
            val result = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                val sftp = client.newSFTPClient()
                var count = 0
                try {
                    sftp.fileTransfer.setPreserveAttributes(false)
                    fun walk(remoteDir: String, localDir: File, depth: Int) {
                        if (depth > MAX_TRANSFER_DEPTH) return
                        localDir.mkdirs()
                        for (entry in sftp.ls(remoteDir)) {
                            if (count >= MAX_TRANSFER_FILES) return
                            val name = entry.name
                            if (name == "." || name == "..") continue
                            // Skip symlinks so a link loop can never recurse forever.
                            if (entry.attributes.type == net.schmizz.sshj.sftp.FileMode.Type.SYMLINK) continue
                            val remoteChild = "${remoteDir.trimEnd('/')}/$name"
                            val localChild = File(localDir, name)
                            if (entry.isDirectory) {
                                walk(remoteChild, localChild, depth + 1)
                            } else {
                                sftp.get(remoteChild, localChild.absolutePath)
                                count++
                            }
                        }
                    }
                    walk(remoteDirPath, File(localDirPath), 0)
                } finally {
                    runCatching { sftp.close() }
                }
                count
            }
            result.exceptionOrNull()?.let { error ->
                debugLog("SFTP dir download FAILED: remote=$remoteDirPath error=${describeError(error)}")
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    private fun describeError(error: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 4) {
            parts += "${current.javaClass.simpleName}: ${current.message}"
            current = current.cause
            depth++
        }
        return parts.joinToString(" <- ")
    }

    /**
     * Reads a remote text file for the built-in editor. Fails for files larger
     * than [maxBytes] and for binary content (NUL byte sniff) so a hex dump
     * never lands in the editor.
     */
    fun readRemoteTextFile(
        connectionId: String,
        remotePath: String,
        maxBytes: Int,
        callback: (Result<String>) -> Unit
    ) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        scope.launch {
            debugLog("SFTP editor read: remote=$remotePath")
            val result = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                val sftp = client.newSFTPClient()
                try {
                    val size = runCatching { sftp.stat(remotePath).size }
                        .getOrNull() ?: throw IllegalStateException("Cannot stat $remotePath")
                    if (size > maxBytes) {
                        throw IllegalStateException(
                            "File is ${size / 1024} KB — the editor supports files up to ${maxBytes / 1024} KB"
                        )
                    }
                    val remote = sftp.open(remotePath, EnumSet.of(OpenMode.READ))
                    val bytes = try {
                        val out = java.io.ByteArrayOutputStream(maxOf(size.toInt(), 1))
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = remote.read(out.size().toLong(), buffer, 0, buffer.size)
                            if (read < 0) break
                            if (read > 0) out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    } finally {
                        runCatching { remote.close() }
                    }
                    if (bytes.contains(0)) {
                        throw IllegalStateException("This looks like a binary file — the editor only opens text files")
                    }
                    String(bytes, StandardCharsets.UTF_8)
                } finally {
                    runCatching { sftp.close() }
                }
            }
            result.exceptionOrNull()?.let { error ->
                debugLog("SFTP editor read FAILED: remote=$remotePath error=${describeError(error)}")
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    /** Writes edited content back to the remote file (streamed like upload()). */
    fun writeRemoteTextFile(
        connectionId: String,
        remotePath: String,
        content: String,
        callback: (Result<Unit>) -> Unit
    ) {
        // Stage to a cache file so the proven upload() streaming path (and its
        // diagnostics) is reused verbatim.
        val staged = runCatching {
            val dir = File(context.cacheDir, "sftp-editor").apply { mkdirs() }
            File(dir, "edit-${System.currentTimeMillis()}.tmp").apply { writeText(content) }
        }.getOrElse { error ->
            callback(Result.failure(error))
            return
        }
        upload(connectionId, staged.absolutePath, remotePath) { result ->
            runCatching { staged.delete() }
            callback(result)
        }
    }

    fun download(connectionId: String, remotePath: String, localPath: String, callback: (Result<Unit>) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(Result.failure(IllegalStateException("Not connected")))
            return
        }
        scope.launch {
            debugLog("SFTP download start: remote=$remotePath local=$localPath")
            val result = runCatching {
                val client = holder.client ?: throw IllegalStateException("Not connected")
                val sftp = client.newSFTPClient()
                try {
                    sftp.fileTransfer.setPreserveAttributes(false)
                    sftp.get(remotePath, localPath)
                } finally {
                    runCatching { sftp.close() }
                }
            }
            result.exceptionOrNull()?.let { error ->
                debugLog("SFTP download FAILED: remote=$remotePath error=${describeError(error)}")
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    fun rename(connectionId: String, oldPath: String, newPath: String, callback: (Boolean) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(false)
            return
        }
        scope.launch {
            val ok = runCatching {
                val client = holder.client ?: return@runCatching false
                val sftp = client.newSFTPClient()
                try {
                    sftp.rename(oldPath, newPath)
                    true
                } finally {
                    runCatching { sftp.close() }
                }
            }.onFailure { error ->
                debugLog("SFTP rename FAILED: $oldPath -> $newPath error=${describeError(error)}")
            }.getOrDefault(false)
            withContext(Dispatchers.Main) { callback(ok) }
        }
    }

    fun deleteFile(connectionId: String, path: String, callback: (Boolean) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(false)
            return
        }
        scope.launch {
            val ok = runCatching {
                val client = holder.client ?: return@runCatching false
                val sftp = client.newSFTPClient()
                try {
                    sftp.rm(path)
                    true
                } finally {
                    runCatching { sftp.close() }
                }
            }.onFailure { error ->
                debugLog("SFTP delete FAILED: path=$path error=${describeError(error)}")
            }.getOrDefault(false)
            withContext(Dispatchers.Main) { callback(ok) }
        }
    }

    fun chmod(connectionId: String, path: String, permissions: String, callback: (Boolean) -> Unit) {
        val holder = holders[connectionId]
        if (holder == null) {
            callback(false)
            return
        }
        scope.launch {
            val ok = runCatching {
                val client = holder.client ?: return@runCatching false
                // Use shell command for chmod since sshj API varies by version
                val permOctal = permissions.takeWhile { it.isDigit() }
                if (permOctal.isNotEmpty()) {
                    runCommand(holder, "chmod $permOctal $path")
                }
                true
            }.getOrDefault(false)
            withContext(Dispatchers.Main) { callback(ok) }
        }
    }

    // ------------------------------------------------------------------ port forwarding

    fun addTunnel(connectionId: String, tunnel: Tunnel, callback: (Boolean) -> Unit) {
        debugLog("addTunnel called: localPort=${tunnel.localPort} remoteHost=${tunnel.remoteHost} remotePort=${tunnel.remotePort} type=${tunnel.type}")
        val holder = holders[connectionId]
        if (holder == null) {
            debugLog("addTunnel: holder is null for connectionId=$connectionId")
            callback(false)
            return
        }
        thread(name = "portpilot-tunnel-${tunnel.type}-$connectionId-${tunnel.localPort}", isDaemon = true) {
            val client = holder.client
            if (client == null) {
                debugLog("addTunnel: client is null")
                Handler(Looper.getMainLooper()).post { callback(false) }
                return@thread
            }
            var ok = false
            var errorMsg: String? = null
            var handle: TunnelHandle? = null
            try {
                when (tunnel.type) {
                    Tunnel.TunnelType.LOCAL -> handle = openLocalForward(holder, client, tunnel) { msg ->
                        if (errorMsg == null) errorMsg = msg
                    }
                    Tunnel.TunnelType.REMOTE -> handle = openRemoteForward(holder, client, tunnel)
                    Tunnel.TunnelType.DYNAMIC -> handle = openDynamicForward(holder, client, tunnel) { msg ->
                        if (errorMsg == null) errorMsg = msg
                    }
                }
                ok = handle != null
                handle?.let { holder.activeTunnels[tunnel.id] = it }
                debugLog("addTunnel: type=${tunnel.type} ok=$ok error=$errorMsg")
            } catch (e: Exception) {
                debugLog("addTunnel: EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
                errorMsg = errorMsg ?: "${e.javaClass.simpleName}: ${e.message}"
                ok = false
                e.stackTrace.take(10).forEach { ste ->
                    debugLog("  at ${ste.className}.${ste.methodName}(${ste.fileName}:${ste.lineNumber})")
                }
            } catch (e: Throwable) {
                debugLog("addTunnel: THROWABLE: ${e.javaClass.simpleName}: ${e.message}")
                errorMsg = errorMsg ?: "${e.javaClass.simpleName}: ${e.message}"
                ok = false
                e.stackTrace.take(10).forEach { ste ->
                    debugLog("  at ${ste.className}.${ste.methodName}(${ste.fileName}:${ste.lineNumber})")
                }
            }

            // Always post result back to Main thread
            Handler(Looper.getMainLooper()).post { callback(ok) }
        }
    }

    /** LOCAL: device listens on [Tunnel.localPort]; traffic goes to remoteHost:remotePort via the server. */
    private fun openLocalForward(
        holder: SessionHolder,
        client: SSHClient,
        tunnel: Tunnel,
        onError: (String) -> Unit
    ): TunnelHandle? {
        debugLog("addTunnel: creating ServerSocket on 127.0.0.1:${tunnel.localPort}")
        val serverSocket = ServerSocket(tunnel.localPort, 0, InetAddress.getByName("127.0.0.1"))
        debugLog("addTunnel: ServerSocket bound successfully")
        val params = Parameters("127.0.0.1", tunnel.localPort, tunnel.remoteHost, tunnel.remotePort)
        val forwarder = client.newLocalPortForwarder(params, serverSocket)
        debugLog("addTunnel: forwarder created successfully")

        thread(name = "portpilot-tunnel-listen-${tunnel.localPort}", isDaemon = true) {
            debugLog("addTunnel: starting forwarder.listen()")
            runCatching { forwarder.listen() }
                .onFailure { e ->
                    debugLog("addTunnel: forwarder.listen() FAILED: ${e.javaClass.simpleName}: ${e.message}")
                    runCatching { serverSocket.close() }
                }
        }

        if (!verifyLocalPort(tunnel.localPort)) {
            val msg = "Port ${tunnel.localPort} not accepting connections"
            debugLog("addTunnel: $msg")
            onError(msg)
            runCatching { forwarder.close() }
            runCatching { serverSocket.close() }
            return null
        }
        debugLog("addTunnel: port ${tunnel.localPort} is accepting connections")
        return TunnelHandle(forwarder, serverSocket, tunnel.type)
    }

    /**
     * REMOTE (ssh -R): asks the server to listen on [Tunnel.remotePort] and forward
     * incoming connections back to [Tunnel.localPort] on this device. `remoteHost`
     * overrides the bind address on the server when non-local (requires GatewayPorts).
     */
    private fun openRemoteForward(
        holder: SessionHolder,
        client: SSHClient,
        tunnel: Tunnel
    ): TunnelHandle? {
        val forward = if (tunnel.remoteHost.isBlank() ||
            tunnel.remoteHost.equals("localhost", true) ||
            tunnel.remoteHost == "127.0.0.1"
        ) {
            RemotePortForwarder.Forward(tunnel.remotePort)
        } else {
            RemotePortForwarder.Forward(tunnel.remoteHost, tunnel.remotePort)
        }
        val remotePort = tunnel.remotePort
        val localPort = tunnel.localPort
        val listener = ConnectListener { channel ->
            debugLog("remoteForward: server connected on remote port $remotePort, forwarding to 127.0.0.1:$localPort")
            thread(name = "portpilot-remote-pump-$remotePort", isDaemon = true) {
                runCatching {
                    Socket(InetAddress.getByName("127.0.0.1"), localPort).use { socket ->
                        pumpBidirectional(channel, socket)
                    }
                }.onFailure { e ->
                    debugLog("remoteForward: pump failed: ${e.javaClass.simpleName}: ${e.message}")
                    runCatching { channel.close() }
                }
            }
        }
        // bind() sends the tcpip-forward request; a refused/duplicate port throws.
        val granted = client.remotePortForwarder.bind(forward, listener)
        debugLog("remoteForward: server granted ${granted.address}:${granted.port} -> 127.0.0.1:$localPort")
        return TunnelHandle(null, null, tunnel.type, client.remotePortForwarder, granted)
    }

    /**
     * DYNAMIC (ssh -D): device listens on [Tunnel.localPort] as a SOCKS5 proxy; each
     * CONNECT is opened as a direct-tcpip channel through the server.
     */
    private fun openDynamicForward(
        holder: SessionHolder,
        client: SSHClient,
        tunnel: Tunnel,
        onError: (String) -> Unit
    ): TunnelHandle? {
        val serverSocket = ServerSocket(tunnel.localPort, 50, InetAddress.getByName("127.0.0.1"))
        debugLog("dynamicForward: SOCKS5 server bound on 127.0.0.1:${tunnel.localPort}")
        thread(name = "portpilot-socks-${tunnel.localPort}", isDaemon = true) {
            while (!serverSocket.isClosed) {
                val accepted: Socket? = try {
                    serverSocket.accept()
                } catch (e: Exception) {
                    if (e !is InterruptedIOException) {
                        debugLog("dynamicForward: accept failed: ${e.javaClass.simpleName}: ${e.message}")
                    }
                    null
                }
                if (accepted == null) break
                thread(name = "portpilot-socks-conn", isDaemon = true) {
                    handleSocksClient(accepted, client)
                }
            }
        }
        if (!verifyLocalPort(tunnel.localPort)) {
            val msg = "Port ${tunnel.localPort} not accepting connections"
            debugLog("addTunnel: $msg")
            onError(msg)
            runCatching { serverSocket.close() }
            return null
        }
        return TunnelHandle(null, null, tunnel.type, socksServerSocket = serverSocket)
    }

    private fun verifyLocalPort(localPort: Int): Boolean {
        // Brief pause to let the listener start before probing.
        Thread.sleep(300)
        val testSocket = Socket()
        return try {
            testSocket.connect(InetSocketAddress("127.0.0.1", localPort), 500)
            true
        } catch (e: Exception) {
            debugLog("addTunnel: port verify FAILED: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            runCatching { testSocket.close() }
        }
    }

    /**
     * Minimal SOCKS5 proxy (CONNECT, no auth) over an SSH direct-tcpip channel —
     * the client side of `ssh -D`. Enough for browsers and SOCKS-aware apps.
     */
    private fun handleSocksClient(sock: Socket, client: SSHClient) {
        runCatching {
            sock.use { socket ->
                socket.soTimeout = 15000
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val out = BufferedOutputStream(socket.getOutputStream())

                // --- greeting ---
                if (input.readUnsignedByte() != 5) return
                val nMethods = input.readUnsignedByte()
                if (nMethods > 0) {
                    val methods = ByteArray(nMethods)
                    input.readFully(methods)
                }
                out.write(byteArrayOf(5, 0)) // no-authentication-required
                out.flush()

                // --- request ---
                if (input.readUnsignedByte() != 5) return
                val command = input.readUnsignedByte()
                input.readUnsignedByte() // reserved
                val atyp = input.readUnsignedByte()
                if (command != 1) {
                    socksReply(out, 7) // command not supported
                    return
                }
                val host = when (atyp) {
                    1 -> {
                        val b = ByteArray(4)
                        input.readFully(b)
                        b.joinToString(".") { (it.toInt() and 0xFF).toString() }
                    }
                    3 -> {
                        val len = input.readUnsignedByte()
                        val b = ByteArray(len)
                        input.readFully(b)
                        String(b, StandardCharsets.UTF_8)
                    }
                    4 -> {
                        val b = ByteArray(16)
                        input.readFully(b)
                        InetAddress.getByAddress(b).hostAddress ?: return
                    }
                    else -> {
                        socksReply(out, 8) // address type not supported
                        return
                    }
                }
                val port = input.readUnsignedShort()

                debugLog("dynamicForward: SOCKS5 CONNECT $host:$port")
                val channel = DirectConnection(client.connection, host, port)
                channel.open()
                socksReply(out, 0) // succeeded
                pumpBidirectional(channel, socket)
            }
        }.onFailure { e ->
            debugLog("dynamicForward: SOCKS session failed: ${e.javaClass.simpleName}: ${e.message}")
            runCatching { sock.close() }
        }
    }

    private fun socksReply(out: java.io.OutputStream, code: Int) {
        // VER REP RSV ATYP BND.ADDR(4) BND.PORT(2)
        out.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        out.flush()
    }

    /** Copies [channel] <-> [socket] until either side closes, then closes both. */
    private fun pumpBidirectional(channel: Channel, socket: Socket) {
        val channelToSocket = thread(name = "portpilot-pump-out", isDaemon = true) {
            copyStream(channel.getInputStream(), socket.getOutputStream())
            runCatching { socket.close() }
        }
        copyStream(socket.getInputStream(), channel.getOutputStream())
        runCatching { channel.close() }
        runCatching { socket.close() }
        runCatching { channelToSocket.join(2000) }
    }

    private fun copyStream(from: InputStream, to: java.io.OutputStream) {
        val buffer = ByteArray(8192)
        while (true) {
            val n = runCatching { from.read(buffer) }.getOrElse { return }
            if (n < 0) return
            if (runCatching { to.write(buffer, 0, n); to.flush() }.isFailure) return
        }
    }

    fun removeTunnel(connectionId: String, tunnelId: String) {
        holders[connectionId]?.activeTunnels?.remove(tunnelId)?.close()
    }

}
