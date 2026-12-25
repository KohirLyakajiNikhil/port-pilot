package com.portpilot.app.service

import com.portpilot.app.data.HostKeyRecord
import com.portpilot.app.data.PendingHostKey
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64

data class HostKeyIdentity(
    val keyType: String,
    val fingerprint: String
)

object HostKeys {
    /**
     * Computes the standard OpenSSH `SHA256:<base64>` fingerprint of a public
     * key. This matches `ssh-keygen -lf` output (without the trailing comment).
     */
    fun identify(key: PublicKey): HostKeyIdentity {
        val keyType = runCatching { KeyType.fromKey(key).toString() }.getOrDefault(key.algorithm)
        val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
        val digest = MessageDigest.getInstance("SHA-256").digest(blob)
        val fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        return HostKeyIdentity(keyType, fingerprint)
    }
}

object HostKeyMode {
    const val ASK = "Ask on first connect"
    const val ACCEPT = "Always accept"
    const val REJECT = "Always reject"
}

/**
 * Verifies the server host key against the locally trusted record.
 *
 * - Matching record: accept.
 * - Ask mode (default): reject unknown/changed keys and record a pending first-use confirmation.
 * - Always accept: accept and record the key so it is persisted after a successful connect.
 * - Always reject: reject unknown/changed keys without prompting.
 */
class SshHostKeyVerifier(
    private val connectionId: String,
    private val known: HostKeyRecord?,
    private val mode: String = HostKeyMode.ASK
) : HostKeyVerifier {

    /** Pending prompt for Ask mode. */
    @Volatile
    var rejection: PendingHostKey? = null
        private set

    /** Key accepted under Always accept; persisted after a successful connect. */
    @Volatile
    var autoAccepted: PendingHostKey? = null
        private set

    /** Unknown/changed key rejected under Always reject (no prompt). */
    @Volatile
    var policyBlocked: PendingHostKey? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val identity = HostKeys.identify(key)
        if (known != null &&
            known.keyType == identity.keyType &&
            known.fingerprint == identity.fingerprint
        ) {
            return true
        }

        val pending = PendingHostKey(
            connectionId = connectionId,
            host = hostname,
            port = port,
            keyType = identity.keyType,
            fingerprint = identity.fingerprint,
            knownFingerprint = known?.fingerprint
        )
        return when (mode) {
            HostKeyMode.ACCEPT -> {
                autoAccepted = pending
                true
            }
            HostKeyMode.REJECT -> {
                policyBlocked = pending
                false
            }
            else -> {
                rejection = pending
                false
            }
        }
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> =
        listOfNotNull(known?.keyType)
}
