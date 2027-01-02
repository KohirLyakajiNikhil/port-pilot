package com.portpilot.app.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TerminalSuggestionsTest {

    @Test
    fun `pendingLine returns tail after last newline`() {
        assertEquals("doc", TerminalSuggestions.pendingLine("ls\nman\ndoc"))
        assertEquals("doc", TerminalSuggestions.pendingLine("doc"))
        assertEquals("", TerminalSuggestions.pendingLine("done\n"))
        assertEquals("c", TerminalSuggestions.pendingLine("\rc"))
    }

    @Test
    fun `empty or short prefixes produce no suggestions`() {
        assertTrue(TerminalSuggestions.suggest("", listOf("docker ps"), emptyList()).isEmpty())
        assertTrue(TerminalSuggestions.suggest("do", listOf("docker ps"), emptyList()).isEmpty())
        assertTrue(TerminalSuggestions.suggest("   ", listOf("docker ps"), emptyList()).isEmpty())
    }

    @Test
    fun `prefix matches from history come first and keep history order`() {
        val history = listOf("docker compose up -d", "docker ps", "docker stop old")
        val out = TerminalSuggestions.suggest("docker", history, emptyList())
        assertEquals(
            listOf("docker compose up -d", "docker ps", "docker stop old"),
            out.map { it.display }
        )
        assertEquals(" compose up -d", out[0].insert)
    }

    @Test
    fun `snippets fill remaining slots after history`() {
        val history = listOf("docker ps")
        val snippets = listOf("docker system prune -af", "kubectl get pods")
        val out = TerminalSuggestions.suggest("docker", history, snippets, limit = 2)
        assertEquals(listOf("docker ps", "docker system prune -af"), out.map { it.display })
    }

    @Test
    fun `exact match and duplicates are skipped`() {
        val history = listOf("docker ps", "docker ps", "docker ps -a")
        val out = TerminalSuggestions.suggest("docker ps", history, emptyList())
        assertEquals(listOf("docker ps -a"), out.map { it.display })
    }

    @Test
    fun `non-matching candidates are ignored and limit respected`() {
        val history = listOf("kubectl get nodes", "docker", "docker stats", "docker ps", "docker top x")
        val out = TerminalSuggestions.suggest("docker ", history, emptyList(), limit = 2)
        assertEquals(listOf("docker stats", "docker ps"), out.map { it.display })
    }

    @Test
    fun `case sensitive prefix`() {
        val out = TerminalSuggestions.suggest("DO", listOf("docker ps"), emptyList())
        assertTrue(out.isEmpty())
    }
}
