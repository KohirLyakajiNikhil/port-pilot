package com.portpilot.app.data

data class Connection(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authMethod: AuthMethod,
    val password: String? = null,
    val privateKey: String? = null,
    val keyFilePath: String? = null,
    val keyPassphrase: String? = null,
    val isConnected: Boolean = false,
    val lastConnected: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val connectTimeoutSeconds: Int = 15,
    val keepAliveSeconds: Int = 30,
    val group: String = "Default",
    val tags: List<String> = emptyList(),
    val isFavorite: Boolean = false,
    val iconRes: String? = null,
    // Jump host / bastion support
    val jumpHost: String? = null,
    val jumpPort: Int = 22,
    val jumpUsername: String? = null,
    val jumpAuthMethod: AuthMethod = AuthMethod.PASSWORD,
    val jumpPassword: String? = null,
    val jumpPrivateKey: String? = null,
    val jumpKeyPassphrase: String? = null,
    // Proxy support
    val proxyHost: String? = null,
    val proxyPort: Int = 0,
    val proxyUsername: String? = null,
    val proxyPassword: String? = null,
    // Auto-reconnection
    val autoReconnect: Boolean = false,
    val maxReconnectAttempts: Int = 5,
    val reconnectDelaySeconds: Int = 10,
    // Advanced
    val compression: Boolean = false,
    val compressionLevel: Int = 6,
    // Optional command sent automatically after the interactive shell starts
    val startupCommand: String? = null,
    // Per-connection terminal overrides (null = use the global setting)
    val terminalFontSize: String? = null,      // "Small" / "Medium" / "Large"
    val terminalColorScheme: String? = null,   // TerminalSchemes name
    // Free-form notes shown in the connection editor
    val notes: String? = null
) {
    enum class AuthMethod { PASSWORD, SSH_KEY }
}

data class PendingHostKey(
    val connectionId: String,
    val host: String,
    val port: Int,
    val keyType: String,
    val fingerprint: String,
    val knownFingerprint: String? = null
) {
    val isChanged: Boolean get() = knownFingerprint != null
}

data class ConnectionStatus(
    val connectionId: String,
    val isConnected: Boolean,
    val status: String,
    val errorMessage: String? = null,
    val pendingHostKey: PendingHostKey? = null
)

data class ServerStats(
    val hostname: String,
    val kernel: String,
    val uptimeSeconds: Long,
    val cpuPercent: Double,
    val ramTotalMB: Long,
    val ramUsedMB: Long,
    val ramPercent: Double,
    val diskTotalMB: Long,
    val diskUsedMB: Long,
    val diskPercent: Double,
    val loadAverage: List<Double>,
    val processCount: Int,
    val swapTotalMB: Long = 0,
    val swapUsedMB: Long = 0,
    val swapPercent: Double = 0.0,
    val networkRxBytes: Long = 0,
    val networkTxBytes: Long = 0,
    val networkRxRateBps: Double = 0.0,
    val networkTxRateBps: Double = 0.0,
    val services: List<ServiceStatus> = emptyList(),
    val timestamp: Long = System.currentTimeMillis()
) {
    val ramFreeMB: Long get() = ramTotalMB - ramUsedMB
    val diskFreeMB: Long get() = diskTotalMB - diskUsedMB
}

data class ServiceStatus(
    val name: String,
    val isRunning: Boolean,
    val description: String? = null
)

data class SftpFile(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val permissions: String = "",
    val owner: String = "",
    val group: String = "",
    val modifiedAt: Long = 0,
    val symlinkTarget: String? = null
)

data class SftpUiState(
    val path: String = "/",
    val files: List<SftpFile> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class Tunnel(
    val id: String,
    val localPort: Int,
    val remoteHost: String,
    val remotePort: Int,
    val isActive: Boolean = false,
    val type: TunnelType = TunnelType.LOCAL
) {
    enum class TunnelType { LOCAL, REMOTE, DYNAMIC }
}

enum class TransferStatus { QUEUED, ACTIVE, COMPLETED, FAILED, CANCELLED }

enum class TransferDirection { UPLOAD, DOWNLOAD }

data class TransferItem(
    val id: String,
    val fileName: String,
    val remotePath: String,
    val localPath: String,
    val direction: TransferDirection,
    val status: TransferStatus,
    val progress: Int, // 0-100
    val speedBps: Long = 0,
    val startedAt: Long = System.currentTimeMillis()
)

data class Snippet(
    val id: String,
    val name: String,
    val command: String,
    val category: String,
    val isFavorite: Boolean = false,
    val variables: List<String> = emptyList(),
    val isGlobal: Boolean = true,
    val serverId: String? = null,
    val requiresConfirmation: Boolean = false
)

data class SnippetExecution(
    val id: String,
    val snippetId: String,
    val serverId: String,
    val command: String,
    val output: String,
    val exitCode: Int,
    val timestamp: Long = System.currentTimeMillis()
)

// ------------------------------------------------------------------ Multi-Server Execution

data class MultiServerExecution(
    val id: String,
    val name: String,
    val command: String,
    val serverIds: List<String>,
    val results: List<MultiServerResult> = emptyList(),
    val status: MultiServerStatus = MultiServerStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0
) {
    enum class MultiServerStatus { PENDING, RUNNING, COMPLETED, FAILED, CANCELLED }
}

data class MultiServerResult(
    val serverId: String,
    val serverName: String,
    val command: String,
    val output: String,
    val exitCode: Int,
    val success: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

data class AppSettings(
    val theme: String = "System",           // "System", "Light", "Dark"
    val terminalFontSize: String = "Medium", // "Small", "Medium", "Large"
    val terminalColorScheme: String = "Classic Black", // TerminalSchemes names
    val connectTimeoutSeconds: Int = 15,
    val keepAliveSeconds: Int = 30,
    val autoReconnect: Boolean = false,
    val hostKeyChecking: String = "Ask on first connect", // "Ask on first connect", "Always accept", "Always reject"
    val defaultTerminalType: String = "xterm-256color",
    val keepScreenOn: Boolean = false,
    // Writes a local troubleshooting log (Settings → Data & Storage). Never uploaded.
    val debugLogging: Boolean = true,
    // Posts a notification when a command finishes while the app is backgrounded.
    val notifyCommandFinished: Boolean = false,
    // Session Lock: require biometric/device-screen unlock after backgrounding.
    val sessionLockEnabled: Boolean = false,
    val sessionLockBiometric: Boolean = true,
    val sessionLockSeconds: Int = 0,      // 0 = lock as soon as the app is backgrounded
    // Local, rule-based terminal command suggestions (history + snippets).
    val terminalSuggestions: Boolean = true
)

// ------------------------------------------------------------------ Docker / Kubernetes

data class DockerContainer(
    val id: String,
    val name: String,
    val image: String,
    val status: String,
    val state: String,
    val ports: List<String> = emptyList(),
    val createdAt: Long = 0
)

data class DockerOperationResult(
    val command: String,
    val success: Boolean,
    val output: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class DockerImage(
    val id: String,
    val repository: String,
    val tag: String,
    val size: Long,
    val createdAt: Long = 0
)
