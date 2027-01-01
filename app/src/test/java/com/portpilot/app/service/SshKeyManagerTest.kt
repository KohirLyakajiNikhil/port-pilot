package com.portpilot.app.service

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SshKeyManagerTest {

    private fun assertValidPemShape(pem: String) {
        assertTrue(pem.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----\n"))
        assertTrue(pem.endsWith("\n-----END OPENSSH PRIVATE KEY-----\n"))
        val body = pem
            .removePrefix("-----BEGIN OPENSSH PRIVATE KEY-----\n")
            .removeSuffix("\n-----END OPENSSH PRIVATE KEY-----\n")
        assertTrue(body.lines().all { it.length <= 72 && it.none(Char::isWhitespace) })
        // openssh-key-v1 magic must decode at the start of the blob
        val decoded = java.util.Base64.getDecoder().decode(body.replace("\n", ""))
        assertEquals(
            "openssh-key-v1\u0000",
            String(decoded.copyOfRange(0, 15), Charsets.US_ASCII)
        )
    }

    @Test
    fun `unencrypted key parses with sshj and public key matches`() {
        val key = SshKeyGenerator.generate(comment = "port-pilot test", passphrase = "")
        assertValidPemShape(key.privateKeyPem)
        assertFalse(key.encrypted)

        val client = SSHClient()
        val provider = client.loadKeys(key.privateKeyPem, null, null)
        assertEquals("ssh-ed25519", provider.type.toString())

        // The public key line must decode to the same SSH wire blob sshj
        // derives from the private key.
        val lineBlob = java.util.Base64.getDecoder()
            .decode(key.publicKeyOpenSsh.split(" ")[1])
        val providerBlob = net.schmizz.sshj.common.Buffer.PlainBuffer()
            .putPublicKey(provider.public).getCompactData()
        assertTrue(lineBlob.contentEquals(providerBlob))
        assertTrue(key.publicKeyOpenSsh.startsWith("ssh-ed25519 "))
        assertTrue(key.publicKeyOpenSsh.endsWith(" port-pilot test"))
    }

    @Test
    fun `encrypted key parses with the correct passphrase`() {
        val passphrase = "correct horse battery staple"
        val key = SshKeyGenerator.generate(comment = "enc", passphrase = passphrase)
        assertValidPemShape(key.privateKeyPem)
        assertTrue(key.encrypted)

        val client = SSHClient()
        val provider = client.loadKeys(
            key.privateKeyPem,
            null,
            PasswordUtils.createOneOff(passphrase.toCharArray())
        )
        assertEquals("ssh-ed25519", provider.type.toString())
        val lineBlob = java.util.Base64.getDecoder()
            .decode(key.publicKeyOpenSsh.split(" ")[1])
        val providerBlob = net.schmizz.sshj.common.Buffer.PlainBuffer()
            .putPublicKey(provider.public).getCompactData()
        assertTrue(lineBlob.contentEquals(providerBlob))
    }

    @Test
    fun `encrypted key rejects a wrong passphrase`() {
        val key = SshKeyGenerator.generate(comment = "enc", passphrase = "right-passphrase")
        val client = SSHClient()
        val provider = client.loadKeys(
            key.privateKeyPem,
            null,
            PasswordUtils.createOneOff("wrong-passphrase".toCharArray())
        )
        // sshj defers decryption: the failure surfaces when the private key is
        // actually read.
        assertThrows(Exception::class.java) { provider.private }
    }

    @Test
    fun `generation is randomized`() {
        val first = SshKeyGenerator.generate(comment = "a")
        val second = SshKeyGenerator.generate(comment = "a")
        assertNotEquals(first.privateKeyPem, second.privateKeyPem)
        assertNotEquals(first.publicKeyOpenSsh, second.publicKeyOpenSsh)
        assertNotEquals(first.fingerprint, second.fingerprint)
    }

    @Test
    fun `fingerprint is OpenSSH SHA-256 format`() {
        val key = SshKeyGenerator.generate()
        assertTrue(key.fingerprint.startsWith("SHA256:"))
        val digest = key.fingerprint.removePrefix("SHA256:")
        assertEquals(43, digest.length)
        assertFalse(digest.contains('='))
        assertTrue(digest.all { it.isLetterOrDigit() || it == '/' || it == '+' })
    }

    @Test
    fun `comment is sanitized and preserved`() {
        val key = SshKeyGenerator.generate(comment = "  multi\nword \t comment  ")
        assertTrue(key.publicKeyOpenSsh.endsWith(" multi word comment"))
        // comment embedded in the private key section survives parsing
        val client = SSHClient()
        val provider = client.loadKeys(key.privateKeyPem, null, null)
        assertNotNull(provider)
    }

    @Test
    fun `blank comment produces two-field public key line`() {
        val key = SshKeyGenerator.generate(comment = "")
        assertEquals(2, key.publicKeyOpenSsh.split(" ").size)
    }
}
