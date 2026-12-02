package com.kaliterm.app

import com.kaliterm.app.terminal.CellAttrs
import com.kaliterm.app.terminal.TerminalColors
import com.kaliterm.app.terminal.TerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEmulatorTest {

    @Test
    fun testBasicPrintingAndWrapping() {
        val emu = TerminalEmulator(initialRows = 5, initialCols = 10)
        emu.feedText("HelloDebianWorld")
        val row0 = emu.activeBuffer.getScreenRow(0)
        val row1 = emu.activeBuffer.getScreenRow(1)
        assertEquals("HelloDebia", row0.toPlainString())
        assertTrue(row0.lineWrapped)
        assertEquals("nWorld", row1.toPlainString())
        assertEquals(1, emu.cursorRow)
        assertEquals(6, emu.cursorCol)
    }

    @Test
    fun testStreamingUtf8AcrossChunkBoundaries() {
        val emu = TerminalEmulator(initialRows = 5, initialCols = 20)
        val utf8Bytes = "España 🚀 日本".toByteArray(Charsets.UTF_8)
        // Feed 1 byte at a time to stress-test multi-byte UTF-8 reassembly
        for (b in utf8Bytes) {
            emu.feed(byteArrayOf(b), 0, 1)
        }
        val text = emu.activeBuffer.getScreenRow(0).toPlainString()
        assertEquals("España 🚀 日本", text)
    }

    @Test
    fun testSgrColors16_256_TrueColorAndAttributes() {
        val emu = TerminalEmulator(initialRows = 5, initialCols = 40)
        // Bold + Red fg (31) + 256 bg (196)
        emu.feedText("\u001B[1;3;4;31;48;5;196mA")
        // 24-bit TrueColor semicolon format + colon format
        emu.feedText("\u001B[0;38;2;12;34;56;48:2::78:90:12mB\u001B[0mC")

        val row = emu.activeBuffer.getScreenRow(0)
        assertEquals('A'.code, row.codePoints[0])
        assertEquals(1, row.fgColors[0])
        assertEquals(196, row.bgColors[0])
        val attrA = row.attrs[0].toInt()
        assertTrue((attrA and CellAttrs.BOLD) != 0)
        assertTrue((attrA and CellAttrs.ITALIC) != 0)
        assertTrue((attrA and CellAttrs.UNDERLINE) != 0)

        assertEquals('B'.code, row.codePoints[1])
        assertEquals(TerminalColors.encodeTrueColor(12, 34, 56), row.fgColors[1])
        assertEquals(TerminalColors.encodeTrueColor(78, 90, 12), row.bgColors[1])

        assertEquals('C'.code, row.codePoints[2])
        assertEquals(TerminalColors.COLOR_DEFAULT_FG, row.fgColors[2])
        assertEquals(TerminalColors.COLOR_DEFAULT_BG, row.bgColors[2])
        assertEquals(0, row.attrs[2].toInt())
    }

    @Test
    fun testCursorMovementAndEraseCommands() {
        val emu = TerminalEmulator(initialRows = 5, initialCols = 20)
        emu.feedText("ABCDEFGHIJ\r\n1234567890")
        // Move to row 1 col 4 (1-based) -> index (0, 3) and erase to end of line
        emu.feedText("\u001B[1;4H\u001B[K")
        assertEquals("ABC", emu.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals("1234567890", emu.activeBuffer.getScreenRow(1).toPlainString())

        // Insert 2 blank chars at row 2 col 3 (0-based: row 1, col 2)
        emu.feedText("\u001B[2;3H\u001B[2@")
        assertEquals("12  34567890", emu.activeBuffer.getScreenRow(1).toPlainString())

        // Delete 2 chars at row 2 col 3
        emu.feedText("\u001B[2P")
        assertEquals("1234567890", emu.activeBuffer.getScreenRow(1).toPlainString())
    }

    @Test
    fun testAlternateScreenBufferPreservesPrimary() {
        val emu = TerminalEmulator(initialRows = 5, initialCols = 20)
        emu.feedText("PrimaryPrompt$ ")
        val savedRow = emu.cursorRow
        val savedCol = emu.cursorCol

        // Enter alt screen (like vim / nano / htop)
        emu.feedText("\u001B[?1049h")
        assertTrue(emu.usingAltScreen)
        emu.feedText("\u001B[1;1HInsideVimBuffer")
        assertEquals("InsideVimBuffer", emu.activeBuffer.getScreenRow(0).toPlainString())

        // Exit alt screen -> primary screen & cursor fully restored
        emu.feedText("\u001B[?1049l")
        assertFalse(emu.usingAltScreen)
        assertEquals("PrimaryPrompt$", emu.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals(savedRow, emu.cursorRow)
        assertEquals(savedCol, emu.cursorCol)
    }

    @Test
    fun testScrollRegionsDecstbmAndReverseIndex() {
        val emu = TerminalEmulator(initialRows = 5, initialCols = 10)
        emu.feedText("Header\r\nL1\r\nL2\r\nL3\r\nFooter")
        // Set scroll region rows 2..4 (1-based -> indices 1..3)
        emu.feedText("\u001B[2;4r\u001B[4;1H\nL4")
        assertEquals("Header", emu.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals("L2", emu.activeBuffer.getScreenRow(1).toPlainString())
        assertEquals("L3", emu.activeBuffer.getScreenRow(2).toPlainString())
        assertEquals("L4", emu.activeBuffer.getScreenRow(3).toPlainString())
        assertEquals("Footer", emu.activeBuffer.getScreenRow(4).toPlainString())

        // Reverse index at top of region pushes L2..L3 down
        emu.feedText("\u001B[2;1H\u001BMTOP")
        assertEquals("Header", emu.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals("TOP", emu.activeBuffer.getScreenRow(1).toPlainString())
        assertEquals("L2", emu.activeBuffer.getScreenRow(2).toPlainString())
        assertEquals("Footer", emu.activeBuffer.getScreenRow(4).toPlainString())
    }

    @Test
    fun testDecSpecialGraphicsBoxDrawing() {
        val emu = TerminalEmulator(initialRows = 3, initialCols = 10)
        // Switch G0 to DEC Special Graphics, draw top box border, switch back to ASCII
        emu.feedText("\u001B(0lqqk\u001B(B")
        assertEquals("┌──┐", emu.activeBuffer.getScreenRow(0).toPlainString())
    }

    @Test
    fun testOscTitleCwdClipboardAndDsrReplies() {
        val replies = mutableListOf<String>()
        var observedTitle = ""
        var observedCwd = ""
        var observedClip = ""
        val emu = TerminalEmulator(
            initialRows = 10,
            initialCols = 40,
            outputCallback = { replies.add(String(it, Charsets.UTF_8)) }
        )
        emu.listener = object : TerminalEmulator.Listener {
            override fun onScreenUpdated() {}
            override fun onTitleChanged(title: String) { observedTitle = title }
            override fun onWorkingDirectoryChanged(cwd: String) { observedCwd = cwd }
            override fun onClipboardCopy(text: String) { observedClip = text }
        }

        emu.feedText("\u001B]0;root@kali: /etc\u0007")
        emu.feedText("\u001B]7;file://debterm/var/log\u001B\\")
        emu.feedText("\u001B]52;c;SGVsbG8=\u0007") // Base64("Hello")
        emu.feedText("\u001B[3;5H\u001B[6n\u001B[c")

        assertEquals("root@kali: /etc", observedTitle)
        assertEquals("/var/log", observedCwd)
        assertEquals("Hello", observedClip)
        assertTrue(replies.contains("\u001B[3;5R"))
        assertTrue(replies.any { it.startsWith("\u001B[?62;") && it.endsWith("c") })
    }

    @Test
    fun testScrollbackSearchAndUrlDetection() {
        val emu = TerminalEmulator(initialRows = 4, initialCols = 60, maxScrollback = 100)
        for (i in 1..25) {
            emu.feedText("Line $i: Visit https://deb.debian.org/debian/pool/$i now\r\n")
        }
        assertTrue(emu.activeBuffer.scrollbackCount >= 20)
        val matches = emu.activeBuffer.search("Line 7:")
        assertEquals(1, matches.size)

        val url = emu.detectUrlAt(matches[0].transcriptRow, 20)
        assertNotNull(url)
        assertEquals("https://deb.debian.org/debian/pool/7", url)
    }

    @Test
    fun testDecckmAndBracketedPasteEncoding() {
        val emu = TerminalEmulator(initialRows = 10, initialCols = 40)
        assertEquals("\u001B[A", String(emu.encodeSpecialKey(TerminalEmulator.SpecialKey.UP)))
        emu.feedText("\u001B[?1h")
        assertEquals("\u001BOA", String(emu.encodeSpecialKey(TerminalEmulator.SpecialKey.UP)))

        assertEquals("echo hi\r", String(emu.encodePaste("echo hi\n")))
        emu.feedText("\u001B[?2004h")
        assertEquals("\u001B[200~echo hi\r\u001B[201~", String(emu.encodePaste("echo hi\n")))
    }

    @Test
    fun testDynamicReflowOnZoomInAndZoomOut() {
        val emu = TerminalEmulator(initialRows = 8, initialCols = 20)
        // Line 1 is 32 chars (wraps across 2 rows at 20 cols), Line 2 is explicit newline
        val longLine = "0123456789ABCDEFGHIJKLMNOPQRSTUV"
        emu.feedText("\u001B[32m$longLine\u001B[0m\r\nPrompt$ ")

        // Initially at 20 cols -> wrapped across row 0 and row 1
        assertTrue(emu.activeBuffer.getScreenRow(0).lineWrapped)
        assertEquals("0123456789ABCDEFGHIJ", emu.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals("KLMNOPQRSTUV", emu.activeBuffer.getScreenRow(1).toPlainString())
        assertEquals("Prompt$", emu.activeBuffer.getScreenRow(2).toPlainString())
        assertEquals(2, emu.cursorRow)
        assertEquals(8, emu.cursorCol)

        // Zoom OUT (wider: 40 cols) -> longLine MUST unwrap back into ONE single row!
        emu.resize(newRows = 8, newCols = 40)
        assertFalse(emu.activeBuffer.getScreenRow(0).lineWrapped)
        assertEquals(longLine, emu.activeBuffer.getScreenRow(0).toPlainString())
        // Verify green SGR color preserved after reflow
        assertEquals(2, emu.activeBuffer.getScreenRow(0).fgColors[0])
        assertEquals(2, emu.activeBuffer.getScreenRow(0).fgColors[31])
        // Hard-newline second line stays cleanly on row 1 and cursor tracked accurately!
        assertEquals("Prompt$", emu.activeBuffer.getScreenRow(1).toPlainString())
        assertEquals(1, emu.cursorRow)
        assertEquals(8, emu.cursorCol)

        // Zoom IN (narrower: 12 cols) -> longLine MUST re-wrap into 3 rows (12 + 12 + 8) with zero truncation!
        emu.resize(newRows = 10, newCols = 12)
        assertTrue(emu.activeBuffer.getScreenRow(0).lineWrapped)
        assertTrue(emu.activeBuffer.getScreenRow(1).lineWrapped)
        assertFalse(emu.activeBuffer.getScreenRow(2).lineWrapped)
        assertEquals("0123456789AB", emu.activeBuffer.getScreenRow(0).toPlainString())
        assertEquals("CDEFGHIJKLMN", emu.activeBuffer.getScreenRow(1).toPlainString())
        assertEquals("OPQRSTUV", emu.activeBuffer.getScreenRow(2).toPlainString())
        assertEquals("Prompt$", emu.activeBuffer.getScreenRow(3).toPlainString())
        assertEquals(3, emu.cursorRow)
        assertEquals(8, emu.cursorCol)
    }

    @Test
    fun testReflowPreservesWideCharactersAcrossResize() {
        val emu = TerminalEmulator(initialRows = 6, initialCols = 20)
        emu.feedText("A日本語B")
        // Shrink so wide chars must wrap cleanly without splitting
        emu.resize(newRows = 6, newCols = 10)
        // Widen back -> exact original string intact!
        emu.resize(newRows = 6, newCols = 20)
        assertEquals("A日本語B", emu.activeBuffer.getScreenRow(0).toPlainString())
    }
}
