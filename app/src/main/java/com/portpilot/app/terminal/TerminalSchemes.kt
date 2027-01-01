package com.portpilot.app.terminal

import androidx.compose.ui.graphics.Color

/**
 * A named terminal color scheme. Cells store the classic ANSI colors the
 * parser wrote (dim 30-37/40-47, bright 90-97/100-107 and the 256-color basic
 * ramp); [remap] translates those canonical colors to this scheme's palette at
 * render time, leaving 256-cube and truecolor output untouched.
 *
 * `remapAll = false` keeps the historical "Classic Black" behavior exactly:
 * only the dim 8 colors get readability-mapped, bright colors and the
 * 256-color basic ramp render as-is, and backgrounds are never remapped.
 */
data class TerminalScheme(
    val name: String,
    val background: Color,
    val foreground: Color,
    /** Text color drawn inside the cursor block. */
    val cursorForeground: Color,
    /** Cursor block color. */
    val cursorBackground: Color,
    /** 16-color ANSI palette: 0-7 normal, 8-15 bright. */
    val palette: List<Color>,
    /** Span background for scrollback search matches. */
    val searchMatch: Color,
    /** Span background for the active search match. */
    val searchMatchCurrent: Color,
    val remapAll: Boolean,
    /** Whether canonical ANSI background colors are remapped too (classic keeps raw values). */
    val remapBackground: Boolean = remapAll
) {
    val remap: Map<Int, Color> = buildMap {
        val dimSource = intArrayOf(
            0xFF000000.toInt(), 0xFF800000.toInt(), 0xFF008000.toInt(), 0xFF808000.toInt(),
            0xFF000080.toInt(), 0xFF800080.toInt(), 0xFF008080.toInt(), 0xFFC0C0C0.toInt()
        )
        val brightSource = intArrayOf(
            0xFF808080.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFFFFFF00.toInt(),
            0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFFFFFFFF.toInt()
        )
        // 256-color basic ramp written by colorFrom256 (index < 16)
        val basic256Source = intArrayOf(
            0xFF000000.toInt(), 0xFF800000.toInt(), 0xFF00FF00.toInt(), 0xFF808000.toInt(),
            0xFF0000FF.toInt(), 0xFF800080.toInt(), 0xFF00FFFF.toInt(), 0xFFCCCCCC.toInt(),
            0xFF808000.toInt(), 0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(),
            0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFFFFFFFF.toInt()
        )
        dimSource.forEachIndexed { i, argb -> put(argb, palette[i.coerceAtMost(7)]) }
        if (remapAll) {
            brightSource.forEachIndexed { i, argb -> put(argb, palette[(i + 8).coerceAtMost(15)]) }
            // The 256-color basic ramp shares values with the bright set; the
            // first mapping (bright) wins so colors stay consistent.
            basic256Source.forEachIndexed { i, argb ->
                if (!containsKey(argb)) put(argb, palette[i.coerceAtMost(15)])
            }
        }
    }
}

/** Built-in terminal color-scheme presets, selectable in Settings → Appearance. */
object TerminalSchemes {

    private fun scheme(
        name: String,
        bg: Long,
        fg: Long,
        cursorFg: Long,
        cursorBg: Long,
        palette: List<Long>,
        match: Long,
        matchCurrent: Long,
        remapAll: Boolean = true,
        remapBackground: Boolean = remapAll
    ) = TerminalScheme(
        name = name,
        background = Color(bg.toInt()),
        foreground = Color(fg.toInt()),
        cursorForeground = Color(cursorFg.toInt()),
        cursorBackground = Color(cursorBg.toInt()),
        palette = palette.map { Color(it.toInt()) },
        searchMatch = Color(match.toInt()),
        searchMatchCurrent = Color(matchCurrent.toInt()),
        remapAll = remapAll,
        remapBackground = remapBackground
    )

    val Classic = scheme(
        name = "Classic Black",
        bg = 0xFF000000,
        fg = 0xFFE2E8F0,
        cursorFg = 0xFF0F172A,
        cursorBg = 0xFFE2E8F0,
        palette = listOf(
            0xFF94A3B8, 0xFFF87171, 0xFF4ADE80, 0xFFFACC15,
            0xFF60A5FA, 0xFFC084FC, 0xFF2DD4BF, 0xFFE2E8F0,
            0xFF808080, 0xFFFF0000, 0xFF00FF00, 0xFFFFFF00,
            0xFF0000FF, 0xFFFF00FF, 0xFF00FFFF, 0xFFFFFFFF
        ),
        match = 0x40FACC15,
        matchCurrent = 0x80FB923C,
        remapAll = false,
        remapBackground = false
    )

    val Midnight = scheme(
        name = "Midnight Blue",
        bg = 0xFF0B1220,
        fg = 0xFFD6E4FF,
        cursorFg = 0xFF0B1220,
        cursorBg = 0xFFD6E4FF,
        palette = listOf(
            0xFF172033, 0xFFF87171, 0xFF34D399, 0xFFFBBF24,
            0xFF60A5FA, 0xFFC084FC, 0xFF22D3EE, 0xFFE2E8F0,
            0xFF94A3B8, 0xFFFCA5A5, 0xFF6EE7B7, 0xFFFDE68A,
            0xFF93C5FD, 0xFFD8B4FE, 0xFF67E8F9, 0xFFFFFFFF
        ),
        match = 0x40FBBF24,
        matchCurrent = 0x80FB923C
    )

