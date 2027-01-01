package com.portpilot.app.terminal

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TerminalSchemesTest {

    @Test
    fun `all schemes resolve by name`() {
        TerminalSchemes.all.forEach { scheme ->
            assertEquals(scheme, TerminalSchemes.forName(scheme.name))
        }
    }

    @Test
    fun `name lookup is case-insensitive and trims`() {
        assertEquals(TerminalSchemes.Dracula, TerminalSchemes.forName("  dracula "))
    }

    @Test
    fun `unknown or blank names fall back to classic`() {
        assertEquals(TerminalSchemes.Classic, TerminalSchemes.forName("Not A Scheme"))
        assertEquals(TerminalSchemes.Classic, TerminalSchemes.forName(""))
        assertEquals(TerminalSchemes.Classic, TerminalSchemes.forName(null))
        assertEquals(TerminalSchemes.Classic, TerminalSchemes.default)
    }

    @Test
    fun `every scheme has a 16-color palette and distinct name`() {
        val names = mutableSetOf<String>()
        TerminalSchemes.all.forEach { scheme ->
            assertEquals(16, scheme.palette.size, scheme.name)
            assertTrue(scheme.name.isNotBlank())
            names.add(scheme.name)
        }
        assertEquals(TerminalSchemes.all.size, names.size)
    }

    @Test
    fun `classic scheme preserves historical rendering contract`() {
        val classic = TerminalSchemes.Classic
        assertEquals(Color(0xFF000000), classic.background)
        assertEquals(Color(0xFFE2E8F0), classic.foreground)
        assertFalse(classic.remapAll)
        // Dim ANSI colors map to the historical readable palette.
        assertEquals(Color(0xFF94A3B8), classic.remap[0xFF000000.toInt()])
        assertEquals(Color(0xFFF87171), classic.remap[0xFF800000.toInt()])
        assertEquals(Color(0xFF60A5FA), classic.remap[0xFF000080.toInt()])
        // Bright colors are not remapped in classic mode.
        assertEquals(null, classic.remap[0xFFFF0000.toInt()])
        // Backgrounds are not remapped in classic mode.
        assertTrue(!classic.remapBackground)
    }

    @Test
    fun `non-classic schemes remap dim bright and basic colors`() {
        val dracula = TerminalSchemes.Dracula
        assertTrue(dracula.remapAll)
        assertTrue(dracula.remapBackground)
        assertEquals(dracula.palette[0], dracula.remap[0xFF000000.toInt()])
        assertEquals(dracula.palette[8], dracula.remap[0xFF808080.toInt()])
        // 256-color basic ramp value (lime) maps into the palette too
        assertEquals(dracula.palette[10], dracula.remap[0xFF00FF00.toInt()])
    }

    @Test
    fun `scheme remap covers every parser-written canonical color`() {
        // The exact color values written by handleSGR for codes 30-37/90-97,
        // 40-47/100-107 and by colorFrom256 for indices < 16.
        val canonical = setOf(
            0xFF000000.toInt(), 0xFF800000.toInt(), 0xFF008000.toInt(), 0xFF808000.toInt(),
            0xFF000080.toInt(), 0xFF800080.toInt(), 0xFF008080.toInt(), 0xFFC0C0C0.toInt(),
            0xFF808080.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFFFFFF00.toInt(),
            0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFFFFFFFF.toInt(),
            0xFFCCCCCC.toInt()
        )
        TerminalSchemes.all.forEach { scheme ->
            val covered = if (scheme.remapAll) canonical else {
                canonical - setOf(
                    0xFF808080.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFFFFFF00.toInt(),
                    0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFFFFFFFF.toInt(),
                    0xFFCCCCCC.toInt()
                )
            }
            covered.forEach { argb ->
                assertTrue(scheme.remap.containsKey(argb), "${scheme.name} missing ${argb.toUInt().toString(16)}")
            }
        }
    }
}
