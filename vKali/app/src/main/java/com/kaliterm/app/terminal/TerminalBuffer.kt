package com.kaliterm.app.terminal

import kotlin.math.max
import kotlin.math.min

/**
 * Cell attribute bitflags packed into a 16-bit Short for zero-GC-overhead terminal grids.
 */
object CellAttrs {
    const val NONE: Int = 0
    const val BOLD: Int = 1 shl 0
    const val DIM: Int = 1 shl 1
    const val ITALIC: Int = 1 shl 2
    const val UNDERLINE: Int = 1 shl 3
    const val BLINK: Int = 1 shl 4
    const val INVERSE: Int = 1 shl 5
    const val HIDDEN: Int = 1 shl 6
    const val STRIKETHROUGH: Int = 1 shl 7
    const val WIDE_LEAD: Int = 1 shl 8
    const val WIDE_TRAIL: Int = 1 shl 9
}

/**
 * Compact flat-array row storing Unicode codepoints, foreground/background colors, and attributes.
 */
class TerminalRow(var cols: Int) {
    var codePoints: IntArray = IntArray(cols) { ' '.code }
    var fgColors: IntArray = IntArray(cols) { TerminalColors.COLOR_DEFAULT_FG }
    var bgColors: IntArray = IntArray(cols) { TerminalColors.COLOR_DEFAULT_BG }
    var attrs: ShortArray = ShortArray(cols)
    var lineWrapped: Boolean = false

    fun clear(
        fromCol: Int = 0,
        toColExclusive: Int = cols,
        bgColor: Int = TerminalColors.COLOR_DEFAULT_BG,
        fgColor: Int = TerminalColors.COLOR_DEFAULT_FG
    ) {
        val start = fromCol.coerceIn(0, cols)
        val end = toColExclusive.coerceIn(start, cols)
        for (c in start until end) {
            codePoints[c] = ' '.code
            fgColors[c] = fgColor
            bgColors[c] = bgColor
            attrs[c] = 0
        }
        if (start == 0 && end == cols) {
            lineWrapped = false
        }
    }

    fun setCell(col: Int, codePoint: Int, fg: Int, bg: Int, attr: Int) {
        if (col < 0 || col >= cols) return
        // If overwriting half of an existing wide char, clean its partner cell
        val oldAttr = attrs[col].toInt()
        if ((oldAttr and CellAttrs.WIDE_LEAD) != 0 && col + 1 < cols) {
            codePoints[col + 1] = ' '.code
            attrs[col + 1] = 0
        } else if ((oldAttr and CellAttrs.WIDE_TRAIL) != 0 && col - 1 >= 0) {
            codePoints[col - 1] = ' '.code
            attrs[col - 1] = 0
        }
        codePoints[col] = codePoint
        fgColors[col] = fg
        bgColors[col] = bg
        attrs[col] = attr.toShort()
    }

    fun insertChars(atCol: Int, count: Int, bg: Int) {
        if (atCol < 0 || atCol >= cols || count <= 0) return
        val shift = min(count, cols - atCol)
        for (c in cols - 1 downTo atCol + shift) {
            codePoints[c] = codePoints[c - shift]
            fgColors[c] = fgColors[c - shift]
            bgColors[c] = bgColors[c - shift]
            attrs[c] = attrs[c - shift]
        }
        clear(atCol, atCol + shift, bgColor = bg)
    }

    fun deleteChars(atCol: Int, count: Int, bg: Int) {
        if (atCol < 0 || atCol >= cols || count <= 0) return
        val shift = min(count, cols - atCol)
        for (c in atCol until cols - shift) {
            codePoints[c] = codePoints[c + shift]
            fgColors[c] = fgColors[c + shift]
            bgColors[c] = bgColors[c + shift]
            attrs[c] = attrs[c + shift]
        }
        clear(cols - shift, cols, bgColor = bg)
    }

    fun resize(newCols: Int) {
        if (newCols == cols) return
        val newCp = IntArray(newCols) { ' '.code }
        val newFg = IntArray(newCols) { TerminalColors.COLOR_DEFAULT_FG }
        val newBg = IntArray(newCols) { TerminalColors.COLOR_DEFAULT_BG }
        val newAt = ShortArray(newCols)
        val copyLen = min(cols, newCols)
        System.arraycopy(codePoints, 0, newCp, 0, copyLen)
        System.arraycopy(fgColors, 0, newFg, 0, copyLen)
        System.arraycopy(bgColors, 0, newBg, 0, copyLen)
        System.arraycopy(attrs, 0, newAt, 0, copyLen)
        // Ensure we don't leave a severed wide-char lead at the right boundary
        if (newCols > 0 && (newAt[newCols - 1].toInt() and CellAttrs.WIDE_LEAD) != 0) {
            newCp[newCols - 1] = ' '.code
            newAt[newCols - 1] = 0
        }
        codePoints = newCp
        fgColors = newFg
        bgColors = newBg
        attrs = newAt
        cols = newCols
    }

    fun copyFrom(other: TerminalRow) {
        val len = min(cols, other.cols)
        System.arraycopy(other.codePoints, 0, codePoints, 0, len)
        System.arraycopy(other.fgColors, 0, fgColors, 0, len)
        System.arraycopy(other.bgColors, 0, bgColors, 0, len)
        System.arraycopy(other.attrs, 0, attrs, 0, len)
        if (len < cols) {
            clear(len, cols)
        }
        lineWrapped = other.lineWrapped
    }

    fun toPlainString(trimTrailingSpaces: Boolean = true): String {
        val sb = StringBuilder(cols)
        var lastNonSpace = -1
        for (c in 0 until cols) {
            if ((attrs[c].toInt() and CellAttrs.WIDE_TRAIL) != 0) continue
            val cp = codePoints[c]
            if (cp == 0) {
                sb.append(' ')
            } else {
                sb.appendCodePoint(cp)
                if (cp != ' '.code) {
                    lastNonSpace = sb.length
                }
            }
        }
        return if (trimTrailingSpaces) {
            if (lastNonSpace < 0) "" else sb.substring(0, lastNonSpace)
        } else {
            sb.toString()
        }
    }
}

data class SearchMatch(
    val transcriptRow: Int,
    val startCol: Int,
    val endColExclusive: Int
)

/**
 * High-performance ring-buffer terminal screen + scrollback transcript.
 * Transcript indices:
 *   0 .. scrollbackCount - 1           -> history rows (oldest to newest)
 *   scrollbackCount .. totalCount - 1  -> active visible screen rows (0 .. screenRows - 1)
 */
