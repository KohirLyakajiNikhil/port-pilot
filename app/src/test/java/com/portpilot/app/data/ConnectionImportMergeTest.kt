package com.portpilot.app.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectionImportMergeTest {

    private fun conn(id: String, name: String = id, host: String = "$id.example") = Connection(
        id = id,
        name = name,
        host = host,
        port = 22,
        username = "user",
        authMethod = Connection.AuthMethod.SSH_KEY,
        password = "secret-password",
        privateKey = "-----BEGIN KEY-----",
        keyPassphrase = "passphrase",
        keyFilePath = "/keys/id_ed25519",
        jumpPassword = "jump-secret",
        jumpPrivateKey = "jump-key",
        jumpKeyPassphrase = "jump-pass",
        proxyPassword = "proxy-secret",
        isConnected = true,
        lastConnected = 123456789L
    )

    @Test
    fun `importing two connections keeps both`() {
        val (merged, imported) = ConnectionRepository.mergeImportedConnections(
            existing = emptyList(),
            incoming = listOf(conn("a"), conn("b"))
        )
        assertEquals(2, imported)
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `importing into existing list preserves existing and adds all new`() {
        val existing = listOf(conn("existing"))
        val (merged, imported) = ConnectionRepository.mergeImportedConnections(
            existing = existing,
            incoming = listOf(conn("new-1"), conn("new-2"))
        )
        assertEquals(2, imported)
        assertEquals(listOf("existing", "new-1", "new-2"), merged.map { it.id })
    }

    @Test
    fun `duplicate ids get fresh ids and all entries survive`() {
        var counter = 0
        val existing = listOf(conn("dup"))
        val (merged, imported) = ConnectionRepository.mergeImportedConnections(
            existing = existing,
            incoming = listOf(conn("dup", name = "first"), conn("dup", name = "second")),
            generateId = { "generated-${++counter}" }
        )
        assertEquals(2, imported)
        assertEquals(3, merged.size)
        assertEquals(listOf("dup", "generated-1", "generated-2"), merged.map { it.id })
        assertEquals(listOf("first", "second"), merged.drop(1).map { it.name })
    }

    @Test
    fun `imported connections are sanitized`() {
        val (merged, _) = ConnectionRepository.mergeImportedConnections(
            existing = emptyList(),
            incoming = listOf(conn("a"))
        )
        val imported = merged.single()
        assertNull(imported.password)
        assertNull(imported.privateKey)
        assertNull(imported.keyPassphrase)
        assertNull(imported.jumpPassword)
        assertNull(imported.jumpPrivateKey)
        assertNull(imported.jumpKeyPassphrase)
        assertNull(imported.proxyPassword)
        assertEquals("/keys/id_ed25519", imported.keyFilePath)
        assertFalse(imported.isConnected)
        assertEquals(0L, imported.lastConnected)
        assertTrue(imported.name == "a")
    }
}
