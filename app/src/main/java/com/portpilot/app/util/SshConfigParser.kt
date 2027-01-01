package com.portpilot.app.util

/**
 * Pure-Kotlin helpers for interoperability with classic OpenSSH / PuTTY setups.
 * No Android dependencies — fully unit-testable.
 */
object SshInterop {

    /**
     * True when the text looks like a PuTTY private key (`.ppk`), which sshj
     * can load directly when given a file path. PuTTY keys start with
     * `PuTTY-User-Key-File-2` or `PuTTY-User-Key-File-3` headers.
     */
    fun isPuttyPrivateKey(text: String): Boolean {
        val head = text.trimStart().lineSequence().firstOrNull()?.lowercase() ?: return false
        return head.startsWith("putty-user-key-file-2") ||
            head.startsWith("putty-user-key-file-3") ||
            head.startsWith("putty-user-key-file")
    }

    /** True for OpenSSH private key PEM bodies. */
    fun isOpenSshPrivateKey(text: String): Boolean {
        val head = text.trimStart().lineSequence().firstOrNull()?.trim() ?: return false
        return head.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----") ||
            head.startsWith("-----BEGIN RSA PRIVATE KEY-----") ||
            head.startsWith("-----BEGIN EC PRIVATE KEY-----") ||
            head.startsWith("-----BEGIN PRIVATE KEY-----") ||
            head.startsWith("-----BEGIN ENCRYPTED PRIVATE KEY-----")
    }
}

/** One literal (non-wildcard) host entry parsed from an OpenSSH config file. */
data class SshConfigHost(
    val alias: String,
    val hostName: String,
    val user: String?,
    val port: Int,
    val identityFile: String?
)

/**
 * Minimal OpenSSH `~/.ssh/config` parser. Only literal host patterns are
 * imported (wildcards `*`, `?` and negations `!` are skipped) because Port
 * Pilot connections point at concrete servers. Recognized directives per host:
 * HostName, User, Port, IdentityFile (first one wins). All other directives are
 * ignored. Returns hosts in file order.
 */
object SshConfigParser {

    private const val MAX_HOSTS = 200

    fun parse(configText: String): List<SshConfigHost> {
        val hosts = mutableListOf<SshConfigHost>()

        data class Pending(
            val aliases: List<String>,
            var hostName: String? = null,
            var user: String? = null,
            var port: Int = 22,
            var identityFile: String? = null
        )

        var pending: Pending? = null

        fun flush() {
            val current = pending ?: return
            pending = null
            current.aliases.forEach { alias ->
                if (hosts.size >= MAX_HOSTS) return@forEach
                hosts.add(
                    SshConfigHost(
                        alias = alias,
                        hostName = current.hostName ?: alias,
                        user = current.user?.takeIf { it.isNotBlank() },
                        port = current.port,
                        identityFile = current.identityFile
                    )
                )
            }
        }

        configText.lines().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            // "Key Value", "Key=Value" and leading "Keyword" are all valid forms.
            val normalized = line.replaceFirst('=', ' ')
            val parts = normalized.split(Regex("\\s+"), limit = 2)
            if (parts.isEmpty()) return@forEach
            val key = parts[0].lowercase()
            val value = parts.getOrNull(1)?.trim()?.removeSurrounding("\"") ?: ""

            when (key) {
                "host" -> {
                    flush()
                    val literalAliases = value.split(Regex("\\s+"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && it.none { ch -> ch == '*' || ch == '?' || ch == '!' } }
                    pending = if (literalAliases.isEmpty()) null else Pending(literalAliases)
                }
                "hostname" -> pending?.hostName = value
                "user" -> pending?.user = value
                "port" -> value.toIntOrNull()?.let { p ->
                    if (p in 1..65535) pending?.port = p
                }
                "identityfile" -> if (pending?.identityFile == null) pending?.identityFile = value
                else -> Unit // Match / ProxyJump / ForwardAgent / etc. are ignored
            }
        }
        flush()
        return hosts
    }
}
