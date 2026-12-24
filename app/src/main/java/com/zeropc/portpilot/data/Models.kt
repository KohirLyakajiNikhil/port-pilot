package com.zeropc.portpilot.data

import java.util.UUID

enum class AuthType { PASSWORD, KEY }

enum class TunnelType { LOCAL, REMOTE, DYNAMIC }

data class SshHost(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    val authType: AuthType = AuthType.PASSWORD,
    val password: String = "",
    val privateKey: String = "",
    val passphrase: String = "",
    val keySource: String = "",
) {
    val displayName: String get() = name.ifBlank { host.ifBlank { "New host" } }
    val address: String get() = "$username@$host:$port"
}

data class TunnelRule(
    val id: String = UUID.randomUUID().toString(),
    val hostId: String = "",
    val type: TunnelType = TunnelType.LOCAL,
    /** LOCAL/DYNAMIC: address to bind on the phone. REMOTE: address to bind on the server. */
    val bindHost: String = "127.0.0.1",
    /** LOCAL/DYNAMIC: port on the phone. REMOTE: port on the server. */
    val bindPort: Int = 8080,
    /** LOCAL: host reachable from the server. REMOTE: host reachable from the phone. */
    val targetHost: String = "127.0.0.1",
    /** LOCAL/REMOTE: target port. */
    val targetPort: Int = 80,
    val autoStart: Boolean = false,
) {
    fun summary(): String = when (type) {
        TunnelType.LOCAL -> "$bindHost:$bindPort → $targetHost:$targetPort (via server)"
        TunnelType.REMOTE -> "server $bindHost:$bindPort → $targetHost:$targetPort (this phone)"
        TunnelType.DYNAMIC -> "SOCKS5 proxy on $bindHost:$bindPort"
    }

    fun title(): String = when (type) {
        TunnelType.LOCAL -> "Local forward  -L $bindPort:$targetHost:$targetPort"
        TunnelType.REMOTE -> "Remote forward  -R $bindPort:$targetHost:$targetPort"
        TunnelType.DYNAMIC -> "Dynamic SOCKS5  -D $bindPort"
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }
