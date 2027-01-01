package com.portpilot.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts SSH secrets at rest with an AES-256-GCM key held in Android
 * Keystore. The key never leaves the Keystore / TEE and is not backed up.
 *
 * Stored format: `enc:v1:<base64(iv || ciphertext+tag)>`.
 * Values without the prefix are legacy plaintext from v1.0.0 and are migrated
 * by [ConnectionRepository] on the next load/save.
 */
object CredentialCipher {

    const val PREFIX = "enc:v1:"
    private const val KEY_ALIAS = "port_pilot_credentials_v1"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    /** Default key source: the non-exportable Android Keystore key. */
    internal val DEFAULT_KEY_SOURCE: () -> SecretKey = ::getOrCreateKey

    /**
     * Supplies the AES-256 key for [encrypt]/[decrypt]. Production always uses
     * [DEFAULT_KEY_SOURCE]; JVM unit tests inject a software key because the
     * Android Keystore provider only exists on a device (see
     * CredentialCipherTest). Only tests should ever assign this.
     */
    @Volatile
    internal var keySource: () -> SecretKey = DEFAULT_KEY_SOURCE

    fun isEncrypted(value: String?): Boolean = value?.startsWith(PREFIX) == true

    fun encrypt(plaintext: String?): String? {
        if (plaintext.isNullOrEmpty()) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keySource())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, packed, 0, iv.size)
        System.arraycopy(ciphertext, 0, packed, iv.size, ciphertext.size)
        // java.util.Base64 (available since minSdk 26) keeps this class fully
        // JVM-testable; output is standard padded base64 without line breaks,
        // identical to android.util.Base64 NO_WRAP.
        return PREFIX + Base64.getEncoder().encodeToString(packed)
    }

    /**
     * Returns null when a value cannot be decrypted (for example after a
     * backup restore onto a device that does not own the Keystore key). The
     * user must re-enter that credential; we never fail back to plaintext.
     */
    fun decrypt(stored: String?): String? {
        if (stored.isNullOrEmpty()) return null
        if (!isEncrypted(stored)) return stored

        return runCatching {
            val packed = Base64.getDecoder().decode(stored.removePrefix(PREFIX))
            require(packed.size > IV_BYTES) { "Invalid encrypted credential" }
            val iv = packed.copyOfRange(0, IV_BYTES)
            val ciphertext = packed.copyOfRange(IV_BYTES, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keySource(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
