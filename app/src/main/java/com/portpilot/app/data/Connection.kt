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
    val iconRes: String? = null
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
    val timestamp: Long = System.currentTimeMillis()
) {
    val ramFreeMB: Long get() = ramTotalMB - ramUsedMB
    val diskFreeMB: Long get() = diskTotalMB - diskUsedMB
}

data class SftpFile(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val permissions: String = "",
    val owner: String = "",
    val group: String = "",
    val modifiedAt: Long = 0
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
    val isActive: Boolean = false
)
