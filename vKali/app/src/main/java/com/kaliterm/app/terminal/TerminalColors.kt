package com.kaliterm.app.terminal

import android.graphics.Color

/**
 * Color encoding in terminal cells:
 * - COLOR_DEFAULT_FG (-1): theme default foreground
 * - COLOR_DEFAULT_BG (-2): theme default background
 * - 0..255: xterm 256-color palette index
 * - >= 0x01000000: 24-bit TrueColor (0x01000000 | 0x00RRGGBB)
 */
object TerminalColors {
    const val COLOR_DEFAULT_FG = -1
    const val COLOR_DEFAULT_BG = -2
    const val TRUECOLOR_FLAG = 0x01000000

    fun encodeTrueColor(r: Int, g: Int, b: Int): Int {
        val rr = r.coerceIn(0, 255)
        val gg = g.coerceIn(0, 255)
        val bb = b.coerceIn(0, 255)
        return TRUECOLOR_FLAG or (rr shl 16) or (gg shl 8) or bb
    }

    data class Theme(
        val id: String,
        val name: String,
        val foreground: Int,
        val background: Int,
        val cursor: Int,
        val selection: Int,
        val surfaceBg: Int,
        val accent: Int,
        val ansi16: IntArray
    )

    // Precomputed xterm 256-color cube (16..255)
    private val XTERM_EXTENDED: IntArray = IntArray(256).apply {
        val levels = intArrayOf(0x00, 0x5F, 0x87, 0xAF, 0xD7, 0xFF)
        var idx = 16
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    this[idx++] = (0xFF shl 24) or (levels[r] shl 16) or (levels[g] shl 8) or levels[b]
                }
            }
        }
        for (gray in 0..23) {
            val v = 8 + gray * 10
            this[idx++] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    val DEBIAN_DARK = Theme(
        id = "kali_dragon",
        name = "Kali Dragon",
        foreground = 0xFFE6EDF3.toInt(),
        background = 0xFF090D16.toInt(),
        cursor = 0xFF00E5FF.toInt(),
        selection = 0x66367BF0.toInt(),
        surfaceBg = 0xFF101726.toInt(),
        accent = 0xFF367BF0.toInt(), // Signature Kali Linux Electric Blue
        ansi16 = intArrayOf(
            0xFF161F31.toInt(), // 0 Black
            0xFFFF5370.toInt(), // 1 Red
            0xFF2EE67D.toInt(), // 2 Green
            0xFFF5B731.toInt(), // 3 Yellow
            0xFF367BF0.toInt(), // 4 Kali Blue
            0xFFA855F7.toInt(), // 5 Magenta
            0xFF00E5FF.toInt(), // 6 Kali Cyan
            0xFFD0D7DE.toInt(), // 7 White
            0xFF64748B.toInt(), // 8 Bright Black
            0xFFFF7A90.toInt(), // 9 Bright Red
            0xFF56F09B.toInt(), // 10 Bright Green
            0xFFFFD166.toInt(), // 11 Bright Yellow
            0xFF60A5FA.toInt(), // 12 Bright Blue
            0xFFC084FC.toInt(), // 13 Bright Magenta
            0xFF5CEFFF.toInt(), // 14 Bright Cyan
            0xFFF8FAFC.toInt()  // 15 Bright White
        )
    )

    val DRACULA = Theme(
        id = "dracula",
        name = "Dracula",
        foreground = 0xFFF8F8F2.toInt(),
        background = 0xFF1E1F29.toInt(),
        cursor = 0xFFFF79C6.toInt(),
        selection = 0x6644475A.toInt(),
        surfaceBg = 0xFF282A36.toInt(),
        accent = 0xFFBD93F9.toInt(),
        ansi16 = intArrayOf(
            0xFF21222C.toInt(),
            0xFFFF5555.toInt(),
            0xFF50FA7B.toInt(),
            0xFFF1FA8C.toInt(),
            0xFFBD93F9.toInt(),
            0xFFFF79C6.toInt(),
            0xFF8BE9FD.toInt(),
            0xFFF8F8F2.toInt(),
            0xFF6272A4.toInt(),
            0xFFFF6E6E.toInt(),
            0xFF69FF94.toInt(),
            0xFFFFFFA5.toInt(),
            0xFFD6ACFF.toInt(),
            0xFFFF92DF.toInt(),
            0xFFA4FFFF.toInt(),
            0xFFFFFFFF.toInt()
        )
    )

    val NORD = Theme(
        id = "nord",
        name = "Nord Polar",
        foreground = 0xFFD8DEE9.toInt(),
        background = 0xFF242933.toInt(),
        cursor = 0xFF88C0D0.toInt(),
        selection = 0x664C566A.toInt(),
        surfaceBg = 0xFF2E3440.toInt(),
        accent = 0xFF88C0D0.toInt(),
        ansi16 = intArrayOf(
            0xFF3B4252.toInt(),
            0xFFBF616A.toInt(),
            0xFFA3BE8C.toInt(),
            0xFFEBCB8B.toInt(),
            0xFF81A1C1.toInt(),
            0xFFB48EAD.toInt(),
            0xFF88C0D0.toInt(),
            0xFFE5E9F0.toInt(),
            0xFF4C566A.toInt(),
            0xFFD06F79.toInt(),
            0xFFB1D196.toInt(),
            0xFFF0D399.toInt(),
            0xFF88C0D0.toInt(),
            0xFFC895BF.toInt(),
            0xFF8FBCBB.toInt(),
            0xFFECEFF4.toInt()
        )
    )

    val GRUVBOX = Theme(
        id = "gruvbox",
        name = "Gruvbox Dark",
        foreground = 0xFFEBDBB2.toInt(),
        background = 0xFF1D2021.toInt(),
        cursor = 0xFFFE8019.toInt(),
        selection = 0x66504945.toInt(),
        surfaceBg = 0xFF282828.toInt(),
        accent = 0xFFFE8019.toInt(),
        ansi16 = intArrayOf(
            0xFF282828.toInt(),
            0xFFCC241D.toInt(),
            0xFF98971A.toInt(),
            0xFFD79921.toInt(),
            0xFF458588.toInt(),
            0xFFB16286.toInt(),
            0xFF689D6A.toInt(),
            0xFFA89984.toInt(),
            0xFF928374.toInt(),
            0xFFFB4934.toInt(),
            0xFFB8BB26.toInt(),
            0xFFFABD2F.toInt(),
            0xFF83A598.toInt(),
            0xFFD3869B.toInt(),
            0xFF8EC07C.toInt(),
            0xFFEBDBB2.toInt()
        )
    )

    val SOLARIZED_DARK = Theme(
        id = "solarized_dark",
        name = "Solarized Dark",
        foreground = 0xFF93A1A1.toInt(),
        background = 0xFF002B36.toInt(),
        cursor = 0xFF2AA198.toInt(),
        selection = 0x66073642.toInt(),
        surfaceBg = 0xFF073642.toInt(),
        accent = 0xFF268BD2.toInt(),
        ansi16 = intArrayOf(
            0xFF073642.toInt(),
            0xFFDC322F.toInt(),
            0xFF859900.toInt(),
            0xFFB58900.toInt(),
            0xFF268BD2.toInt(),
            0xFFD33682.toInt(),
            0xFF2AA198.toInt(),
            0xFFEEE8D5.toInt(),
            0xFF586E75.toInt(),
            0xFFCB4B16.toInt(),
            0xFF586E75.toInt(),
            0xFF657B83.toInt(),
            0xFF839496.toInt(),
            0xFF6C71C4.toInt(),
            0xFF93A1A1.toInt(),
            0xFFFDF6E3.toInt()
        )
    )

    val MATRIX = Theme(
        id = "matrix",
        name = "Matrix Neon",
        foreground = 0xFF39FF14.toInt(),
        background = 0xFF050A06.toInt(),
        cursor = 0xFF00FF88.toInt(),
        selection = 0x6600AA44.toInt(),
        surfaceBg = 0xFF0A140C.toInt(),
        accent = 0xFF00E676.toInt(),
        ansi16 = intArrayOf(
            0xFF0C180E.toInt(),
            0xFFFF3860.toInt(),
            0xFF00E676.toInt(),
            0xFFD4FF00.toInt(),
            0xFF00B8D4.toInt(),
            0xFFC77DFF.toInt(),
            0xFF00FFC8.toInt(),
            0xFFB9F6CA.toInt(),
            0xFF3E6B47.toInt(),
            0xFFFF6B8B.toInt(),
            0xFF69F0AE.toInt(),
            0xFFE9FF70.toInt(),
            0xFF40C4FF.toInt(),
            0xFFE0AAFF.toInt(),
            0xFF64FFDA.toInt(),
            0xFFE8FFF0.toInt()
        )
    )

    val ALL_THEMES: List<Theme> = listOf(
        DEBIAN_DARK,
        DRACULA,
        NORD,
        GRUVBOX,
        SOLARIZED_DARK,
        MATRIX
    )

    fun byId(id: String): Theme = ALL_THEMES.firstOrNull { it.id == id } ?: DEBIAN_DARK

    fun resolveColor(encoded: Int, theme: Theme, isForeground: Boolean, boldBright: Boolean = false): Int {
        if (encoded == COLOR_DEFAULT_FG) return theme.foreground
        if (encoded == COLOR_DEFAULT_BG) return theme.background
        if ((encoded and TRUECOLOR_FLAG) != 0) {
            return (0xFF shl 24) or (encoded and 0x00FFFFFF)
        }
        val idx = encoded and 0xFF
        val effectiveIdx = if (isForeground && boldBright && idx in 0..7) idx + 8 else idx
        return if (effectiveIdx < 16) theme.ansi16[effectiveIdx] else XTERM_EXTENDED[effectiveIdx]
    }

    fun applyDim(argb: Int): Int {
        val r = ((argb shr 16) and 0xFF) * 2 / 3
        val g = ((argb shr 8) and 0xFF) * 2 / 3
        val b = (argb and 0xFF) * 2 / 3
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
