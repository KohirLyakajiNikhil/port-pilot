package com.portpilot.app.data

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue

class ConnectionTest {

    @Test
    fun `connection copy preserves all fields`() {
        val original = Connection(
            id = "conn-1",
            name = "My Server",
            host = "192.168.1.100",
            port = 2222,
            username = "admin",
            authMethod = Connection.AuthMethod.SSH_KEY,
            privateKey = "-----BEGIN KEY-----",
            keyPassphrase = "pass",
            group = "Production",
            tags = listOf("web", "db"),
            isFavorite = true,
            autoReconnect = true,
            maxReconnectAttempts = 10,
            reconnectDelaySeconds = 30
        )
        val copy = original.copy(name = "Updated Name")
        assertEquals("Updated Name", copy.name)
        assertEquals("192.168.1.100", copy.host)
        assertEquals(2222, copy.port)
        assertEquals("admin", copy.username)
        assertEquals(Connection.AuthMethod.SSH_KEY, copy.authMethod)
        assertEquals("Production", copy.group)
        assertEquals(listOf("web", "db"), copy.tags)
        assertTrue(copy.isFavorite)
        assertTrue(copy.autoReconnect)
        assertEquals(10, copy.maxReconnectAttempts)
        assertEquals(30, copy.reconnectDelaySeconds)
    }

    @Test
    fun `connection default values`() {
        val conn = Connection(
            id = "c1",
            name = "Test",
            host = "localhost",
            port = 22,
            username = "root",
            authMethod = Connection.AuthMethod.PASSWORD
        )
        assertEquals("Default", conn.group)
        assertEquals(emptyList<String>(), conn.tags)
        assertFalse(conn.isFavorite)
        assertEquals(15, conn.connectTimeoutSeconds)
        assertEquals(30, conn.keepAliveSeconds)
        assertFalse(conn.autoReconnect)
        assertEquals(5, conn.maxReconnectAttempts)
        assertEquals(10, conn.reconnectDelaySeconds)
        assertFalse(conn.compression)
        assertEquals(6, conn.compressionLevel)
        assertFalse(conn.isConnected)
        assertNull(conn.startupCommand)
    }

    @Test
    fun `connection startup command is preserved and copied`() {
        val original = Connection(
            id = "c2",
            name = "Server",
            host = "example.com",
            port = 22,
            username = "root",
            authMethod = Connection.AuthMethod.PASSWORD,
            startupCommand = "cd /var/www && tmux attach"
        )
        assertEquals("cd /var/www && tmux attach", original.startupCommand)
        assertEquals("cd /var/www && tmux attach", original.copy(name = "Renamed").startupCommand)
        assertNull(original.copy(startupCommand = null).startupCommand)
    }

    @Test
    fun `settings keep screen on defaults off and copies`() {
        val settings = AppSettings()
        assertFalse(settings.keepScreenOn)
        assertTrue(settings.copy(keepScreenOn = true).keepScreenOn)
    }

    @Test
    fun `settings terminal color scheme defaults to classic and copies`() {
        val settings = AppSettings()
        assertEquals("Classic Black", settings.terminalColorScheme)
        assertEquals("Dracula", settings.copy(terminalColorScheme = "Dracula").terminalColorScheme)
    }

    @Test
    fun `pendingHostKey isChanged reflects known fingerprint`() {
        val pending = PendingHostKey(
            connectionId = "c1",
            host = "192.168.1.1",
            port = 22,
            keyType = "ssh-ed25519",
            fingerprint = "SHA256:abc123"
        )
        assertFalse(pending.isChanged)

        val changed = PendingHostKey(
            connectionId = "c1",
            host = "192.168.1.1",
            port = 22,
            keyType = "ssh-ed25519",
            fingerprint = "SHA256:new456",
            knownFingerprint = "SHA256:old789"
        )
        assertTrue(changed.isChanged)
    }

    @Test
    fun `backupResult sealed class subtypes`() {
        val success: BackupResult = BackupResult.Success("Backup created")
        val error: BackupResult = BackupResult.Error("Failed")
        val inProgress: BackupResult = BackupResult.InProgress

        assertEquals("Backup created", (success as BackupResult.Success).message)
        assertEquals("Failed", (error as BackupResult.Error).message)
        assertEquals(BackupResult.InProgress, inProgress)
    }

    @Test
    fun `sftpFile equality and defaults`() {
        val file = SftpFile(
            name = "test.txt",
            path = "/home/user/test.txt",
            isDirectory = false,
            size = 1024
        )
        assertEquals("test.txt", file.name)
        assertFalse(file.isDirectory)
        assertEquals(1024L, file.size)
        assertEquals("", file.permissions)
        assertEquals("", file.owner)
        assertEquals("", file.group)
        assertEquals(0L, file.modifiedAt)
        assertNull(file.symlinkTarget)

        val dir = SftpFile(
            name = "docs",
            path = "/home/user/docs",
            isDirectory = true,
            size = 4096
        )
        assertTrue(dir.isDirectory)
    }

    @Test
    fun `tunnel equality and defaults`() {
        val tunnel = Tunnel(
            id = "t1",
            localPort = 8080,
            remoteHost = "127.0.0.1",
            remotePort = 80
        )
        assertEquals(8080, tunnel.localPort)
        assertEquals("127.0.0.1", tunnel.remoteHost)
        assertEquals(80, tunnel.remotePort)
        assertFalse(tunnel.isActive)
        assertEquals(Tunnel.TunnelType.LOCAL, tunnel.type)
    }

    @Test
    fun `snippet variable replacement`() {
        val snippet = Snippet(
            id = "s1",
            name = "Check disk",
            command = "df -h {{mount}}",
            category = "System",
            variables = listOf("mount")
        )
        var command = snippet.command
        command = command.replace("{{mount}}", "/var")
        assertEquals("df -h /var", command)
    }

    @Test
    fun `multiServerResult success and failure`() {
        val success = MultiServerResult(
            serverId = "s1",
            serverName = "Server 1",
            command = "uptime",
            output = "up 5 days",
            exitCode = 0,
            success = true
        )
        assertTrue(success.success)
        assertEquals(0, success.exitCode)

        val failure = MultiServerResult(
            serverId = "s2",
            serverName = "Server 2",
            command = "uptime",
            output = "Connection failed",
            exitCode = 255,
            success = false
        )
        assertFalse(failure.success)
        assertEquals(255, failure.exitCode)
    }

    @Test
    fun `sftpUiState defaults`() {
        val state = SftpUiState()
        assertEquals("/", state.path)
        assertTrue(state.files.isEmpty())
        assertFalse(state.isLoading)
        assertNull(state.error)

        val withError = SftpUiState(path = "/tmp", error = "Permission denied")
        assertEquals("/tmp", withError.path)
        assertEquals("Permission denied", withError.error)
    }

    @Test
    fun `transferItem status enum`() {
        val item = TransferItem(
            id = "x1",
            fileName = "backup.tar.gz",
            remotePath = "/remote/backup.tar.gz",
            localPath = "/sdcard/Download/backup.tar.gz",
            direction = TransferDirection.DOWNLOAD,
            status = TransferStatus.ACTIVE,
            progress = 45,
            speedBps = 102400
        )
        assertEquals(TransferDirection.DOWNLOAD, item.direction)
        assertEquals(TransferStatus.ACTIVE, item.status)
        assertEquals(45, item.progress)
        assertEquals(102400L, item.speedBps)
    }
}
