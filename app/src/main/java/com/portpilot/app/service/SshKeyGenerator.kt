package com.portpilot.app.service

import com.hierynomus.sshj.userauth.keyprovider.bcrypt.BCrypt
import org.bouncycastle.crypto.AsymmetricCipherKeyPair
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class GeneratedSshKey(
    val algorithm: String,
    val privateKeyPem: String,
    val publicKeyOpenSsh: String,
    val fingerprint: String,
    val encrypted: Boolean
)

/**
 * Generates Ed25519 SSH key pairs entirely on-device in OpenSSH private key
 * format (openssh-key-v1), optionally encrypted with a passphrase using
 * bcrypt_pbkdf + AES-256-CTR — the same format `ssh-keygen -t ed25519` writes
 * and sshj reads.
 */
object SshKeyGenerator {

    private const val KEY_TYPE = "ssh-ed25519"
    private const val PEM_HEADER = "-----BEGIN OPENSSH PRIVATE KEY-----"
    private const val PEM_FOOTER = "-----END OPENSSH PRIVATE KEY-----"
    private const val BCRYPT_ROUNDS = 16
    private const val SALT_BYTES = 16
    private const val AES_KEY_BYTES = 32
    private const val AES_IV_BYTES = 16
    private const val AES_BLOCK_BYTES = 16

    /**
     * Generates a new Ed25519 key pair. [comment] is appended to the public key
     * line (and embedded in the private key comment field). A non-blank
     * [passphrase] encrypts the private key.
     */
    fun generate(
        comment: String = "",
        passphrase: String = "",
        random: SecureRandom = SecureRandom()
    ): GeneratedSshKey {
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(random))
        val keyPair = generator.generateKeyPair()

        val publicBlob = OpenSSHPublicKeyUtil.encodePublicKey(keyPair.public)
        val publicRaw = (keyPair.public as Ed25519PublicKeyParameters).encoded
        val seed = (keyPair.private as Ed25519PrivateKeyParameters).encoded
        val privateRaw = ByteArray(64).also {
            System.arraycopy(seed, 0, it, 0, 32)
            System.arraycopy(publicRaw, 0, it, 32, 32)
        }

        val safeComment = sanitizeComment(comment)
        val privatePem = if (passphrase.isBlank()) {
            encodeUnencrypted(keyPair, safeComment)
        } else {
            encodeEncrypted(publicBlob, publicRaw, privateRaw, safeComment, passphrase, random)
        }
        val publicLine = buildString {
            append(KEY_TYPE)
            append(' ')
            append(Base64.getEncoder().encodeToString(publicBlob))
            if (safeComment.isNotEmpty()) {
                append(' ')
                append(safeComment)
            }
        }

        return GeneratedSshKey(
            algorithm = "Ed25519",
            privateKeyPem = privatePem,
            publicKeyOpenSsh = publicLine,
            fingerprint = fingerprint(publicBlob),
            encrypted = passphrase.isNotBlank()
        )
    }

    /** SHA-256 fingerprint of the SSH wire-format public key, e.g. SHA256:abc... */
    fun fingerprint(publicKeyBlob: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBlob)
        return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    private fun sanitizeComment(comment: String): String =
        comment.replace(Regex("\\s+"), " ").trim().take(120)

    private fun encodeUnencrypted(keyPair: AsymmetricCipherKeyPair, comment: String): String {
        // BouncyCastle writes openssh-key-v1 without a comment; build the
        // section ourselves so the comment is preserved and the format is
        // identical to the encrypted path.
        val privateSection = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                val check = SecureRandom().nextInt()
                out.writeInt(check)
                out.writeInt(check)
                writeString(out, KEY_TYPE)
                writeString(out, (keyPair.public as Ed25519PublicKeyParameters).encoded)
                val privateRaw = ByteArray(64)
                System.arraycopy((keyPair.private as Ed25519PrivateKeyParameters).encoded, 0, privateRaw, 0, 32)
                System.arraycopy((keyPair.public as Ed25519PublicKeyParameters).encoded, 0, privateRaw, 32, 32)
                writeString(out, privateRaw)
                writeString(out, comment)
                val pad = AES_BLOCK_BYTES - (bytes.size() % AES_BLOCK_BYTES)
                for (i in 1..pad) out.write(i)
            }
            bytes.toByteArray()
        }
        val publicBlob = OpenSSHPublicKeyUtil.encodePublicKey(keyPair.public)
        val blob = encodeContainer("none", "none", ByteArray(0), publicBlob, privateSection)
        return pemEncode(blob)
    }

    private fun encodeEncrypted(
        publicBlob: ByteArray,
        publicRaw: ByteArray,
        privateRaw: ByteArray,
        comment: String,
        passphrase: String,
        random: SecureRandom
    ): String {
        val sectionBytes = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                val check = random.nextInt()
                out.writeInt(check)
                out.writeInt(check)
                writeString(out, KEY_TYPE)
                writeString(out, publicRaw)
                writeString(out, privateRaw)
                writeString(out, comment)
                val pad = AES_BLOCK_BYTES - (bytes.size() % AES_BLOCK_BYTES)
                for (i in 1..pad) out.write(i)
            }
            bytes.toByteArray()
        }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val derived = ByteArray(AES_KEY_BYTES + AES_IV_BYTES)
        BCrypt().pbkdf(
            passphrase.toByteArray(StandardCharsets.UTF_8),
            salt,
            BCRYPT_ROUNDS,
            derived
        )
        val key = derived.copyOfRange(0, AES_KEY_BYTES)
        val iv = derived.copyOfRange(AES_KEY_BYTES, AES_KEY_BYTES + AES_IV_BYTES)
        val encrypted = try {
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(sectionBytes)
        } finally {
            derived.fill(0)
        }

        val kdfOptions = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                writeString(out, salt)
                out.writeInt(BCRYPT_ROUNDS)
            }
            bytes.toByteArray()
        }
        val blob = encodeContainer("aes256-ctr", "bcrypt", kdfOptions, publicBlob, encrypted)
        return pemEncode(blob)
    }

    private fun encodeContainer(
        cipherName: String,
        kdfName: String,
        kdfOptions: ByteArray,
        publicBlob: ByteArray,
        privateSection: ByteArray
    ): ByteArray {
        return ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                out.write("openssh-key-v1\u0000".toByteArray(StandardCharsets.US_ASCII))
                writeString(out, cipherName)
                writeString(out, kdfName)
                writeString(out, kdfOptions)
                out.writeInt(1)
                writeString(out, publicBlob)
                writeString(out, privateSection)
            }
            bytes.toByteArray()
        }
    }

    private fun writeString(out: DataOutputStream, value: String) {
        writeString(out, value.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeString(out: DataOutputStream, value: ByteArray) {
        out.writeInt(value.size)
        out.write(value)
    }

    private fun pemEncode(blob: ByteArray): String {
        val base64 = Base64.getEncoder().encodeToString(blob)
        return buildString {
            append(PEM_HEADER).append('\n')
            var i = 0
            while (i < base64.length) {
                val end = minOf(i + 70, base64.length)
                append(base64, i, end).append('\n')
                i = end
            }
            append(PEM_FOOTER).append('\n')
        }
    }
}