    val Dracula = scheme(
        name = "Dracula",
        bg = 0xFF282A36,
        fg = 0xFFF8F8F2,
        cursorFg = 0xFF282A36,
        cursorBg = 0xFFF8F8F2,
        palette = listOf(
            0xFF21222C, 0xFFFF5555, 0xFF50FA7B, 0xFFF1FA8C,
            0xFFBD93F9, 0xFFFF79C6, 0xFF8BE9FD, 0xFFF8F8F2,
            0xFF6272A4, 0xFFFF6E6E, 0xFF69FF94, 0xFFFFFFA5,
            0xFFD6ACFF, 0xFFFF92DF, 0xFFA4FFFF, 0xFFFFFFFF
        ),
        match = 0x40F1FA8C,
        matchCurrent = 0x80FF79C6
    )

    val SolarizedDark = scheme(
        name = "Solarized Dark",
        bg = 0xFF002B36,
        fg = 0xFF839496,
        cursorFg = 0xFF002B36,
        cursorBg = 0xFF93A1A1,
        palette = listOf(
            0xFF002B36, 0xFFDC322F, 0xFF859900, 0xFFB58900,
            0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFEEE8D5,
            0xFF586E75, 0xFFCB4B16, 0xFF657B83, 0xFF839496,
            0xFF6C71C4, 0xFF93A1A1, 0xFF93A1A1, 0xFFFDF6E3
        ),
        match = 0x40B58900,
        matchCurrent = 0x80CB4B16
    )

    val SolarizedLight = scheme(
        name = "Solarized Light",
        bg = 0xFFFDF6E3,
        fg = 0xFF657B83,
        cursorFg = 0xFFFDF6E3,
        cursorBg = 0xFF073642,
        palette = listOf(
            0xFF073642, 0xFFDC322F, 0xFF859900, 0xFFB58900,
            0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFEEE8D5,
            0xFF93A1A1, 0xFFCB4B16, 0xFF586E75, 0xFF657B83,
            0xFF6C71C4, 0xFFD33682, 0xFF2AA198, 0xFFFDF6E3
        ),
        match = 0x59FDE047,
        matchCurrent = 0x80CB4B16
    )

    val Monokai = scheme(
        name = "Monokai",
        bg = 0xFF272822,
        fg = 0xFFF8F8F2,
        cursorFg = 0xFF272822,
        cursorBg = 0xFFF8F8F2,
        palette = listOf(
            0xFF1D1E19, 0xFFF92672, 0xFFA6E22E, 0xFFF4BF75,
            0xFF66D9EF, 0xFFAE81FF, 0xFFA1EFE4, 0xFFF8F8F2,
            0xFF75715E, 0xFFF92672, 0xFFA6E22E, 0xFFF4BF75,
            0xFF66D9EF, 0xFFAE81FF, 0xFFA1EFE4, 0xFFF9F8F5
        ),
        match = 0x40F4BF75,
        matchCurrent = 0x80FD971F
    )

    val Nord = scheme(
        name = "Nord",
        bg = 0xFF2E3440,
        fg = 0xFFD8DEE9,
        cursorFg = 0xFF2E3440,
        cursorBg = 0xFFD8DEE9,
        palette = listOf(
            0xFF3B4252, 0xFFBF616A, 0xFFA3BE8C, 0xFFEBCB8B,
            0xFF81A1C1, 0xFFB48EAD, 0xFF88C0D0, 0xFFE5E9F0,
            0xFF4C566A, 0xFFBF616A, 0xFFA3BE8C, 0xFFEBCB8B,
            0xFF81A1C1, 0xFFB48EAD, 0xFF8FBCBB, 0xFFECEFF4
        ),
        match = 0x40EBCB8B,
        matchCurrent = 0x80BF616A
    )

    val PaperWhite = scheme(
        name = "Paper White",
        bg = 0xFFFFFFFF,
        fg = 0xFF1F2937,
        cursorFg = 0xFFFFFFFF,
        cursorBg = 0xFF1F2937,
        palette = listOf(
            0xFF111827, 0xFFDC2626, 0xFF16A34A, 0xFFCA8A04,
            0xFF2563EB, 0xFF9333EA, 0xFF0891B2, 0xFF6B7280,
            0xFF374151, 0xFFEF4444, 0xFF22C55E, 0xFFEAB308,
            0xFF3B82F6, 0xFFA855F7, 0xFF06B6D4, 0xFF9CA3AF
        ),
        match = 0x59FDE047,
        matchCurrent = 0x80FB923C
    )

    val all: List<TerminalScheme> = listOf(
        Classic, Midnight, Dracula, SolarizedDark, SolarizedLight, Monokai, Nord, PaperWhite
    )

    val names: List<String> get() = all.map { it.name }

    val default: TerminalScheme get() = Classic

    /** Resolves a settings string; unknown values fall back to the classic scheme. */
    fun forName(name: String?): TerminalScheme {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isEmpty()) return default
        return all.firstOrNull { it.name.equals(trimmed, ignoreCase = true) } ?: default
    }
}
