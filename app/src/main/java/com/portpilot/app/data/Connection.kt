package com.portpilot.app.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.portpilot.app.data.Connection.AuthMethod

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
    val createdAt: Long = System.currentTimeMillis()
) {
    enum class AuthMethod { PASSWORD, SSH_KEY }

    fun copy(
        id: String = this.id,
        name: String = this.name,
        host: String = this.host,
        port: Int = this.port,
        username: String = this.username,
        authMethod: AuthMethod = this.authMethod,
        password: String? = this.password,
        privateKey: String? = this.privateKey,
        keyFilePath: String? = this.keyFilePath,
        keyPassphrase: String? = this.keyPassphrase,
        isConnected: Boolean = this.isConnected,
        lastConnected: Long = this.lastConnected,
        createdAt: Long = this.createdAt
    ): Connection =
        Connection(
            id, name, host, port, username, authMethod,
            password, privateKey, keyFilePath, keyPassphrase,
            isConnected, lastConnected, createdAt
        )
}

data class ConnectionStatus(
    val connectionId: String,
    val isConnected: Boolean,
    val status: String,
    val errorMessage: String? = null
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
    val permissions: String,
    val owner: String,
    val group: String,
    val modifiedAt: Long
)

data class Tunnel(
    val id: String,
    val localPort: Int,
    val remoteHost: String,
    val remotePort: Int,
    val isActive: Boolean = false
)
