package com.portpilot.app.data

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import javax.crypto.spec.SecretKeySpec

class CredentialCipherTest {

    /**
     * Deterministic software key standing in for the Android Keystore key. The
     * AndroidKeyStore provider only exists on a device, so on the JVM the
     * crypto core (AES-256-GCM, the `enc:v1:` wire format, tamper detection
     * and IV randomization) is exercised with this key instead. Production
     * behavior is unchanged: [CredentialCipher.keySource] is restored to the
     * Keystore source after every test.
     */
    private val softwareKey = SecretKeySpec(
        ByteArray(32) { ((it * 37 + 11) and 0xFF).toByte() },
        "AES"
    )

    @BeforeEach
    fun useSoftwareKey() {
        CredentialCipher.keySource = { softwareKey }
    }

    @AfterEach
    fun restoreKeystoreKey() {
        CredentialCipher.keySource = CredentialCipher.DEFAULT_KEY_SOURCE
    }

    @Test
    fun `encrypt and decrypt round trip`() {
        val plaintext = "super-secret-password"
        val encrypted = CredentialCipher.encrypt(plaintext)
        assertNotEquals(plaintext, encrypted)
        assertTrue(encrypted!!.startsWith("enc:v1:"))
        val decrypted = CredentialCipher.decrypt(encrypted)
        assertEquals(plaintext, decrypted)
    }

    @Test
    fun `null plaintext returns null`() {
        assertNull(CredentialCipher.encrypt(null))
        assertNull(CredentialCipher.encrypt(""))
    }

    @Test
    fun `null stored returns null`() {
        assertNull(CredentialCipher.decrypt(null))
        assertNull(CredentialCipher.decrypt(""))
    }

    @Test
    fun `plaintext without prefix is returned as-is`() {
        val plaintext = "some-plain-text"
        assertEquals(plaintext, CredentialCipher.decrypt(plaintext))
    }

    @Test
    fun `isEncrypted detects prefix`() {
        assertTrue(CredentialCipher.isEncrypted("enc:v1:abc"))
        assertFalse(CredentialCipher.isEncrypted("plain-text"))
        assertFalse(CredentialCipher.isEncrypted(null))
        assertFalse(CredentialCipher.isEncrypted(""))
    }

    @Test
    fun `tampered ciphertext returns null on decrypt`() {
        val encrypted = CredentialCipher.encrypt("test-data")!!
        // Tamper with the base64 payload deterministically: flip the first
        // base64 character to a different valid one. (replaceFirst("A","B")
        // was flaky — a random IV can produce a body with no 'A' at all.)
        val body = encrypted.substringAfter("enc:v1:")
        val flipped = "A" + body.substring(1).let { s ->
            if (body[0] != 'A') s else "B" + s.substring(1)
        }
        val tampered = "enc:v1:$flipped"
        val decrypted = CredentialCipher.decrypt(tampered)
        assertNull(decrypted)
    }

    @Test
    fun `different plaintexts produce different ciphertexts`() {
        val enc1 = CredentialCipher.encrypt("password1")!!
        val enc2 = CredentialCipher.encrypt("password2")!!
        assertNotEquals(enc1, enc2)
    }

    @Test
    fun `same plaintext produces different ciphertexts (randomized IV)`() {
        val enc1 = CredentialCipher.encrypt("same-password")!!
        val enc2 = CredentialCipher.encrypt("same-password")!!
        assertNotEquals(enc1, enc2, "Randomized encryption should produce different ciphertexts")
    }
}
