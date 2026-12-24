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

/**
 * Verifies the server host key against the locally trusted record.
 *
 * - Matching record: accept.
 * - No record: reject and record a pending first-use confirmation.
 * - Different key: reject and record a pending changed-key warning.
 *
 * It never accepts an unknown or changed key silently.
 */
class SshHostKeyVerifier(
    private val connectionId: String,
    private val known: HostKeyRecord?
) : HostKeyVerifier {

    @Volatile
    var rejection: PendingHostKey? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val identity = HostKeys.identify(key)
        if (known != null &&
            known.keyType == identity.keyType &&
            known.fingerprint == identity.fingerprint
        ) {
            return true
        }

        rejection = PendingHostKey(
            connectionId = connectionId,
            host = hostname,
            port = port,
            keyType = identity.keyType,
            fingerprint = identity.fingerprint,
            knownFingerprint = known?.fingerprint
        )
        return false
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> =
        listOfNotNull(known?.keyType)
}
