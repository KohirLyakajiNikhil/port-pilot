package com.portpilot.app.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SshInteropTest {

    @Test
    fun `detects PuTTY ppk headers`() {
        assertTrue(SshInterop.isPuttyPrivateKey("PuTTY-User-Key-File-3: Ed25519\nEncryption: none\n"))
        assertTrue(SshInterop.isPuttyPrivateKey("PuTTY-User-Key-File-2: ssh-rsa\nEncryption: aes256-cbc\n"))
        assertTrue(SshInterop.isPuttyPrivateKey("putty-user-key-file: ssh-rsa\n"))
        assertFalse(SshInterop.isPuttyPrivateKey("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertFalse(SshInterop.isPuttyPrivateKey(""))
    }

    @Test
    fun `detects OpenSSH and PEM headers`() {
        assertTrue(SshInterop.isOpenSshPrivateKey("-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk="))
        assertTrue(SshInterop.isOpenSshPrivateKey("  -----BEGIN RSA PRIVATE KEY-----"))
        assertTrue(SshInterop.isOpenSshPrivateKey("-----BEGIN EC PRIVATE KEY-----"))
        assertTrue(SshInterop.isOpenSshPrivateKey("-----BEGIN PRIVATE KEY-----"))
        assertFalse(SshInterop.isOpenSshPrivateKey("PuTTY-User-Key-File-2: ssh-rsa"))
        assertFalse(SshInterop.isOpenSshPrivateKey("not a key"))
    }

    @Test
    fun `parses simple host entries`() {
        val config = """
            Host web
              HostName web.example.com
              User deploy
              Port 2222
              IdentityFile ~/.ssh/web_key
        """.trimIndent()
        val hosts = SshConfigParser.parse(config)
        assertEquals(1, hosts.size)
        val host = hosts[0]
        assertEquals("web", host.alias)
        assertEquals("web.example.com", host.hostName)
        assertEquals("deploy", host.user)
        assertEquals(2222, host.port)
        assertEquals("~/.ssh/web_key", host.identityFile)
    }

    @Test
    fun `hostname falls back to alias when missing`() {
        val hosts = SshConfigParser.parse("Host bare\n  User root\n")
        assertEquals(1, hosts.size)
        assertEquals("bare", hosts[0].hostName)
        assertEquals("root", hosts[0].user)
        assertEquals(22, hosts[0].port)
        assertNull(hosts[0].identityFile)
    }

    @Test
    fun `wildcard and negated patterns are skipped`() {
        val config = """
            Host *
              User fallback
              ServerAliveInterval 60

            Host prod-*
              User prod

            Host !secret web db
              User literal
        """.trimIndent()
        val hosts = SshConfigParser.parse(config)
        assertEquals(2, hosts.size)
        assertEquals(listOf("web", "db"), hosts.map { it.alias })
        assertEquals("literal", hosts[0].user)
    }

    @Test
    fun `multiple aliases share directives`() {
        val config = """
            Host alpha beta
              HostName shared.example.com
              Port 2200
        """.trimIndent()
        val hosts = SshConfigParser.parse(config)
        assertEquals(2, hosts.size)
        hosts.forEach {
            assertEquals("shared.example.com", it.hostName)
            assertEquals(2200, it.port)
        }
    }

    @Test
    fun `comments blank lines and case-insensitive keywords`() {
        val config = """
            # full-line comment
            HOST case-insensitive
            hostname Case.Example.COM

            PORT 22   ; no inline comments expected — 22 stays valid
        """.trimIndent()
        val hosts = SshConfigParser.parse(config)
        assertEquals(1, hosts.size)
        assertEquals("Case.Example.COM", hosts[0].hostName)
    }

    @Test
    fun `invalid port falls back to 22`() {
        val hosts = SshConfigParser.parse("Host weird\n  Port not-a-number\n")
        assertEquals(22, hosts[0].port)
    }

    @Test
    fun `empty config yields no hosts`() {
        assertTrue(SshConfigParser.parse("").isEmpty())
        assertTrue(SshConfigParser.parse("# only comments\n\n").isEmpty())
    }

    @Test
    fun `other directives are ignored without breaking parsing`() {
        val config = """
            Host gw
              HostName gw.example.com
              ProxyJump none
              ForwardAgent yes
              User ops
        """.trimIndent()
        val hosts = SshConfigParser.parse(config)
        assertEquals(1, hosts.size)
        assertEquals("ops", hosts[0].user)
    }
}
