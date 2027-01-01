package com.portpilot.app.terminal

import com.portpilot.app.TerminalSession
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TerminalSessionTest {

    @Test
    fun `sessions keep independent models and start stopped`() {
        val first = TerminalSession(connectionId = "host-a", displayName = "Host A")
        val second = TerminalSession(connectionId = "host-b", displayName = "Host B")

        assertNotSame(first.model, second.model)
        assertNotSame(first.parser, second.parser)
        assertFalse(first.started.value)
        assertFalse(second.started.value)

        first.model.writeString("hello from A")
        first.model.updateScreen()
        second.model.writeString("only B")
        second.model.updateScreen()

        val firstLines = first.model.display.value.lines.joinToString("\n") { row ->
            row.joinToString("") { it.char.toString() }
        }
        val secondLines = second.model.display.value.lines.joinToString("\n") { row ->
            row.joinToString("") { it.char.toString() }
        }
        assertTrue(firstLines.contains("hello from A"))
        assertFalse(firstLines.contains("only B"))
        assertTrue(secondLines.contains("only B"))
        assertFalse(secondLines.contains("hello from A"))
    }
}
