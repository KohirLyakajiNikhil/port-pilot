package com.portpilot.app.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TerminalPromptTest {

    @Test
    fun `bash prompt extracts command`() {
        assertEquals(
            "ls -la",
            TerminalPrompt.extractCommand("klnikhil@server:~$ ls -la")
        )
    }

    @Test
    fun `root prompt with hash extracts command`() {
        assertEquals(
            "tail -f app.log",
            TerminalPrompt.extractCommand("root@web:/var/log# tail -f app.log")
        )
    }

    @Test
    fun `mysql style prompt with attached gt works`() {
        assertEquals("SELECT 1;", TerminalPrompt.extractCommand("mysql> SELECT 1;"))
    }

    @Test
    fun `shell redirect is not mistaken for prompt`() {
        assertEquals(
            "cat x > y",
            TerminalPrompt.extractCommand("bash-5.1$ cat x > y")
        )
    }

    @Test
    fun `dollar sign inside command is preserved`() {
        assertEquals(
            "echo \$HOME",
            TerminalPrompt.extractCommand("klnikhil@server:~\$ echo \$HOME")
        )
    }

    @Test
    fun `starship style prompt works`() {
        assertEquals("git status", TerminalPrompt.extractCommand(" ~/project ❯ git status"))
    }

    @Test
    fun `dollar sign without following space is skipped`() {
        // "$PS1" style text must not be treated as a prompt marker
        assertNull(TerminalPrompt.extractCommand("export PATH=\$PATH/bin"))
    }

    @Test
    fun `empty command after prompt returns null`() {
        assertNull(TerminalPrompt.extractCommand("klnikhil@server:~$ "))
        assertNull(TerminalPrompt.extractCommand("mysql>"))
    }

    @Test
    fun `no marker returns null`() {
        assertNull(TerminalPrompt.extractCommand("just some program output"))
        assertNull(TerminalPrompt.extractCommand(""))
    }

    @Test
    fun `overly long command returns null`() {
        val long = "x".repeat(600)
        assertNull(TerminalPrompt.extractCommand("user@host:~\$ $long"))
    }

    @Test
    fun `trailing whitespace is trimmed`() {
        assertEquals("uptime", TerminalPrompt.extractCommand("user@host:~$ uptime   "))
    }
}
