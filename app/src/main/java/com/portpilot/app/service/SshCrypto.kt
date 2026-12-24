package com.portpilot.app.service

import net.schmizz.sshj.common.SecurityUtils
import java.security.KeyPairGenerator
import java.security.Provider
import java.security.Security
import javax.crypto.KeyAgreement

/**
 * Makes sshj use the BouncyCastle bundled in this APK instead of Android's old
 * platform "BC" provider.
 *
 * Android already owns the provider name "BC" with a stripped-down, legacy
 * provider that has no X25519 / Ed25519 support. sshj registers its bundled
 * BouncyCastle under the same name, loses the name collision, and then pins
 * itself to "BC" — so the first X25519 handshake fails with
 * `no such algorithm: X25519 for provider BC`.
 *
 * We avoid touching the platform provider. Instead the bundled provider is
 * copied into a uniquely named provider appended to the end of the provider
 * list, then sshj is pinned to that name. sshj's own registration is skipped
 * because a provider name is already configured.
 */
object SshCrypto {

    const val PROVIDER_NAME = "PortPilotBC"

    private const val BUNDLED_PROVIDER = "org.bouncycastle.jce.provider.BouncyCastleProvider"

    private val REQUIRED = listOf(
        Requirement("KeyPairGenerator", "X25519"),
        Requirement("KeyAgreement", "X25519"),
        Requirement("KeyFactory", "X25519"),
        Requirement("Signature", "Ed25519"),
        Requirement("KeyFactory", "Ed25519"),
        Requirement("KeyFactory", "ECDSA"),
        Requirement("Signature", "SHA256withECDSA"),
        Requirement("KeyFactory", "RSA"),
        Requirement("Signature", "SHA256withRSA"),
        Requirement("Signature", "SHA1withRSA"),
        Requirement("MessageDigest", "SHA-256"),
        Requirement("MessageDigest", "SHA-1"),
        Requirement("MessageDigest", "MD5"),
        Requirement("Mac", "HmacSHA256")
    )

    sealed interface Status {
        data class Ready(val providerName: String) : Status
        data class Unavailable(val reason: String) : Status
    }

    @Volatile
    private var cachedFailure: Status.Unavailable? = null

    /**
     * Must be called before constructing any sshj object (DefaultConfig checks
     * ciphers/providers while it is being built).
     */
    fun ensureReady(): Status = synchronized(this) {
        cachedFailure?.let { return it }

        try {
            val existing = Security.getProvider(PROVIDER_NAME)
            if (existing != null) {
                return verifyAndPin(existing) ?: unavailable("$PROVIDER_NAME is installed but incomplete")
            }

            val delegate = Class.forName(BUNDLED_PROVIDER)
                .getDeclaredConstructor()
                .newInstance() as Provider
            val renamed = RenamedProvider(PROVIDER_NAME, delegate)

            val missing = REQUIRED.filter { renamed.getService(it.type, it.algorithm) == null }
            if (missing.isNotEmpty()) {
                return unavailable("bundled provider is missing ${missing.joinToString(", ")}")
            }

            if (Security.addProvider(renamed) < 0) {
                return unavailable("provider name $PROVIDER_NAME is already registered")
            }

            val result = verifyAndPin(renamed)
            if (result == null) {
                runCatching { Security.removeProvider(PROVIDER_NAME) }
                unavailable("$PROVIDER_NAME did not pass the X25519 self-check")
            } else {
                result
            }
        } catch (e: Exception) {
            unavailable("could not install bundled BouncyCastle: ${e.javaClass.simpleName}")
        } catch (e: LinkageError) {
            unavailable("could not install bundled BouncyCastle: ${e.javaClass.simpleName}")
        }
    }

    private fun verifyAndPin(provider: Provider): Status.Ready? {
        if (REQUIRED.any { provider.getService(it.type, it.algorithm) == null }) return null

        val secret = runCatching {
            val local = KeyPairGenerator.getInstance("X25519", provider).generateKeyPair()
            val peer = KeyPairGenerator.getInstance("X25519", provider).generateKeyPair()
            KeyAgreement.getInstance("X25519", provider).run {
                init(local.private)
                doPhase(peer.public, true)
                generateSecret()
            }
        }.getOrNull()

        if (secret == null || secret.isEmpty()) return null

        SecurityUtils.setSecurityProvider(PROVIDER_NAME)
        return Status.Ready(PROVIDER_NAME)
    }

    private fun unavailable(detail: String): Status.Unavailable {
        val result = Status.Unavailable(detail)
        cachedFailure = result
        return result
    }

    private data class Requirement(val type: String, val algorithm: String) {
        override fun toString(): String = "$type.$algorithm"
    }

    /**
     * A provider wrapping the bundled BouncyCastle under a name Android does
     * not already use. The platform "BC" provider stays untouched.
     */
    @Suppress("DEPRECATION")
    private class RenamedProvider(name: String, delegate: Provider) : Provider(
        name,
        1.0,
        "Port Pilot bundled BouncyCastle"
    ) {
        init {
            putAll(delegate)
        }
    }
}
