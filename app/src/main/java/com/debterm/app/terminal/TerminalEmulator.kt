package com.debterm.app.terminal

import kotlin.math.max
import kotlin.math.min

/**
 * Full-featured VT100 / VT220 / xterm-256color / 24-bit TrueColor terminal emulator engine.
 * Designed from scratch for real Debian Linux shells and TUI apps (bash, apt, nano, vim, htop, tmux, mc).
 */
class TerminalEmulator(
    initialRows: Int = 24,
    initialCols: Int = 80,
    maxScrollback: Int = 5000,
    private val outputCallback: ((ByteArray) -> Unit)? = null
) {
    enum class CursorStyle { BLOCK, UNDERLINE, BAR }

    interface Listener {
        fun onScreenUpdated()
        fun onTitleChanged(title: String) {}
        fun onBell() {}
        fun onClipboardCopy(text: String) {}
        fun onWorkingDirectoryChanged(cwd: String) {}
    }

    val lock = Any()

    private val primaryBuffer = TerminalBuffer(initialRows, initialCols, maxScrollback)
    private val altBuffer = TerminalBuffer(initialRows, initialCols, maxScrollback = 0)
    var usingAltScreen: Boolean = false
        private set

    val activeBuffer: TerminalBuffer
        get() = if (usingAltScreen) altBuffer else primaryBuffer

    var rows: Int = max(1, initialRows)
        private set
    var cols: Int = max(1, initialCols)
        private set

    var cursorRow: Int = 0
        private set
    var cursorCol: Int = 0
        private set
    var cursorVisible: Boolean = true
        private set
    var cursorStyle: CursorStyle = CursorStyle.BLOCK
        private set

    // Terminal modes
    var autoWrapMode: Boolean = true
        private set
    var originMode: Boolean = false
        private set
    var insertMode: Boolean = false
        private set
    var applicationCursorKeys: Boolean = false
        private set
    var applicationKeypad: Boolean = false
        private set
    var bracketedPasteMode: Boolean = false
        private set
    var reverseVideo: Boolean = false
        private set
    var mouseTrackingMode: Int = 0 // 0=off, 1000=normal, 1002=button, 1003=any
        private set
    var mouseSgrMode: Boolean = false
        private set

    var title: String = "root@debian"
        private set
    var currentWorkingDir: String = "/root"
        private set

    private var pendingWrap: Boolean = false
    private var topMargin: Int = 0
    private var bottomMargin: Int = max(0, initialRows - 1)

    // Current SGR graphic rendition
    private var curFg: Int = TerminalColors.COLOR_DEFAULT_FG
    private var curBg: Int = TerminalColors.COLOR_DEFAULT_BG
    private var curAttrs: Int = CellAttrs.NONE

    // Character sets (0 = ASCII, 1 = DEC Special Graphics box drawing)
    private var g0Charset: Int = 0
    private var g1Charset: Int = 0
    private var useG1: Boolean = false

    // Tab stops
    private var tabStops: BooleanArray = BooleanArray(max(1, initialCols)) { it % 8 == 0 }

    // Saved cursor states (primary & alt)
    private data class SavedCursor(
        var row: Int = 0,
        var col: Int = 0,
        var fg: Int = TerminalColors.COLOR_DEFAULT_FG,
        var bg: Int = TerminalColors.COLOR_DEFAULT_BG,
        var attrs: Int = CellAttrs.NONE,
        var originMode: Boolean = false,
        var autoWrap: Boolean = true,
        var g0: Int = 0,
        var g1: Int = 0,
        var useG1: Boolean = false
    )
    private val savedPrimary = SavedCursor()
    private val savedAlt = SavedCursor()

    // Parser state machine
    private enum class ParseState {
        GROUND,
        ESC,
        ESC_INTERMEDIATE,
        CSI_ENTRY,
        OSC_STRING,
        OSC_ESC,
        DCS_IGNORE,
        DCS_ESC
    }

    private var state: ParseState = ParseState.GROUND
    private var escIntermediate: Char = '\u0000'
    private val csiBuf = StringBuilder(64)
    private val oscBuf = StringBuilder(128)
    private var lastPrintedCodePoint: Int = ' '.code

    // Streaming UTF-8 decoder state
    private var utf8Remaining: Int = 0
    private var utf8CodePoint: Int = 0
    private var utf8MinCodePoint: Int = 0

    var listener: Listener? = null

    fun reset() = synchronized(lock) {
        usingAltScreen = false
        primaryBuffer.clearScreen()
        altBuffer.clearScreen()
        cursorRow = 0
        cursorCol = 0
        cursorVisible = true
        cursorStyle = CursorStyle.BLOCK
        autoWrapMode = true
        originMode = false
        insertMode = false
        applicationCursorKeys = false
        applicationKeypad = false
        bracketedPasteMode = false
        reverseVideo = false
        mouseTrackingMode = 0
        mouseSgrMode = false
        pendingWrap = false
        topMargin = 0
        bottomMargin = rows - 1
        curFg = TerminalColors.COLOR_DEFAULT_FG
        curBg = TerminalColors.COLOR_DEFAULT_BG
        curAttrs = CellAttrs.NONE
        g0Charset = 0
        g1Charset = 0
        useG1 = false
        tabStops = BooleanArray(cols) { it % 8 == 0 }
        state = ParseState.GROUND
        utf8Remaining = 0
        listener?.onScreenUpdated()
    }

    fun resize(newRows: Int, newCols: Int) {
        synchronized(lock) {
            val r = max(2, newRows)
            val c = max(10, newCols)
            if (r == rows && c == cols) return

            val primaryCursorRowIn = if (usingAltScreen) savedPrimary.row else cursorRow
            val primaryCursorColIn = if (usingAltScreen) savedPrimary.col else cursorCol
            val (newPrimaryRow, newPrimaryCol) = primaryBuffer.resize(
                newRows = r,
                newCols = c,
                cursorRow = primaryCursorRowIn,
                cursorCol = primaryCursorColIn,
                reflow = true
            )

            val altCursorRowIn = if (usingAltScreen) cursorRow else savedAlt.row
            val altCursorColIn = if (usingAltScreen) cursorCol else savedAlt.col
            val (newAltRow, newAltCol) = altBuffer.resize(
                newRows = r,
                newCols = c,
                cursorRow = altCursorRowIn,
                cursorCol = altCursorColIn,
                reflow = false
            )

            rows = r
            cols = c
            topMargin = 0
            bottomMargin = rows - 1
            if (usingAltScreen) {
                cursorRow = newAltRow.coerceIn(0, rows - 1)
                cursorCol = newAltCol.coerceIn(0, cols - 1)
                savedPrimary.row = newPrimaryRow.coerceIn(0, rows - 1)
                savedPrimary.col = newPrimaryCol.coerceIn(0, cols - 1)
            } else {
                cursorRow = newPrimaryRow.coerceIn(0, rows - 1)
                cursorCol = newPrimaryCol.coerceIn(0, cols - 1)
                savedAlt.row = newAltRow.coerceIn(0, rows - 1)
                savedAlt.col = newAltCol.coerceIn(0, cols - 1)
            }
            pendingWrap = false

            val newTabs = BooleanArray(cols) { it % 8 == 0 }
            val copyTabs = min(tabStops.size, newTabs.size)
            System.arraycopy(tabStops, 0, newTabs, 0, copyTabs)
            tabStops = newTabs

            listener?.onScreenUpdated()
        }
    }

    /**
     * Feed raw UTF-8/ANSI bytes from the PTY master fd.
     */
    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        var titleChanged: String? = null
        var bellRung = false
        var clipText: String? = null
        var cwdChanged: String? = null

        synchronized(lock) {
            val end = min(bytes.size, offset + length)
            for (i in offset until end) {
                val b = bytes[i].toInt() and 0xFF
                decodeUtf8Byte(b) { cp ->
                    val events = processCodePoint(cp)
                    if (events and EV_TITLE != 0) titleChanged = title
                    if (events and EV_BELL != 0) bellRung = true
                    if (events and EV_CLIP != 0) clipText = pendingClipText
                    if (events and EV_CWD != 0) cwdChanged = currentWorkingDir
                }
            }
        }

        listener?.onScreenUpdated()
        titleChanged?.let { listener?.onTitleChanged(it) }
        if (bellRung) listener?.onBell()
        clipText?.let { listener?.onClipboardCopy(it) }
        cwdChanged?.let { listener?.onWorkingDirectoryChanged(it) }
    }

    fun feedText(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        feed(bytes, 0, bytes.size)
    }

    private var pendingClipText: String? = null

    private inline fun decodeUtf8Byte(b: Int, emit: (Int) -> Unit) {
        if (utf8Remaining > 0) {
            if ((b and 0xC0) == 0x80) {
                utf8CodePoint = (utf8CodePoint shl 6) or (b and 0x3F)
                utf8Remaining--
                if (utf8Remaining == 0) {
                    val cp = utf8CodePoint
                    if (cp < utf8MinCodePoint || cp > 0x10FFFF || cp in 0xD800..0xDFFF) {
                        emit(0xFFFD)
                    } else {
                        emit(cp)
                    }
                }
                return
            } else {
                // Broken continuation sequence -> emit replacement and reprocess current byte
                utf8Remaining = 0
                emit(0xFFFD)
            }
        }

        when {
            b < 0x80 -> emit(b)
            (b and 0xE0) == 0xC0 -> {
                utf8CodePoint = b and 0x1F
                utf8Remaining = 1
                utf8MinCodePoint = 0x80
            }
            (b and 0xF0) == 0xE0 -> {
                utf8CodePoint = b and 0x0F
                utf8Remaining = 2
                utf8MinCodePoint = 0x800
            }
            (b and 0xF8) == 0xF0 -> {
                utf8CodePoint = b and 0x07
                utf8Remaining = 3
                utf8MinCodePoint = 0x10000
            }
            else -> emit(0xFFFD)
        }
    }

    private fun processCodePoint(cp: Int): Int {
        // C0 controls executed immediately in most states (except inside OSC/DCS strings where ESC/BEL terminates)
        if (state == ParseState.OSC_STRING) {
            return when (cp) {
                0x07 -> { // BEL terminates OSC
                    state = ParseState.GROUND
                    dispatchOsc()
                }
                0x1B -> {
                    state = ParseState.OSC_ESC
                    0
                }
                0x9C -> { // ST
                    state = ParseState.GROUND
                    dispatchOsc()
                }
                else -> {
                    if (oscBuf.length < 4096) oscBuf.appendCodePoint(cp)
                    0
                }
            }
        }
        if (state == ParseState.OSC_ESC) {
            state = ParseState.GROUND
            return if (cp == '\\'.code) {
                dispatchOsc()
            } else {
                processEscChar(cp)
            }
        }
        if (state == ParseState.DCS_IGNORE) {
            when (cp) {
                0x1B -> state = ParseState.DCS_ESC
                0x9C -> state = ParseState.GROUND
            }
            return 0
        }
        if (state == ParseState.DCS_ESC) {
            state = ParseState.GROUND
            return if (cp == '\\'.code) 0 else processEscChar(cp)
        }

        // Handle universal C0 control codes
        when (cp) {
            0x00 -> return 0 // NUL
            0x07 -> return EV_BELL // BEL
            0x08 -> { // BS
                pendingWrap = false
                if (cursorCol > 0) cursorCol--
                return 0
            }
            0x09 -> { // HT (Tab)
                pendingWrap = false
                var next = cursorCol + 1
                while (next < cols - 1 && !tabStops[next]) next++
                cursorCol = min(next, cols - 1)
                return 0
            }
            0x0A, 0x0B, 0x0C -> { // LF, VT, FF
                lineFeed()
                return 0
            }
            0x0D -> { // CR
                pendingWrap = false
                cursorCol = 0
                return 0
            }
            0x0E -> { // SO (Shift Out -> G1)
                useG1 = true
                return 0
            }
            0x0F -> { // SI (Shift In -> G0)
                useG1 = false
                return 0
            }
            0x18, 0x1A -> { // CAN, SUB cancel escape sequence
                state = ParseState.GROUND
                return 0
            }
            0x1B -> { // ESC starts new escape sequence
                state = ParseState.ESC
                escIntermediate = '\u0000'
                return 0
            }
            0x7F -> return 0 // DEL ignored
        }

        return when (state) {
            ParseState.GROUND -> {
                if (cp >= 0x20) printCodePoint(cp)
                0
            }
            ParseState.ESC -> processEscChar(cp)
            ParseState.ESC_INTERMEDIATE -> processEscIntermediate(cp)
            ParseState.CSI_ENTRY -> processCsiChar(cp)
            else -> 0
        }
    }

    private fun processEscChar(cp: Int): Int {
        return when (cp) {
            '['.code -> {
                csiBuf.setLength(0)
                state = ParseState.CSI_ENTRY
                0
            }
            ']'.code -> {
                oscBuf.setLength(0)
                state = ParseState.OSC_STRING
                0
            }
            'P'.code, '^'.code, '_'.code -> { // DCS, PM, APC
                state = ParseState.DCS_IGNORE
                0
            }
            '('.code, ')'.code, '*'.code, '+'.code, '#'.code, ' '.code -> {
                escIntermediate = cp.toChar()
                state = ParseState.ESC_INTERMEDIATE
                0
            }
            '7'.code -> { // DECSC
                saveCursor()
                state = ParseState.GROUND
                0
            }
            '8'.code -> { // DECRC
                restoreCursor()
                state = ParseState.GROUND
                0
            }
            'D'.code -> { // IND (Index)
                lineFeed()
                state = ParseState.GROUND
                0
            }
            'E'.code -> { // NEL (Next Line)
                cursorCol = 0
                lineFeed()
                state = ParseState.GROUND
                0
            }
            'H'.code -> { // HTS (Horizontal Tab Set)
                if (cursorCol in tabStops.indices) tabStops[cursorCol] = true
                state = ParseState.GROUND
                0
            }
            'M'.code -> { // RI (Reverse Index)
                reverseIndex()
                state = ParseState.GROUND
                0
            }
            'c'.code -> { // RIS (Full Reset)
                reset()
                0
            }
            '='.code -> { // DECKPAM
                applicationKeypad = true
                state = ParseState.GROUND
                0
            }
            '>'.code -> { // DECKPNM
                applicationKeypad = false
                state = ParseState.GROUND
                0
            }
            else -> {
                state = ParseState.GROUND
                0
            }
        }
    }

    private fun processEscIntermediate(cp: Int): Int {
        when (escIntermediate) {
            '(' -> g0Charset = if (cp == '0'.code) 1 else 0
            ')' -> g1Charset = if (cp == '0'.code) 1 else 0
            '#' -> if (cp == '8'.code) {
                // DECALN: Fill screen with 'E'
                for (r in 0 until rows) {
                    val row = activeBuffer.getScreenRow(r)
                    for (c in 0 until cols) {
                        row.setCell(c, 'E'.code, TerminalColors.COLOR_DEFAULT_FG, TerminalColors.COLOR_DEFAULT_BG, 0)
                    }
                }
            }
        }
        state = ParseState.GROUND
        return 0
    }

    private fun processCsiChar(cp: Int): Int {
        // Final byte of CSI sequence is in range 0x40..0x7E
        if (cp in 0x40..0x7E) {
            state = ParseState.GROUND
            dispatchCsi(cp.toChar())
            return 0
        }
        if (csiBuf.length < 256) {
            csiBuf.append(cp.toChar())
        }
        return 0
    }

    private fun dispatchCsi(finalChar: Char) {
        val raw = csiBuf.toString()
        var prefix = '\u0000'
        var intermediate = '\u0000'
        var start = 0
        var end = raw.length

        if (start < end && (raw[start] == '?' || raw[start] == '>' || raw[start] == '=' || raw[start] == '<')) {
            prefix = raw[start]
            start++
        }
        if (end > start && (raw[end - 1] == ' ' || raw[end - 1] == '!' || raw[end - 1] == '"' || raw[end - 1] == '$')) {
            intermediate = raw[end - 1]
            end--
        }

        val paramStr = raw.substring(start, end)
        val params = parseCsiParams(paramStr)
        fun p(index: Int, defaultVal: Int): Int {
            val v = params.getOrElse(index) { 0 }
            return if (v <= 0) defaultVal else v
        }
        fun pZeroOk(index: Int, defaultVal: Int): Int {
            return if (index < params.size && params[index] >= 0) params[index] else defaultVal
        }

        // Private DEC sequences (CSI ? ... )
        if (prefix == '?') {
            when (finalChar) {
                'h' -> params.forEach { setDecPrivateMode(it, true) }
                'l' -> params.forEach { setDecPrivateMode(it, false) }
            }
            return
        }

        // Secondary DA (CSI > c)
        if (prefix == '>') {
            if (finalChar == 'c') {
                sendReply("\u001B[>41;354;0c")
            }
            return
        }

        // Intermediate space sequences (e.g., DECSCUSR cursor shape: CSI Ps SP q)
        if (intermediate == ' ') {
            if (finalChar == 'q') {
                cursorStyle = when (pZeroOk(0, 0)) {
                    0, 1, 2 -> CursorStyle.BLOCK
                    3, 4 -> CursorStyle.UNDERLINE
                    5, 6 -> CursorStyle.BAR
                    else -> CursorStyle.BLOCK
                }
            }
            return
        }

        // Soft terminal reset (CSI ! p)
        if (intermediate == '!' && finalChar == 'p') {
            cursorVisible = true
            originMode = false
            autoWrapMode = true
            insertMode = false
            applicationCursorKeys = false
            curFg = TerminalColors.COLOR_DEFAULT_FG
            curBg = TerminalColors.COLOR_DEFAULT_BG
            curAttrs = CellAttrs.NONE
            topMargin = 0
            bottomMargin = rows - 1
            return
        }

        when (finalChar) {
            '@' -> { // ICH: Insert Blank Characters
                pendingWrap = false
                activeBuffer.getScreenRow(cursorRow).insertChars(cursorCol, p(0, 1), curBg)
            }
            'A' -> { // CUU: Cursor Up
                pendingWrap = false
                val minRow = if (cursorRow >= topMargin) topMargin else 0
                cursorRow = max(minRow, cursorRow - p(0, 1))
            }
            'B', 'e' -> { // CUD / VPR: Cursor Down
                pendingWrap = false
                val maxRow = if (cursorRow <= bottomMargin) bottomMargin else rows - 1
                cursorRow = min(maxRow, cursorRow + p(0, 1))
            }
            'C', 'a' -> { // CUF / HPR: Cursor Forward
                pendingWrap = false
                cursorCol = min(cols - 1, cursorCol + p(0, 1))
            }
            'D' -> { // CUB: Cursor Backward
                pendingWrap = false
                cursorCol = max(0, cursorCol - p(0, 1))
            }
            'E' -> { // CNL: Cursor Next Line
                pendingWrap = false
                cursorRow = min(bottomMargin, cursorRow + p(0, 1))
                cursorCol = 0
            }
            'F' -> { // CPL: Cursor Previous Line
                pendingWrap = false
                cursorRow = max(topMargin, cursorRow - p(0, 1))
                cursorCol = 0
            }
            'G', '`' -> { // CHA / HPA: Cursor Horizontal Absolute
                pendingWrap = false
                cursorCol = (p(0, 1) - 1).coerceIn(0, cols - 1)
            }
            'H', 'f' -> { // CUP / HVP: Cursor Position
                pendingWrap = false
                val targetRow = p(0, 1) - 1
                val targetCol = p(1, 1) - 1
                cursorRow = if (originMode) {
                    (topMargin + targetRow).coerceIn(topMargin, bottomMargin)
                } else {
                    targetRow.coerceIn(0, rows - 1)
                }
                cursorCol = targetCol.coerceIn(0, cols - 1)
            }
            'I' -> { // CHT: Cursor Forward Tabulation
                pendingWrap = false
                repeat(p(0, 1)) {
                    var next = cursorCol + 1
                    while (next < cols - 1 && !tabStops[next]) next++
                    cursorCol = min(next, cols - 1)
                }
            }
            'J' -> { // ED: Erase in Display
                pendingWrap = false
                when (pZeroOk(0, 0)) {
                    0 -> { // Cursor to end of screen
                        activeBuffer.getScreenRow(cursorRow).clear(cursorCol, cols, curBg)
                        for (r in cursorRow + 1 until rows) {
                            activeBuffer.getScreenRow(r).clear(bgColor = curBg)
                        }
                    }
                    1 -> { // Start of screen to cursor
                        for (r in 0 until cursorRow) {
                            activeBuffer.getScreenRow(r).clear(bgColor = curBg)
                        }
                        activeBuffer.getScreenRow(cursorRow).clear(0, cursorCol + 1, curBg)
                    }
                    2 -> { // Entire screen
                        activeBuffer.clearScreen(curBg)
                    }
                    3 -> { // Entire screen + scrollback
                        activeBuffer.clearScreen(curBg)
                        activeBuffer.clearScrollback()
                    }
                }
            }
            'K' -> { // EL: Erase in Line
                pendingWrap = false
                val row = activeBuffer.getScreenRow(cursorRow)
                when (pZeroOk(0, 0)) {
                    0 -> row.clear(cursorCol, cols, curBg)
                    1 -> row.clear(0, cursorCol + 1, curBg)
                    2 -> row.clear(0, cols, curBg)
                }
            }
            'L' -> { // IL: Insert Lines
                pendingWrap = false
                if (cursorRow in topMargin..bottomMargin) {
                    activeBuffer.scrollDown(cursorRow, bottomMargin, p(0, 1), curBg)
                }
            }
            'M' -> { // DL: Delete Lines
                pendingWrap = false
                if (cursorRow in topMargin..bottomMargin) {
                    activeBuffer.scrollUp(cursorRow, bottomMargin, p(0, 1), curBg)
                }
            }
            'P' -> { // DCH: Delete Characters
                pendingWrap = false
                activeBuffer.getScreenRow(cursorRow).deleteChars(cursorCol, p(0, 1), curBg)
            }
            'S' -> { // SU: Scroll Up
                activeBuffer.scrollUp(topMargin, bottomMargin, p(0, 1), curBg)
            }
            'T' -> { // SD: Scroll Down
                activeBuffer.scrollDown(topMargin, bottomMargin, p(0, 1), curBg)
            }
            'X' -> { // ECH: Erase Characters
                pendingWrap = false
                val count = p(0, 1)
                activeBuffer.getScreenRow(cursorRow).clear(cursorCol, min(cols, cursorCol + count), curBg)
            }
            'Z' -> { // CBT: Cursor Backward Tabulation
                pendingWrap = false
                repeat(p(0, 1)) {
                    var prev = cursorCol - 1
                    while (prev > 0 && !tabStops[prev]) prev--
                    cursorCol = max(0, prev)
                }
            }
            'b' -> { // REP: Repeat preceding graphic char
                repeat(p(0, 1)) { printCodePoint(lastPrintedCodePoint) }
            }
            'c' -> { // DA1: Primary Device Attributes
                if (pZeroOk(0, 0) == 0) {
                    sendReply("\u001B[?62;1;2;6;22c")
                }
            }
            'd' -> { // VPA: Line Position Absolute
                pendingWrap = false
                val targetRow = p(0, 1) - 1
                cursorRow = if (originMode) {
                    (topMargin + targetRow).coerceIn(topMargin, bottomMargin)
                } else {
                    targetRow.coerceIn(0, rows - 1)
                }
            }
            'g' -> { // TBC: Tab Clear
                when (pZeroOk(0, 0)) {
                    0 -> if (cursorCol in tabStops.indices) tabStops[cursorCol] = false
                    3 -> tabStops.fill(false)
                }
            }
            'h' -> { // SM: Set Mode
                params.forEach { if (it == 4) insertMode = true }
            }
            'l' -> { // RM: Reset Mode
                params.forEach { if (it == 4) insertMode = false }
            }
            'm' -> { // SGR: Select Graphic Rendition (supports both ';' and ':' TrueColor!)
                applySgr(paramStr)
            }
            'n' -> { // DSR: Device Status Report
                when (pZeroOk(0, 0)) {
                    5 -> sendReply("\u001B[0n")
                    6 -> {
                        val repRow = (if (originMode) cursorRow - topMargin else cursorRow) + 1
                        val repCol = cursorCol + 1
                        sendReply("\u001B[${repRow};${repCol}R")
                    }
                }
            }
            'r' -> { // DECSTBM: Set Top and Bottom Scrolling Margins
                val top = (p(0, 1) - 1).coerceIn(0, rows - 1)
                val bottom = (if (params.size >= 2 && params[1] > 0) params[1] - 1 else rows - 1).coerceIn(0, rows - 1)
                if (top < bottom) {
                    topMargin = top
                    bottomMargin = bottom
                } else {
                    topMargin = 0
                    bottomMargin = rows - 1
                }
                pendingWrap = false
                cursorRow = if (originMode) topMargin else 0
                cursorCol = 0
            }
            's' -> saveCursor()
            'u' -> restoreCursor()
        }
    }

    private fun parseCsiParams(paramStr: String): IntArray {
        if (paramStr.isEmpty()) return IntArray(0)
        val parts = paramStr.split(';')
        return IntArray(parts.size) { i ->
            val sub = parts[i].substringBefore(':')
            sub.toIntOrNull() ?: 0
        }
    }

    private fun applySgr(paramStr: String) {
        if (paramStr.isEmpty()) {
            resetSgr()
            return
        }
        // Normalize colon-separated subparams (e.g., 38:2::R:G:B or 38:5:N) into tokens
        val tokens = paramStr.split(';')
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.contains(':')) {
                val sub = tok.split(':').map { it.toIntOrNull() ?: 0 }
                if (sub.isNotEmpty()) {
                    val code = sub[0]
                    if (code == 38 || code == 48) {
                        val isFg = (code == 38)
                        when {
                            sub.size >= 3 && sub[1] == 5 -> {
                                if (isFg) curFg = sub[2].coerceIn(0, 255) else curBg = sub[2].coerceIn(0, 255)
                            }
                            sub.size >= 6 && sub[1] == 2 -> {
                                val tc = TerminalColors.encodeTrueColor(sub[3], sub[4], sub[5])
                                if (isFg) curFg = tc else curBg = tc
                            }
                            sub.size >= 5 && sub[1] == 2 -> {
                                val tc = TerminalColors.encodeTrueColor(sub[2], sub[3], sub[4])
                                if (isFg) curFg = tc else curBg = tc
                            }
                        }
                    } else if (code == 4) {
                        curAttrs = if (sub.size >= 2 && sub[1] == 0) {
                            curAttrs and CellAttrs.UNDERLINE.inv()
                        } else {
                            curAttrs or CellAttrs.UNDERLINE
                        }
                    }
                }
                i++
                continue
            }

            val code = tok.toIntOrNull() ?: 0
            when (code) {
                0 -> resetSgr()
                1 -> curAttrs = curAttrs or CellAttrs.BOLD
                2 -> curAttrs = curAttrs or CellAttrs.DIM
                3 -> curAttrs = curAttrs or CellAttrs.ITALIC
                4 -> curAttrs = curAttrs or CellAttrs.UNDERLINE
                5, 6 -> curAttrs = curAttrs or CellAttrs.BLINK
                7 -> curAttrs = curAttrs or CellAttrs.INVERSE
                8 -> curAttrs = curAttrs or CellAttrs.HIDDEN
                9 -> curAttrs = curAttrs or CellAttrs.STRIKETHROUGH
                21 -> curAttrs = curAttrs or CellAttrs.UNDERLINE
                22 -> curAttrs = curAttrs and (CellAttrs.BOLD or CellAttrs.DIM).inv()
                23 -> curAttrs = curAttrs and CellAttrs.ITALIC.inv()
                24 -> curAttrs = curAttrs and CellAttrs.UNDERLINE.inv()
                25 -> curAttrs = curAttrs and CellAttrs.BLINK.inv()
                27 -> curAttrs = curAttrs and CellAttrs.INVERSE.inv()
                28 -> curAttrs = curAttrs and CellAttrs.HIDDEN.inv()
                29 -> curAttrs = curAttrs and CellAttrs.STRIKETHROUGH.inv()
                in 30..37 -> curFg = code - 30
                38 -> {
                    val mode = tokens.getOrNull(i + 1)?.toIntOrNull() ?: -1
                    if (mode == 5 && i + 2 < tokens.size) {
                        curFg = (tokens[i + 2].toIntOrNull() ?: 0).coerceIn(0, 255)
                        i += 2
                    } else if (mode == 2 && i + 4 < tokens.size) {
                        val r = tokens[i + 2].toIntOrNull() ?: 0
                        val g = tokens[i + 3].toIntOrNull() ?: 0
                        val b = tokens[i + 4].toIntOrNull() ?: 0
                        curFg = TerminalColors.encodeTrueColor(r, g, b)
                        i += 4
                    }
                }
                39 -> curFg = TerminalColors.COLOR_DEFAULT_FG
                in 40..47 -> curBg = code - 40
                48 -> {
                    val mode = tokens.getOrNull(i + 1)?.toIntOrNull() ?: -1
                    if (mode == 5 && i + 2 < tokens.size) {
                        curBg = (tokens[i + 2].toIntOrNull() ?: 0).coerceIn(0, 255)
                        i += 2
                    } else if (mode == 2 && i + 4 < tokens.size) {
                        val r = tokens[i + 2].toIntOrNull() ?: 0
                        val g = tokens[i + 3].toIntOrNull() ?: 0
                        val b = tokens[i + 4].toIntOrNull() ?: 0
                        curBg = TerminalColors.encodeTrueColor(r, g, b)
                        i += 4
                    }
                }
                49 -> curBg = TerminalColors.COLOR_DEFAULT_BG
                in 90..97 -> curFg = (code - 90) + 8
                in 100..107 -> curBg = (code - 100) + 8
            }
            i++
        }
    }

    private fun resetSgr() {
        curFg = TerminalColors.COLOR_DEFAULT_FG
        curBg = TerminalColors.COLOR_DEFAULT_BG
        curAttrs = CellAttrs.NONE
    }

    private fun setDecPrivateMode(mode: Int, enabled: Boolean) {
        when (mode) {
            1 -> applicationCursorKeys = enabled
            5 -> reverseVideo = enabled
            6 -> {
                originMode = enabled
                cursorRow = if (enabled) topMargin else 0
                cursorCol = 0
                pendingWrap = false
            }
            7 -> autoWrapMode = enabled
            25 -> cursorVisible = enabled
            47, 1047 -> switchAltScreen(enabled, saveRestoreCursor = false)
            1048 -> if (enabled) saveCursor() else restoreCursor()
            1049 -> switchAltScreen(enabled, saveRestoreCursor = true)
            1000, 1002, 1003 -> mouseTrackingMode = if (enabled) mode else 0
            1006 -> mouseSgrMode = enabled
            2004 -> bracketedPasteMode = enabled
        }
    }

    private fun switchAltScreen(enterAlt: Boolean, saveRestoreCursor: Boolean) {
        if (enterAlt) {
            if (saveRestoreCursor) saveCursor()
            if (!usingAltScreen) {
                usingAltScreen = true
                altBuffer.clearScreen()
                topMargin = 0
                bottomMargin = rows - 1
                pendingWrap = false
            }
        } else {
            if (usingAltScreen) {
                usingAltScreen = false
                topMargin = 0
                bottomMargin = rows - 1
                pendingWrap = false
            }
            if (saveRestoreCursor) restoreCursor()
        }
    }

    private fun saveCursor() {
        val target = if (usingAltScreen) savedAlt else savedPrimary
        target.row = cursorRow
        target.col = cursorCol
        target.fg = curFg
        target.bg = curBg
        target.attrs = curAttrs
        target.originMode = originMode
        target.autoWrap = autoWrapMode
        target.g0 = g0Charset
        target.g1 = g1Charset
        target.useG1 = useG1
    }

    private fun restoreCursor() {
        val src = if (usingAltScreen) savedAlt else savedPrimary
        cursorRow = src.row.coerceIn(0, rows - 1)
        cursorCol = src.col.coerceIn(0, cols - 1)
        curFg = src.fg
        curBg = src.bg
        curAttrs = src.attrs
        originMode = src.originMode
        autoWrapMode = src.autoWrap
        g0Charset = src.g0
        g1Charset = src.g1
        useG1 = src.useG1
        pendingWrap = false
    }

    private fun dispatchOsc(): Int {
        val text = oscBuf.toString()
        val sep = text.indexOf(';')
        if (sep < 0) return 0
        val cmd = text.substring(0, sep).toIntOrNull() ?: return 0
        val arg = text.substring(sep + 1)
        return when (cmd) {
            0, 1, 2 -> {
                title = arg.ifBlank { "root@debian" }
                EV_TITLE
            }
            7 -> {
                // OSC 7: file://hostname/path/to/dir
                val pathStart = arg.indexOf('/', startIndex = 7)
                if (pathStart >= 0) {
                    currentWorkingDir = arg.substring(pathStart)
                    EV_CWD
                } else 0
            }
            52 -> {
                // OSC 52 ; c ; <base64>
                val semi = arg.indexOf(';')
                if (semi >= 0) {
                    val b64 = arg.substring(semi + 1)
                    if (b64 != "?") {
                        try {
                            val decoded = java.util.Base64.getDecoder().decode(b64)
                            pendingClipText = String(decoded, Charsets.UTF_8)
                            EV_CLIP
                        } catch (_: Throwable) {
                            0
                        }
                    } else 0
                } else 0
            }
            else -> 0
        }
    }

    private fun printCodePoint(rawCp: Int) {
        val cp = mapCharset(rawCp)
        val width = charDisplayWidth(cp)
        if (width == 0) {
            // Combining character: ignore cleanly without advancing cursor
            return
        }

        lastPrintedCodePoint = cp

        if (pendingWrap) {
            if (autoWrapMode) {
                activeBuffer.getScreenRow(cursorRow).lineWrapped = true
                cursorCol = 0
                lineFeed()
            }
            pendingWrap = false
        }

        // If wide character doesn't fit on the last column, wrap first
        if (width == 2 && cursorCol == cols - 1) {
            if (autoWrapMode) {
                activeBuffer.getScreenRow(cursorRow).setCell(cursorCol, ' '.code, curFg, curBg, curAttrs)
                activeBuffer.getScreenRow(cursorRow).lineWrapped = true
                cursorCol = 0
                lineFeed()
            } else {
                return
            }
        }

        val row = activeBuffer.getScreenRow(cursorRow)
        if (insertMode) {
            row.insertChars(cursorCol, width, curBg)
        }

        if (width == 2) {
            row.setCell(cursorCol, cp, curFg, curBg, curAttrs or CellAttrs.WIDE_LEAD)
            if (cursorCol + 1 < cols) {
                row.setCell(cursorCol + 1, 0, curFg, curBg, curAttrs or CellAttrs.WIDE_TRAIL)
            }
        } else {
            row.setCell(cursorCol, cp, curFg, curBg, curAttrs)
        }

        if (cursorCol + width >= cols) {
            if (autoWrapMode) {
                cursorCol = cols - 1
                pendingWrap = true
            } else {
                cursorCol = cols - 1
            }
        } else {
            cursorCol += width
        }
    }

    private fun lineFeed() {
        pendingWrap = false
        if (cursorRow == bottomMargin) {
            activeBuffer.scrollUp(topMargin, bottomMargin, 1, curBg)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        pendingWrap = false
        if (cursorRow == topMargin) {
            activeBuffer.scrollDown(topMargin, bottomMargin, 1, curBg)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun mapCharset(cp: Int): Int {
        val activeCs = if (useG1) g1Charset else g0Charset
        if (activeCs != 1) return cp
        // DEC Special Graphics Line Drawing set (used by mc, dialog, dpkg-reconfigure, htop)
        return when (cp) {
            '`'.code -> 0x25C6 // ◆
            'a'.code -> 0x2592 // ▒
            'f'.code -> 0x00B0 // °
            'g'.code -> 0x00B1 // ±
            'j'.code -> 0x2518 // ┘
            'k'.code -> 0x2510 // ┐
            'l'.code -> 0x250C // ┌
            'm'.code -> 0x2514 // └
            'n'.code -> 0x253C // ┼
            'o'.code -> 0x23BA // ⎺
            'p'.code -> 0x23BB // ⎻
            'q'.code -> 0x2500 // ─
            'r'.code -> 0x23BC // ⎼
            's'.code -> 0x23BD // ⎽
            't'.code -> 0x251C // ├
            'u'.code -> 0x2524 // ┤
            'v'.code -> 0x2534 // ┴
            'w'.code -> 0x252C // ┬
            'x'.code -> 0x2502 // │
            'y'.code -> 0x2264 // ≤
            'z'.code -> 0x2265 // ≥
            '{'.code -> 0x03C0 // π
            '|'.code -> 0x2260 // ≠
            '}'.code -> 0x00A3 // £
            '~'.code -> 0x00B7 // ·
            else -> cp
        }
    }

    private fun sendReply(str: String) {
        outputCallback?.invoke(str.toByteArray(Charsets.UTF_8))
    }

    /**
     * Encode special navigation & function keys respecting DECCKM (Application Cursor Keys).
     */
    fun encodeSpecialKey(key: SpecialKey, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false): ByteArray {
        val mod = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)
        val seq = when (key) {
            SpecialKey.UP -> if (mod > 1) "\u001B[1;${mod}A" else if (applicationCursorKeys) "\u001BOA" else "\u001B[A"
            SpecialKey.DOWN -> if (mod > 1) "\u001B[1;${mod}B" else if (applicationCursorKeys) "\u001BOB" else "\u001B[B"
            SpecialKey.RIGHT -> if (mod > 1) "\u001B[1;${mod}C" else if (applicationCursorKeys) "\u001BOC" else "\u001B[C"
            SpecialKey.LEFT -> if (mod > 1) "\u001B[1;${mod}D" else if (applicationCursorKeys) "\u001BOD" else "\u001B[D"
            SpecialKey.HOME -> if (mod > 1) "\u001B[1;${mod}H" else if (applicationCursorKeys) "\u001BOH" else "\u001B[H"
            SpecialKey.END -> if (mod > 1) "\u001B[1;${mod}F" else if (applicationCursorKeys) "\u001BOF" else "\u001B[F"
            SpecialKey.INSERT -> if (mod > 1) "\u001B[2;${mod}~" else "\u001B[2~"
            SpecialKey.DELETE -> if (mod > 1) "\u001B[3;${mod}~" else "\u001B[3~"
            SpecialKey.PAGE_UP -> if (mod > 1) "\u001B[5;${mod}~" else "\u001B[5~"
            SpecialKey.PAGE_DOWN -> if (mod > 1) "\u001B[6;${mod}~" else "\u001B[6~"
            SpecialKey.TAB -> if (shift) "\u001B[Z" else "\t"
            SpecialKey.ESC -> "\u001B"
            SpecialKey.ENTER -> if (alt) "\u001B\r" else "\r"
            SpecialKey.BACKSPACE -> if (alt) "\u001B\u007F" else if (ctrl) "\u0008" else "\u007F"
            SpecialKey.F1 -> if (mod > 1) "\u001B[1;${mod}P" else "\u001BOP"
            SpecialKey.F2 -> if (mod > 1) "\u001B[1;${mod}Q" else "\u001BOQ"
            SpecialKey.F3 -> if (mod > 1) "\u001B[1;${mod}R" else "\u001BOR"
            SpecialKey.F4 -> if (mod > 1) "\u001B[1;${mod}S" else "\u001BOS"
            SpecialKey.F5 -> if (mod > 1) "\u001B[15;${mod}~" else "\u001B[15~"
            SpecialKey.F6 -> if (mod > 1) "\u001B[17;${mod}~" else "\u001B[17~"
            SpecialKey.F7 -> if (mod > 1) "\u001B[18;${mod}~" else "\u001B[18~"
            SpecialKey.F8 -> if (mod > 1) "\u001B[19;${mod}~" else "\u001B[19~"
            SpecialKey.F9 -> if (mod > 1) "\u001B[20;${mod}~" else "\u001B[20~"
            SpecialKey.F10 -> if (mod > 1) "\u001B[21;${mod}~" else "\u001B[21~"
            SpecialKey.F11 -> if (mod > 1) "\u001B[23;${mod}~" else "\u001B[23~"
            SpecialKey.F12 -> if (mod > 1) "\u001B[24;${mod}~" else "\u001B[24~"
        }
        return seq.toByteArray(Charsets.UTF_8)
    }

    /**
     * Encode pasted text honoring bracketed paste mode (?2004h).
     */
    fun encodePaste(text: String): ByteArray {
        val normalized = text.replace("\r\n", "\r").replace("\n", "\r")
        val payload = if (bracketedPasteMode) {
            "\u001B[200~$normalized\u001B[201~"
        } else {
            normalized
        }
        return payload.toByteArray(Charsets.UTF_8)
    }

    /**
     * Encode SGR mouse event when a TUI app (htop, vim, tmux, mc) enables mouse reporting.
     */
    fun encodeMouseEvent(button: Int, col1Based: Int, row1Based: Int, press: Boolean): ByteArray? {
        if (mouseTrackingMode == 0) return null
        val c = col1Based.coerceIn(1, cols)
        val r = row1Based.coerceIn(1, rows)
        return if (mouseSgrMode) {
            val suffix = if (press) 'M' else 'm'
            "\u001B[<$button;$c;$r$suffix".toByteArray(Charsets.UTF_8)
        } else {
            if (c > 223 || r > 223) return null
            val b = if (press) button else 3
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), (32 + b).toByte(), (32 + c).toByte(), (32 + r).toByte())
        }
    }

    /**
     * Extracts all visible text on screen (for diagnostics & automated testing).
     */
    fun getScreenText(): String = synchronized(lock) {
        val sb = StringBuilder()
        for (r in 0 until rows) {
            if (r > 0) sb.append('\n')
            sb.append(activeBuffer.getScreenRow(r).toPlainString(trimTrailingSpaces = true))
        }
        sb.toString()
    }

    /**
     * Detects a URL around (transcriptRow, col) for tap-to-open browser integration.
     */
    fun detectUrlAt(transcriptRow: Int, col: Int): String? = synchronized(lock) {
        val line = activeBuffer.getTranscriptRow(transcriptRow).toPlainString(trimTrailingSpaces = true)
        if (line.isEmpty()) return null
        val match = URL_REGEX.findAll(line).firstOrNull { col in it.range }
        return match?.value?.trimEnd('.', ',', ';', ')', ']', '>')
    }

    enum class SpecialKey {
        UP, DOWN, LEFT, RIGHT, HOME, END, INSERT, DELETE,
        PAGE_UP, PAGE_DOWN, TAB, ESC, ENTER, BACKSPACE,
        F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12
    }

    companion object {
        private const val EV_TITLE = 1
        private const val EV_BELL = 2
        private const val EV_CLIP = 4
        private const val EV_CWD = 8

        private val URL_REGEX = Regex("""https?://[^\s<>"{}|\\^`\[\]]+""")

        fun charDisplayWidth(cp: Int): Int {
            // Combining diacritics and zero-width joiners
            if (cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF) return 0
            if (cp in 0x0300..0x036F || cp in 0x1AB0..0x1AFF || cp in 0x1DC0..0x1DFF ||
                cp in 0x20D0..0x20FF || cp in 0xFE00..0xFE0F || cp in 0xFE20..0xFE2F
            ) return 0

            // East Asian Wide / Fullwidth + Emoji blocks
            if (cp >= 0x1100 && (
                    cp <= 0x115F ||
                        cp == 0x2329 || cp == 0x232A ||
                        cp in 0x2E80..0x303E ||
                        cp in 0x3040..0xA4CF ||
                        cp in 0xAC00..0xD7A3 ||
                        cp in 0xF900..0xFAFF ||
                        cp in 0xFE10..0xFE19 ||
                        cp in 0xFE30..0xFE6F ||
                        cp in 0xFF00..0xFF60 ||
                        cp in 0xFFE0..0xFFE6 ||
                        cp in 0x1F300..0x1FAFF ||
                        cp in 0x20000..0x3FFFD
                    )
            ) return 2

            return 1
        }
    }
}