class TerminalBuffer(
    initialRows: Int,
    initialCols: Int,
    val maxScrollback: Int = 5000
) {
    var screenRows: Int = max(1, initialRows)
        private set
    var cols: Int = max(1, initialCols)
        private set

    private var capacity: Int = screenRows + maxScrollback
    private var ring: Array<TerminalRow?> = arrayOfNulls(capacity)
    private var topIndex: Int = 0 // index in ring of visible screen row 0
    var scrollbackCount: Int = 0
        private set

    init {
        for (r in 0 until screenRows) {
            ring[r] = TerminalRow(cols)
        }
    }

    val totalTranscriptRows: Int
        get() = scrollbackCount + screenRows

    private fun ringIdx(offsetFromScreenTop: Int): Int {
        var idx = (topIndex + offsetFromScreenTop) % capacity
        if (idx < 0) idx += capacity
        return idx
    }

    fun getScreenRow(screenRow: Int): TerminalRow {
        val r = screenRow.coerceIn(0, screenRows - 1)
        val idx = ringIdx(r)
        var row = ring[idx]
        if (row == null) {
            row = TerminalRow(cols)
            ring[idx] = row
        }
        return row
    }

    /**
     * Gets row by absolute transcript coordinate:
     * 0 = oldest scrollback row, totalTranscriptRows - 1 = bottom screen row.
     */
    fun getTranscriptRow(transcriptRow: Int): TerminalRow {
        val clamped = transcriptRow.coerceIn(0, totalTranscriptRows - 1)
        val offsetFromScreenTop = clamped - scrollbackCount
        val idx = ringIdx(offsetFromScreenTop)
        var row = ring[idx]
        if (row == null) {
            row = TerminalRow(cols)
            ring[idx] = row
        }
        return row
    }

    /**
     * Scrolls rows in [topMargin, bottomMargin] UP by [lines] lines (content moves up, new blank lines at bottom).
     * When topMargin == 0 && bottomMargin == screenRows - 1, scrolled-off rows are preserved in scrollback!
     */
    fun scrollUp(topMargin: Int, bottomMargin: Int, lines: Int = 1, fillBg: Int = TerminalColors.COLOR_DEFAULT_BG) {
        val top = topMargin.coerceIn(0, screenRows - 1)
        val bottom = bottomMargin.coerceIn(top, screenRows - 1)
        val count = lines.coerceIn(1, bottom - top + 1)

        if (top == 0 && bottom == screenRows - 1 && maxScrollback > 0) {
            // O(1) ring rotation preserving history!
            repeat(count) {
                topIndex = (topIndex + 1) % capacity
                if (scrollbackCount < maxScrollback) {
                    scrollbackCount++
                }
                val newBottomIdx = ringIdx(screenRows - 1)
                val existing = ring[newBottomIdx]
                if (existing == null || existing.cols != cols) {
                    ring[newBottomIdx] = TerminalRow(cols).apply { clear(bgColor = fillBg) }
                } else {
                    existing.clear(bgColor = fillBg)
                }
            }
        } else {
            for (r in top..bottom - count) {
                getScreenRow(r).copyFrom(getScreenRow(r + count))
            }
            for (r in bottom - count + 1..bottom) {
                getScreenRow(r).clear(bgColor = fillBg)
            }
        }
    }

    /**
     * Scrolls rows in [topMargin, bottomMargin] DOWN by [lines] lines (content moves down, new blank lines at top).
     */
    fun scrollDown(topMargin: Int, bottomMargin: Int, lines: Int = 1, fillBg: Int = TerminalColors.COLOR_DEFAULT_BG) {
        val top = topMargin.coerceIn(0, screenRows - 1)
        val bottom = bottomMargin.coerceIn(top, screenRows - 1)
        val count = lines.coerceIn(1, bottom - top + 1)

        for (r in bottom downTo top + count) {
            getScreenRow(r).copyFrom(getScreenRow(r - count))
        }
        for (r in top until top + count) {
            getScreenRow(r).clear(bgColor = fillBg)
        }
    }

    fun clearScreen(fillBg: Int = TerminalColors.COLOR_DEFAULT_BG) {
        for (r in 0 until screenRows) {
            getScreenRow(r).clear(bgColor = fillBg)
        }
    }

    fun clearScrollback() {
        for (i in 1..scrollbackCount) {
            ring[ringIdx(-i)] = null
        }
        scrollbackCount = 0
    }

    /**
     * Resizes the screen preserving transcript history.
     * When [reflow] is true (primary screen), soft-wrapped logical lines are dynamically
     * unwrapped and re-wrapped to [newCols] while preserving all SGR colors, attributes,
     * wide characters, and exact cursor position!
     * Returns Pair(newCursorRow, newCursorCol).
     */
    fun resize(
        newRows: Int,
        newCols: Int,
        cursorRow: Int,
        cursorCol: Int = 0,
        reflow: Boolean = true
    ): Pair<Int, Int> {
        val targetRows = max(1, newRows)
        val targetCols = max(1, newCols)
        if (targetRows == screenRows && targetCols == cols) {
            return cursorRow.coerceIn(0, targetRows - 1) to cursorCol.coerceIn(0, targetCols - 1)
        }

        val existingTotal = totalTranscriptRows
        val cursorAbs = (scrollbackCount + cursorRow.coerceIn(0, screenRows - 1))
            .coerceIn(0, max(0, existingTotal - 1))
        val clampedCursorCol = cursorCol.coerceIn(0, cols - 1)

        // Find last meaningful row (at least through cursorAbs)
        var effectiveLast = existingTotal - 1
        while (effectiveLast > cursorAbs && isRowBlank(getTranscriptRow(effectiveLast))) {
            effectiveLast--
        }

        val reflowedRows: ArrayList<TerminalRow>
        var newCursorAbsRow = cursorAbs
        var newCursorCol = clampedCursorCol.coerceIn(0, targetCols - 1)

        if (!reflow) {
            // Alternate screen (vim/htop/nano): clip/pad grid cleanly and let SIGWINCH redraw
            reflowedRows = ArrayList(effectiveLast + 1)
            for (i in 0..effectiveLast) {
                val row = getTranscriptRow(i)
                row.resize(targetCols)
                reflowedRows.add(row)
            }
        } else {
            // Primary screen: group consecutive soft-wrapped physical rows into logical lines
            // and re-wrap every logical line cleanly to targetCols!
            reflowedRows = ArrayList(effectiveLast + 16)
            var idx = 0
            while (idx <= effectiveLast) {
                val groupStart = idx
                while (idx < effectiveLast && getTranscriptRow(idx).lineWrapped) {
                    idx++
                }
                val groupEnd = idx
                idx++

                val cursorInGroup = cursorAbs in groupStart..groupEnd
                // Collect flat cell stream for this logical line
                val maxCells = (groupEnd - groupStart + 1) * cols
                val lCp = IntArray(maxCells)
                val lFg = IntArray(maxCells)
                val lBg = IntArray(maxCells)
                val lAt = ShortArray(maxCells)
                var len = 0
                var cursorLogicalOffset = -1

                for (r in groupStart..groupEnd) {
                    val src = getTranscriptRow(r)
                    val isLastInGroup = (r == groupEnd)
                    // For non-final wrapped rows, keep full width (except trailing space left by wide-char wrap);
                    // for final row, trim trailing default blank spaces unless cursor sits past them.
                    var rowEnd = src.cols
                    if (isLastInGroup) {
                        var lastUsed = src.cols - 1
                        while (lastUsed >= 0 && isDefaultBlankCell(src, lastUsed)) {
                            lastUsed--
                        }
                        rowEnd = lastUsed + 1
                        if (cursorInGroup && r == cursorAbs && clampedCursorCol + 1 > rowEnd) {
                            rowEnd = clampedCursorCol
                        }
                    } else {
                        // If a wide character forced an early wrap leaving a dummy space in the last col, skip it
                        if (src.cols >= 2 && isDefaultBlankCell(src, src.cols - 1)) {
                            val nextRow = getTranscriptRow(r + 1)
                            if (nextRow.cols > 0 && (nextRow.attrs[0].toInt() and CellAttrs.WIDE_LEAD) != 0) {
                                rowEnd = src.cols - 1
                            }
                        }
                    }

                    if (cursorInGroup && r == cursorAbs) {
                        cursorLogicalOffset = len + min(clampedCursorCol, rowEnd)
                    }

                    for (c in 0 until rowEnd) {
                        lCp[len] = src.codePoints[c]
                        lFg[len] = src.fgColors[c]
                        lBg[len] = src.bgColors[c]
                        lAt[len] = src.attrs[c]
                        len++
                    }
                }

                // Emit re-wrapped physical rows of width targetCols
                if (len == 0) {
                    val emptyRow = TerminalRow(targetCols)
                    if (cursorInGroup) {
                        newCursorAbsRow = reflowedRows.size
                        newCursorCol = 0
                    }
                    reflowedRows.add(emptyRow)
                } else {
                    var curRow = TerminalRow(targetCols)
                    var outCol = 0
                    var i = 0
                    var cursorPlaced = false

                    while (i < len) {
                        val at = lAt[i].toInt()
                        val isWideLead = (at and CellAttrs.WIDE_LEAD) != 0 && (i + 1 < len) &&
                            ((lAt[i + 1].toInt() and CellAttrs.WIDE_TRAIL) != 0)
                        val cellSpan = if (isWideLead) 2 else 1

                        if (outCol + cellSpan > targetCols && outCol > 0) {
                            curRow.lineWrapped = true
                            reflowedRows.add(curRow)
                            curRow = TerminalRow(targetCols)
                            outCol = 0
                        }

                        if (cursorInGroup && !cursorPlaced && cursorLogicalOffset in i until (i + cellSpan)) {
                            newCursorAbsRow = reflowedRows.size
                            newCursorCol = outCol.coerceIn(0, targetCols - 1)
                            cursorPlaced = true
                        }

                        if (cellSpan == 2 && targetCols >= 2) {
                            curRow.codePoints[outCol] = lCp[i]
                            curRow.fgColors[outCol] = lFg[i]
                            curRow.bgColors[outCol] = lBg[i]
                            curRow.attrs[outCol] = lAt[i]
                            curRow.codePoints[outCol + 1] = lCp[i + 1]
                            curRow.fgColors[outCol + 1] = lFg[i + 1]
                            curRow.bgColors[outCol + 1] = lBg[i + 1]
                            curRow.attrs[outCol + 1] = lAt[i + 1]
                            outCol += 2
                            i += 2
                        } else {
                            curRow.codePoints[outCol] = lCp[i]
                            curRow.fgColors[outCol] = lFg[i]
                            curRow.bgColors[outCol] = lBg[i]
                            curRow.attrs[outCol] = (lAt[i].toInt() and (CellAttrs.WIDE_LEAD or CellAttrs.WIDE_TRAIL).inv()).toShort()
                            outCol += 1
                            i += 1
                        }
                    }

                    // Handle cursor sitting immediately after last printed character (at offset == len)
                    if (cursorInGroup && !cursorPlaced) {
                        if (outCol >= targetCols) {
                            curRow.lineWrapped = true
                            reflowedRows.add(curRow)
                            curRow = TerminalRow(targetCols)
                            outCol = 0
                        }
                        newCursorAbsRow = reflowedRows.size
                        newCursorCol = outCol.coerceIn(0, targetCols - 1)
                    }
                    curRow.lineWrapped = false
                    reflowedRows.add(curRow)
                }
            }
        }

        val activeLines = reflowedRows.size
        val newCap = targetRows + maxScrollback
        val newRing = arrayOfNulls<TerminalRow>(newCap)

        val totalToKeep = min(activeLines, newCap)
        val dropCount = activeLines - totalToKeep
        val newScrollback: Int
        val finalCursorRow: Int

        if (totalToKeep <= targetRows) {
            newScrollback = 0
            for (i in 0 until totalToKeep) {
                newRing[i] = reflowedRows[dropCount + i]
            }
            for (i in totalToKeep until targetRows) {
                newRing[i] = TerminalRow(targetCols)
            }
            finalCursorRow = (newCursorAbsRow - dropCount).coerceIn(0, targetRows - 1)
        } else {
            newScrollback = totalToKeep - targetRows
            for (i in 0 until totalToKeep) {
                val srcRow = reflowedRows[dropCount + i]
                val offsetFromScreenTop = i - newScrollback
                var rIdx = offsetFromScreenTop % newCap
                if (rIdx < 0) rIdx += newCap
                newRing[rIdx] = srcRow
            }
            finalCursorRow = (newCursorAbsRow - dropCount - newScrollback).coerceIn(0, targetRows - 1)
        }

        screenRows = targetRows
        cols = targetCols
        capacity = newCap
        ring = newRing
        topIndex = 0
        scrollbackCount = newScrollback
        return finalCursorRow to newCursorCol.coerceIn(0, targetCols - 1)
    }

    private fun isDefaultBlankCell(row: TerminalRow, c: Int): Boolean {
        return row.codePoints[c] == ' '.code &&
            row.bgColors[c] == TerminalColors.COLOR_DEFAULT_BG &&
            row.attrs[c].toInt() == 0
    }

    private fun isRowBlank(row: TerminalRow): Boolean {
        for (c in 0 until row.cols) {
            if (!isDefaultBlankCell(row, c)) return false
        }
        return true
    }

    fun extractText(startAbsRow: Int, startCol: Int, endAbsRow: Int, endCol: Int): String {
        val total = totalTranscriptRows
        if (total == 0) return ""
        var r1 = startAbsRow.coerceIn(0, total - 1)
        var c1 = startCol.coerceIn(0, cols - 1)
        var r2 = endAbsRow.coerceIn(0, total - 1)
        var c2 = endCol.coerceIn(0, cols - 1)
        if (r1 > r2 || (r1 == r2 && c1 > c2)) {
            val tr = r1; r1 = r2; r2 = tr
            val tc = c1; c1 = c2; c2 = tc
        }

        val sb = StringBuilder()
        for (r in r1..r2) {
            val row = getTranscriptRow(r)
            val from = if (r == r1) c1 else 0
            val to = if (r == r2) min(c2 + 1, row.cols) else row.cols
            val lineSb = StringBuilder()
            for (c in from until to) {
                if ((row.attrs[c].toInt() and CellAttrs.WIDE_TRAIL) != 0) continue
                val cp = row.codePoints[c]
                lineSb.appendCodePoint(if (cp == 0) ' '.code else cp)
            }
            val text = if (r < r2 && !row.lineWrapped) lineSb.toString().trimEnd() else lineSb.toString().trimEnd()
            sb.append(text)
            if (r < r2 && !row.lineWrapped) {
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    fun search(query: String, ignoreCase: Boolean = true): List<SearchMatch> {
        if (query.isEmpty()) return emptyList()
        val matches = ArrayList<SearchMatch>()
        val total = totalTranscriptRows
        val needle = if (ignoreCase) query.lowercase() else query
        for (r in 0 until total) {
            val row = getTranscriptRow(r)
            val line = row.toPlainString(trimTrailingSpaces = true)
            if (line.isEmpty()) continue
            val haystack = if (ignoreCase) line.lowercase() else line
            var idx = haystack.indexOf(needle, 0)
            while (idx >= 0) {
                matches.add(SearchMatch(r, idx, idx + needle.length))
                idx = haystack.indexOf(needle, idx + max(1, needle.length))
            }
        }
        return matches
    }
}
