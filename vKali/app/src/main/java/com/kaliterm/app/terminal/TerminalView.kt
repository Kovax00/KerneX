package com.kaliterm.app.terminal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import androidx.core.content.res.ResourcesCompat
import com.kaliterm.app.R
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Custom hardware-accelerated Android Canvas Terminal View.
 * Features JetBrains Mono typography, 24-bit TrueColor, smooth scrollback fling,
 * pinch-to-zoom with live TIOCSWINSZ resize, long-press selection & URL detection,
 * search highlights, and full IME + hardware keyboard + sticky Ctrl/Alt support.
 */
class TerminalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface ViewListener {
        fun onSelectionAction(selectedText: String, detectedUrl: String?)
        fun onSelectionCleared() {}
        fun onFontSizeChanged(newSp: Float)
        fun consumeStickyModifiers(): Pair<Boolean, Boolean> // (ctrlActive, altActive)
    }

    var viewListener: ViewListener? = null

    var session: TerminalSession? = null
        private set

    var theme: TerminalColors.Theme = TerminalColors.DEBIAN_DARK
        set(value) {
            field = value
            invalidate()
        }

    var cursorStyleOverride: TerminalEmulator.CursorStyle? = null
        set(value) {
            field = value
            invalidate()
        }

    var cursorBlinkEnabled: Boolean = true
        set(value) {
            field = value
            cursorBlinkVisible = true
            invalidate()
        }

    var fontSizeSp: Float = 9.6f
        set(value) {
            val clamped = value.coerceIn(7f, 32f)
            if (field != clamped) {
                field = clamped
                updateTextMetrics()
                updateTerminalSize()
                val emu = session?.emulator
                if (emu != null) {
                    val maxScroll = emu.activeBuffer.scrollbackCount
                    if (scrollOffsetFromBottom > maxScroll) scrollOffsetFromBottom = maxScroll
                }
                invalidate()
            }
        }

    fun zoomIn(stepSp: Float = 1.5f) {
        fontSizeSp = (fontSizeSp + stepSp).coerceIn(7f, 32f)
        showZoomHud()
        viewListener?.onFontSizeChanged(fontSizeSp)
    }

    fun zoomOut(stepSp: Float = 1.5f) {
        fontSizeSp = (fontSizeSp - stepSp).coerceIn(7f, 32f)
        showZoomHud()
        viewListener?.onFontSizeChanged(fontSizeSp)
    }

    fun resetZoom(defaultSp: Float = 9.6f) {
        fontSizeSp = defaultSp
        showZoomHud()
        viewListener?.onFontSizeChanged(fontSizeSp)
    }

    private var zoomHudText: String? = null
    private val zoomHudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zoomHudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hideZoomHudRunnable = Runnable {
        zoomHudText = null
        invalidate()
    }

    private fun showZoomHud() {
        val (rows, cols) = computeGridDimensions()
        val pct = ((fontSizeSp / 12.0f) * 100f).roundToInt()
        zoomHudText = "$pct%  •  ${"%.1f".format(fontSizeSp)}sp  (${cols}×${rows})"
        blinkHandler.removeCallbacks(hideZoomHudRunnable)
        blinkHandler.postDelayed(hideZoomHudRunnable, 1300)
        invalidate()
    }

    // Typeface family
    private var fontRegular: Typeface = Typeface.MONOSPACE
    private var fontBold: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private var fontItalic: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)
    private var fontBoldItalic: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val bgPaint = Paint()
    private val cursorPaint = Paint()
    private val selectionPaint = Paint()
    private val searchPaint = Paint()
    private val searchActivePaint = Paint()
    private val scrollbarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint()

    // Cell metrics
    private var cellWidth: Float = 20f
    private var cellHeight: Float = 40f
    private var fontAscent: Float = 30f
    private var paddingH: Float = 8f
    private var paddingV: Float = 6f

    // Scrollback state: topVisibleRow is transcript index of top row on screen
    private var scrollOffsetFromBottom: Int = 0 // 0 = pinned to live bottom
    private val scroller = OverScroller(context)

    // Selection state (absolute transcript coordinates)
    private enum class SelectionDragMode { NONE, DRAG_START, DRAG_END, DRAG_FROM_LONGPRESS }

    private var selecting: Boolean = false
    private var selStartRow: Int = -1
    private var selStartCol: Int = -1
    private var selEndRow: Int = -1
    private var selEndCol: Int = -1
    private var selDragMode: SelectionDragMode = SelectionDragMode.NONE
    private var longPressAnchorRow: Int = -1
    private var longPressAnchorCol: Int = -1
    private var longPressMoved: Boolean = false
    private var lastAutoScrollMs: Long = 0L
    private var dragOffsetX: Float = 0f
    private var dragOffsetY: Float = 0f

    // Rendered handle knob centers (updated during onDraw for accurate hit-testing)
    private var startHandleX: Float = -1000f
    private var startHandleY: Float = -1000f
    private var endHandleX: Float = -1000f
    private var endHandleY: Float = -1000f
    private var startHandleVisible: Boolean = false
    private var endHandleVisible: Boolean = false

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handleInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Search matches
    private var searchMatches: List<SearchMatch> = emptyList()
    private var activeSearchIndex: Int = -1

    // Cursor blink timer
    private var cursorBlinkVisible: Boolean = true
    private val blinkHandler = Handler(Looper.getMainLooper())
    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (cursorBlinkEnabled && isAttachedToWindow && hasWindowFocus()) {
                cursorBlinkVisible = !cursorBlinkVisible
                invalidate()
            }
            blinkHandler.postDelayed(this, 530)
        }
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val newSize = (fontSizeSp * detector.scaleFactor).coerceIn(7f, 32f)
            if (kotlin.math.abs(newSize - fontSizeSp) >= 0.1f) {
                fontSizeSp = newSize
                showZoomHud()
                viewListener?.onFontSizeChanged(fontSizeSp)
            }
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            if (!scroller.isFinished) scroller.forceFinished(true)
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (selecting) {
                clearSelection()
                viewListener?.onSelectionCleared()
                return true
            }
            val emu = session?.emulator
            if (emu != null && emu.mouseTrackingMode != 0) {
                val (col, row) = screenCoordsAt(e.x, e.y)
                emu.encodeMouseEvent(0, col + 1, row + 1, true)?.let { session?.write(it) }
                emu.encodeMouseEvent(0, col + 1, row + 1, false)?.let { session?.write(it) }
                return true
            }
            requestFocus()
            showSoftKeyboard()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            selectWordAt(e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val (absRow, col) = transcriptCoordsAt(e.x, e.y)
            longPressAnchorRow = absRow
            longPressAnchorCol = col
            longPressMoved = false
            selectWordAt(e.x, e.y)
            // Keep tracking finger drag immediately after long-press so user can freely drag across lines!
            selDragMode = SelectionDragMode.DRAG_FROM_LONGPRESS
        }

        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            val emu = session?.emulator ?: return false
            if (selDragMode != SelectionDragMode.NONE) {
                return true
            }
            // If app enabled mouse tracking (e.g. htop/vim/less alt screen), send wheel events!
            if (emu.usingAltScreen && emu.mouseTrackingMode != 0) {
                val lines = (distanceY / cellHeight).roundToInt()
                if (lines != 0) {
                    val button = if (lines > 0) 65 else 64
                    val (col, row) = screenCoordsAt(e2.x, e2.y)
                    repeat(min(5, kotlin.math.abs(lines))) {
                        emu.encodeMouseEvent(button, col + 1, row + 1, true)?.let { session?.write(it) }
                    }
                }
                return true
            }
            // If in alt screen without mouse tracking (e.g. less/nano), scroll sends Up/Down arrows
            if (emu.usingAltScreen) {
                val steps = (distanceY / (cellHeight * 1.4f)).roundToInt()
                if (steps != 0) {
                    val key = if (steps > 0) TerminalEmulator.SpecialKey.DOWN else TerminalEmulator.SpecialKey.UP
                    repeat(min(4, kotlin.math.abs(steps))) {
                        session?.write(emu.encodeSpecialKey(key))
                    }
                }
                return true
            }

            scrollAccumulatorY += distanceY
            val deltaRows = (scrollAccumulatorY / cellHeight).toInt()
            if (deltaRows != 0) {
                scrollAccumulatorY -= deltaRows * cellHeight
                val maxScroll = emu.activeBuffer.scrollbackCount
                // Scrolling finger DOWN (distanceY < 0) moves up into older history (increases offset)
                scrollOffsetFromBottom = (scrollOffsetFromBottom - deltaRows).coerceIn(0, maxScroll)
                invalidate()
            }
            return true
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            val emu = session?.emulator ?: return false
            if (selDragMode != SelectionDragMode.NONE || emu.usingAltScreen) return false
            val maxScrollPx = (emu.activeBuffer.scrollbackCount * cellHeight).toInt()
            if (maxScrollPx <= 0) return false
            val startY = (scrollOffsetFromBottom * cellHeight).toInt()
            scroller.fling(0, startY, 0, velocityY.toInt(), 0, 0, 0, maxScrollPx)
            postInvalidateOnAnimation()
            return true
        }
    })

    private var scrollAccumulatorY: Float = 0f

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        loadFonts()
        val density = resources.displayMetrics.density
        paddingH = 6f * density
        paddingV = 4f * density
        updateTextMetrics()
        searchPaint.color = 0x77EAB308
        searchActivePaint.color = 0xCCF97316.toInt()
        scrollbarPaint.color = 0x66FFFFFF
        handleInnerPaint.color = 0xFFFFFFFF.toInt()
        handleStrokePaint.style = Paint.Style.STROKE
        handleStrokePaint.strokeWidth = 2f * density
        handleStrokePaint.color = 0xFF0D1117.toInt()
    }

    private fun loadFonts() {
        try {
            fontRegular = ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular) ?: Typeface.MONOSPACE
            fontBold = ResourcesCompat.getFont(context, R.font.jetbrains_mono_bold) ?: Typeface.create(fontRegular, Typeface.BOLD)
            fontItalic = ResourcesCompat.getFont(context, R.font.jetbrains_mono_italic) ?: Typeface.create(fontRegular, Typeface.ITALIC)
            fontBoldItalic = ResourcesCompat.getFont(context, R.font.jetbrains_mono_bold_italic) ?: Typeface.create(fontRegular, Typeface.BOLD_ITALIC)
        } catch (_: Throwable) {
            fontRegular = Typeface.MONOSPACE
            fontBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            fontItalic = Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)
            fontBoldItalic = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC)
        }
    }

    fun attachSession(newSession: TerminalSession?) {
        session = newSession
        scrollOffsetFromBottom = 0
        clearSelection()
        clearSearch()
        updateTerminalSize()
        invalidate()
    }

    fun onScreenUpdated() {
        val emu = session?.emulator
        if (emu != null) {
            val maxScroll = emu.activeBuffer.scrollbackCount
            if (scrollOffsetFromBottom > maxScroll) {
                scrollOffsetFromBottom = maxScroll
            }
        }
        cursorBlinkVisible = true
        invalidate()
    }

    fun scrollToBottom() {
        scrollOffsetFromBottom = 0
        invalidate()
    }

    fun setSearchResults(matches: List<SearchMatch>, activeIndex: Int) {
        searchMatches = matches
        activeSearchIndex = activeIndex
        if (activeIndex in matches.indices) {
            scrollToTranscriptRow(matches[activeIndex].transcriptRow)
        }
        invalidate()
    }

    fun clearSearch() {
        searchMatches = emptyList()
        activeSearchIndex = -1
        invalidate()
    }

    fun clearSelection() {
        selecting = false
        selStartRow = -1
        selStartCol = -1
        selEndRow = -1
        selEndCol = -1
        selDragMode = SelectionDragMode.NONE
        startHandleVisible = false
        endHandleVisible = false
        invalidate()
    }

    fun getStartHandlePosition(): Pair<Float, Float>? = if (startHandleVisible) startHandleX to startHandleY else null
    fun getEndHandlePosition(): Pair<Float, Float>? = if (endHandleVisible) endHandleX to endHandleY else null
    fun getSelectionTopY(): Float? {
        val emu = session?.emulator ?: return null
        if (!selecting || selStartRow < 0 || selEndRow < 0) return null
        val topTranscriptRow = max(0, emu.activeBuffer.scrollbackCount - scrollOffsetFromBottom)
        val minSelRow = min(selStartRow, selEndRow)
        return paddingV + (minSelRow - topTranscriptRow) * cellHeight
    }
    fun getCellMetrics(): Pair<Float, Float> = cellWidth to cellHeight

    fun getSelectedText(): String {
        val emu = session?.emulator ?: return ""
        if (!selecting || selStartRow < 0 || selEndRow < 0) return ""
        var r1 = selStartRow
        var c1 = selStartCol
        var r2 = selEndRow
        var endCol = selEndCol
        if (r1 > r2 || (r1 == r2 && c1 > endCol)) {
            val tr = r1; r1 = r2; r2 = tr
            val tc = c1; c1 = endCol; endCol = tc
        }
        return synchronized(emu.lock) {
            emu.activeBuffer.extractText(r1, c1, r2, endCol)
        }
    }

    fun setSelectionRange(startAbsRow: Int, startCol: Int, endAbsRow: Int, endCol: Int) {
        val emu = session?.emulator ?: return
        val maxRow = max(0, emu.activeBuffer.totalTranscriptRows - 1)
        val maxCol = max(0, emu.cols - 1)
        selecting = true
        selStartRow = startAbsRow.coerceIn(0, maxRow)
        selStartCol = startCol.coerceIn(0, maxCol)
        selEndRow = endAbsRow.coerceIn(0, maxRow)
        selEndCol = endCol.coerceIn(0, maxCol)
        normalizeSelectionEndpoints()
        invalidate()
        notifySelectionFinished()
    }

    fun selectCurrentLine() {
        val emu = session?.emulator ?: return
        val targetRow = if (selecting && selStartRow >= 0) {
            selStartRow
        } else {
            emu.activeBuffer.scrollbackCount + emu.cursorRow
        }
        synchronized(emu.lock) {
            val row = emu.activeBuffer.getTranscriptRow(targetRow)
            val plain = row.toPlainString(trimTrailingSpaces = true)
            val endCol = max(0, min(row.cols - 1, plain.length - 1))
            selecting = true
            selStartRow = targetRow
            selStartCol = 0
            selEndRow = targetRow
            selEndCol = endCol
        }
        invalidate()
        notifySelectionFinished()
    }

    fun selectAllVisible() {
        val emu = session?.emulator ?: return
        synchronized(emu.lock) {
            val buf = emu.activeBuffer
            val topRow = max(0, buf.scrollbackCount - scrollOffsetFromBottom)
            val bottomRow = min(buf.totalTranscriptRows - 1, topRow + emu.rows - 1)
            var lastNonEmpty = bottomRow
            while (lastNonEmpty > topRow && buf.getTranscriptRow(lastNonEmpty).toPlainString(true).isEmpty()) {
                lastNonEmpty--
            }
            val endPlain = buf.getTranscriptRow(lastNonEmpty).toPlainString(true)
            selecting = true
            selStartRow = topRow
            selStartCol = 0
            selEndRow = lastNonEmpty
            selEndCol = max(0, min(emu.cols - 1, endPlain.length - 1))
        }
        invalidate()
        notifySelectionFinished()
    }

    private fun scrollToTranscriptRow(targetRow: Int) {
        val emu = session?.emulator ?: return
        val total = emu.activeBuffer.totalTranscriptRows
        val desiredTop = (targetRow - emu.rows / 3).coerceIn(0, max(0, total - emu.rows))
        scrollOffsetFromBottom = (emu.activeBuffer.scrollbackCount - desiredTop).coerceIn(0, emu.activeBuffer.scrollbackCount)
    }

    private fun updateTextMetrics() {
        val spPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSizeSp, resources.displayMetrics)
        textPaint.typeface = fontRegular
        textPaint.textSize = spPx
        val fm = textPaint.fontMetrics
        cellWidth = max(4f, textPaint.measureText("M"))
        cellHeight = max(8f, ceil((fm.descent - fm.ascent + fm.leading + 2f).toDouble()).toFloat())
        fontAscent = -fm.ascent + 1f
        linePaint.strokeWidth = max(1.5f, spPx / 12f)
        zoomHudBgPaint.color = 0xDD161B22.toInt()
        zoomHudTextPaint.color = 0xFFE6EDF3.toInt()
        zoomHudTextPaint.typeface = fontBold
        zoomHudTextPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11.5f, resources.displayMetrics)
    }

    fun computeGridDimensions(w: Int = width, h: Int = height): Pair<Int, Int> {
        val usableW = max(1f, w - paddingH * 2f)
        val usableH = max(1f, h - paddingV * 2f)
        val cols = max(16, floor((usableW / cellWidth).toDouble()).toInt())
        val rows = max(4, floor((usableH / cellHeight).toDouble()).toInt())
        return rows to cols
    }

    private fun updateTerminalSize() {
        if (width <= 0 || height <= 0) return
        val (rows, cols) = computeGridDimensions()
        session?.resize(rows, cols, cellWidth.roundToInt(), cellHeight.roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateTerminalSize()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        blinkHandler.removeCallbacks(blinkRunnable)
        blinkHandler.postDelayed(blinkRunnable, 530)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        blinkHandler.removeCallbacks(blinkRunnable)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val emu = session?.emulator
            if (emu != null) {
                val targetRows = (scroller.currY / cellHeight).roundToInt()
                scrollOffsetFromBottom = targetRows.coerceIn(0, emu.activeBuffer.scrollbackCount)
            }
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked

        // 1. If selection handles are visible, check if user grabbed Start or End handle directly!
        if (selecting && action == MotionEvent.ACTION_DOWN && event.pointerCount == 1) {
            val hit = detectSelectionHandleHit(event.x, event.y)
            if (hit != SelectionDragMode.NONE) {
                normalizeSelectionEndpoints()
                selDragMode = hit
                val emu = session?.emulator
                if (emu != null) {
                    val topRow = max(0, emu.activeBuffer.scrollbackCount - scrollOffsetFromBottom)
                    val targetRow = if (hit == SelectionDragMode.DRAG_START) selStartRow else selEndRow
                    val targetCol = if (hit == SelectionDragMode.DRAG_START) selStartCol else selEndCol
                    val anchorX = paddingH + (targetCol + 0.5f) * cellWidth
                    val anchorY = paddingV + ((targetRow - topRow) + 0.5f) * cellHeight
                    dragOffsetX = anchorX - event.x
                    dragOffsetY = anchorY - event.y
                } else {
                    dragOffsetX = 0f
                    dragOffsetY = 0f
                }
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
        }

        // 2. Active handle drag OR continuous drag right after long-press -> free character-by-character selection!
        if (selDragMode != SelectionDragMode.NONE && event.pointerCount == 1) {
            when (action) {
                MotionEvent.ACTION_MOVE -> {
                    handleSelectionDragMove(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    normalizeSelectionEndpoints()
                    selDragMode = SelectionDragMode.NONE
                    parent?.requestDisallowInterceptTouchEvent(false)
                    // Reset GestureDetector internal state (e.g. mInLongPress) cleanly
                    val cancelEvent = MotionEvent.obtain(event)
                    cancelEvent.action = MotionEvent.ACTION_CANCEL
                    gestureDetector.onTouchEvent(cancelEvent)
                    cancelEvent.recycle()
                    invalidate()
                    notifySelectionFinished()
                    return true
                }
            }
        }

        // Multi-touch cancels single-finger handle drag so pinch-to-zoom works smoothly
        if (event.pointerCount > 1 && selDragMode != SelectionDragMode.NONE) {
            normalizeSelectionEndpoints()
            selDragMode = SelectionDragMode.NONE
        }

        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) {
            gestureDetector.onTouchEvent(event)
        }
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && selecting) {
            normalizeSelectionEndpoints()
            selDragMode = SelectionDragMode.NONE
            invalidate()
            notifySelectionFinished()
        }
        return true
    }

    private fun detectSelectionHandleHit(x: Float, y: Float): SelectionDragMode {
        val hitRadiusPx = 38f * resources.displayMetrics.density
        val hitSq = hitRadiusPx * hitRadiusPx
        var bestMode = SelectionDragMode.NONE
        var bestDistSq = Float.MAX_VALUE

        if (startHandleVisible) {
            val dx = x - startHandleX
            val dy = y - startHandleY
            val d2 = dx * dx + dy * dy
            if (d2 <= hitSq && d2 < bestDistSq) {
                bestDistSq = d2
                bestMode = SelectionDragMode.DRAG_START
            }
        }
        if (endHandleVisible) {
            val dx = x - endHandleX
            val dy = y - endHandleY
            val d2 = dx * dx + dy * dy
            if (d2 <= hitSq && d2 < bestDistSq) {
                bestDistSq = d2
                bestMode = SelectionDragMode.DRAG_END
            }
        }
        return bestMode
    }

    private fun handleSelectionDragMove(x: Float, y: Float) {
        val emu = session?.emulator ?: return
        val d = resources.displayMetrics.density
        // Exact 1:1 zero-jump anchor tracking using ACTION_DOWN finger-to-cell delta (with edge snapping at screen bezels)
        val sampleX = when (selDragMode) {
            SelectionDragMode.DRAG_START, SelectionDragMode.DRAG_END -> when {
                x <= paddingH + cellWidth * 0.5f -> x
                x >= width - paddingH - cellWidth * 0.5f -> x
                else -> x + dragOffsetX
            }
            SelectionDragMode.DRAG_FROM_LONGPRESS -> x
            SelectionDragMode.NONE -> return
        }
        val sampleY = when (selDragMode) {
            SelectionDragMode.DRAG_START, SelectionDragMode.DRAG_END -> y + dragOffsetY
            SelectionDragMode.DRAG_FROM_LONGPRESS -> y
            SelectionDragMode.NONE -> return
        }

        // Smooth edge auto-scroll into scrollback history when dragging near top/bottom viewport boundary
        val now = System.currentTimeMillis()
        if (!emu.usingAltScreen && now - lastAutoScrollMs >= 65L) {
            val edgeZone = max(cellHeight * 1.5f, 32f * d)
            val maxScroll = emu.activeBuffer.scrollbackCount
            if (y < edgeZone && scrollOffsetFromBottom < maxScroll) {
                scrollOffsetFromBottom = min(maxScroll, scrollOffsetFromBottom + 1)
                lastAutoScrollMs = now
            } else if (y > height - edgeZone && scrollOffsetFromBottom > 0) {
                scrollOffsetFromBottom = max(0, scrollOffsetFromBottom - 1)
                lastAutoScrollMs = now
            }
        }

        val (absRow, col) = transcriptCoordsAt(sampleX, sampleY)
        when (selDragMode) {
            SelectionDragMode.DRAG_START -> {
                selStartRow = absRow
                selStartCol = col
                // If start handle crosses past end handle, smoothly swap roles so dragging stays continuous!
                if (selStartRow > selEndRow || (selStartRow == selEndRow && selStartCol > selEndCol)) {
                    val tr = selStartRow; selStartRow = selEndRow; selEndRow = tr
                    val tc = selStartCol; selStartCol = selEndCol; selEndCol = tc
                    selDragMode = SelectionDragMode.DRAG_END
                }
            }
            SelectionDragMode.DRAG_END -> {
                selEndRow = absRow
                selEndCol = col
                if (selEndRow < selStartRow || (selEndRow == selStartRow && selEndCol < selStartCol)) {
                    val tr = selStartRow; selStartRow = selEndRow; selEndRow = tr
                    val tc = selStartCol; selStartCol = selEndCol; selEndCol = tc
                    selDragMode = SelectionDragMode.DRAG_START
                }
            }
            SelectionDragMode.DRAG_FROM_LONGPRESS -> {
                if (!longPressMoved && (absRow != longPressAnchorRow || col != longPressAnchorCol)) {
                    longPressMoved = true
                    selStartRow = longPressAnchorRow
                    selStartCol = longPressAnchorCol
                }
                if (longPressMoved) {
                    selEndRow = absRow
                    selEndCol = col
                }
            }
            SelectionDragMode.NONE -> return
        }
        invalidate()
        notifySelectionFinished()
    }

    private fun normalizeSelectionEndpoints() {
        if (selStartRow > selEndRow || (selStartRow == selEndRow && selStartCol > selEndCol)) {
            val tr = selStartRow; selStartRow = selEndRow; selEndRow = tr
            val tc = selStartCol; selStartCol = selEndCol; selEndCol = tc
        }
    }

    private fun screenCoordsAt(x: Float, y: Float): Pair<Int, Int> {
        val emu = session?.emulator ?: return 0 to 0
        val col = floor(((x - paddingH) / cellWidth).toDouble()).toInt().coerceIn(0, emu.cols - 1)
        val row = floor(((y - paddingV) / cellHeight).toDouble()).toInt().coerceIn(0, emu.rows - 1)
        return col to row
    }

    private fun transcriptCoordsAt(x: Float, y: Float): Pair<Int, Int> {
        val emu = session?.emulator ?: return 0 to 0
        val (col, screenRow) = screenCoordsAt(x, y)
        val topTranscriptRow = max(0, emu.activeBuffer.scrollbackCount - scrollOffsetFromBottom)
        val absRow = (topTranscriptRow + screenRow).coerceIn(0, emu.activeBuffer.totalTranscriptRows - 1)
        return absRow to col
    }

    private fun selectWordAt(x: Float, y: Float) {
        val emu = session?.emulator ?: return
        val (absRow, col) = transcriptCoordsAt(x, y)
        synchronized(emu.lock) {
            val row = emu.activeBuffer.getTranscriptRow(absRow)
            var left = col
            var right = col
            fun isWordChar(c: Int): Boolean {
                if (c < 0 || c >= row.cols) return false
                val cp = row.codePoints[c]
                return cp > 0x20 && cp != ' '.code
            }
            if (isWordChar(col)) {
                while (left > 0 && isWordChar(left - 1)) left--
                while (right < row.cols - 1 && isWordChar(right + 1)) right++
            }
            selecting = true
            selStartRow = absRow
            selStartCol = left
            selEndRow = absRow
            selEndCol = right
        }
        invalidate()
        notifySelectionFinished()
    }

    private fun notifySelectionFinished() {
        val emu = session?.emulator ?: return
        if (!selecting || selStartRow < 0 || selEndRow < 0) return
        val selected = getSelectedText()
        val url = emu.detectUrlAt(selStartRow, selStartCol)
        viewListener?.onSelectionAction(selected, url)
    }

    fun showSoftKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!text.isNullOrEmpty()) {
                    sendTypedText(text.toString())
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val emu = session?.emulator ?: return true
                repeat(max(1, beforeLength)) {
                    session?.write(emu.encodeSpecialKey(TerminalEmulator.SpecialKey.BACKSPACE))
                }
                scrollToBottom()
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                return if (event.action == KeyEvent.ACTION_DOWN) {
                    onKeyDown(event.keyCode, event)
                } else {
                    super.sendKeyEvent(event)
                }
            }
        }
    }

    private fun sendTypedText(text: String) {
        val s = session ?: return
        scrollToBottom()
        val (stickyCtrl, stickyAlt) = viewListener?.consumeStickyModifiers() ?: (false to false)

        if ((stickyCtrl || stickyAlt) && text.length == 1) {
            val ch = text[0]
            if (stickyCtrl) {
                val ctrlByte = encodeCtrlChar(ch)
                if (ctrlByte != null) {
                    if (stickyAlt) s.write(byteArrayOf(0x1B, ctrlByte))
                    else s.write(byteArrayOf(ctrlByte))
                    return
                }
            }
            if (stickyAlt) {
                s.write(("\u001B$ch").toByteArray(Charsets.UTF_8))
                return
            }
        }

        // Convert newline from soft keyboard into CR
        val normalized = text.replace("\n", "\r")
        s.writeText(normalized)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val s = session ?: return super.onKeyDown(keyCode, event)
        val emu = s.emulator

        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_BACK
        ) {
            return super.onKeyDown(keyCode, event)
        }

        // Hardware keyboard Ctrl + '+' / '-' / '0' live console zoom & reflow shortcuts
        if (event.isCtrlPressed && !event.isAltPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> {
                    zoomIn()
                    return true
                }
                KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> {
                    zoomOut()
                    return true
                }
                KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> {
                    resetZoom()
                    return true
                }
            }
        }

        val (stickyCtrl, stickyAlt) = viewListener?.consumeStickyModifiers() ?: (false to false)
        val ctrl = event.isCtrlPressed || stickyCtrl
        val alt = event.isAltPressed || stickyAlt
        val shift = event.isShiftPressed

        val special = when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> TerminalEmulator.SpecialKey.ENTER
            KeyEvent.KEYCODE_DEL -> TerminalEmulator.SpecialKey.BACKSPACE
            KeyEvent.KEYCODE_FORWARD_DEL -> TerminalEmulator.SpecialKey.DELETE
            KeyEvent.KEYCODE_TAB -> TerminalEmulator.SpecialKey.TAB
            KeyEvent.KEYCODE_ESCAPE -> TerminalEmulator.SpecialKey.ESC
            KeyEvent.KEYCODE_DPAD_UP -> TerminalEmulator.SpecialKey.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TerminalEmulator.SpecialKey.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TerminalEmulator.SpecialKey.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> TerminalEmulator.SpecialKey.RIGHT
            KeyEvent.KEYCODE_MOVE_HOME -> TerminalEmulator.SpecialKey.HOME
            KeyEvent.KEYCODE_MOVE_END -> TerminalEmulator.SpecialKey.END
            KeyEvent.KEYCODE_PAGE_UP -> TerminalEmulator.SpecialKey.PAGE_UP
            KeyEvent.KEYCODE_PAGE_DOWN -> TerminalEmulator.SpecialKey.PAGE_DOWN
            KeyEvent.KEYCODE_INSERT -> TerminalEmulator.SpecialKey.INSERT
            KeyEvent.KEYCODE_F1 -> TerminalEmulator.SpecialKey.F1
            KeyEvent.KEYCODE_F2 -> TerminalEmulator.SpecialKey.F2
            KeyEvent.KEYCODE_F3 -> TerminalEmulator.SpecialKey.F3
            KeyEvent.KEYCODE_F4 -> TerminalEmulator.SpecialKey.F4
            KeyEvent.KEYCODE_F5 -> TerminalEmulator.SpecialKey.F5
            KeyEvent.KEYCODE_F6 -> TerminalEmulator.SpecialKey.F6
            KeyEvent.KEYCODE_F7 -> TerminalEmulator.SpecialKey.F7
            KeyEvent.KEYCODE_F8 -> TerminalEmulator.SpecialKey.F8
            KeyEvent.KEYCODE_F9 -> TerminalEmulator.SpecialKey.F9
            KeyEvent.KEYCODE_F10 -> TerminalEmulator.SpecialKey.F10
            KeyEvent.KEYCODE_F11 -> TerminalEmulator.SpecialKey.F11
            KeyEvent.KEYCODE_F12 -> TerminalEmulator.SpecialKey.F12
            else -> null
        }

        if (special != null) {
            scrollToBottom()
            s.write(emu.encodeSpecialKey(special, ctrl = ctrl, alt = alt, shift = shift))
            return true
        }

        val unicode = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv())
        if (unicode != 0) {
            scrollToBottom()
            val ch = unicode.toChar()
            if (ctrl) {
                val ctrlByte = encodeCtrlChar(ch)
                if (ctrlByte != null) {
                    if (alt) s.write(byteArrayOf(0x1B, ctrlByte)) else s.write(byteArrayOf(ctrlByte))
                    return true
                }
            }
            if (alt) {
                s.write(("\u001B$ch").toByteArray(Charsets.UTF_8))
                return true
            }
            s.write(String(Character.toChars(unicode)).toByteArray(Charsets.UTF_8))
            return true
        }

        return super.onKeyDown(keyCode, event)
    }

    override fun onDraw(canvas: Canvas) {
        val currentTheme = theme
        canvas.drawColor(currentTheme.background)

        val emu = session?.emulator ?: return
        selectionPaint.color = currentTheme.selection

        synchronized(emu.lock) {
            val buf = emu.activeBuffer
            val visibleRows = emu.rows
            val visibleCols = emu.cols
            val topTranscriptRow = max(0, buf.scrollbackCount - scrollOffsetFromBottom)
            val totalRows = buf.totalTranscriptRows

            // Normalize selection bounds if active
            var sr1 = selStartRow
            var sc1 = selStartCol
            var sr2 = selEndRow
            var sc2 = selEndCol
            if (selecting && (sr1 > sr2 || (sr1 == sr2 && sc1 > sc2))) {
                val tr = sr1; sr1 = sr2; sr2 = tr
                val tc = sc1; sc1 = sc2; sc2 = tc
            }

            // Build fast row lookup for search matches
            val rowMatchesMap = if (searchMatches.isNotEmpty()) {
                searchMatches.withIndex().groupBy { it.value.transcriptRow }
            } else null

            val charBuf = CharArray(2)

            for (screenR in 0 until visibleRows) {
                val absRow = topTranscriptRow + screenR
                if (absRow >= totalRows) break
                val row = buf.getTranscriptRow(absRow)
                val yTop = paddingV + screenR * cellHeight
                val yBottom = yTop + cellHeight
                val yBaseline = yTop + fontAscent

                // 1. Background cells
                for (c in 0 until min(visibleCols, row.cols)) {
                    val attr = row.attrs[c].toInt()
                    val inverse = ((attr and CellAttrs.INVERSE) != 0) xor emu.reverseVideo
                    val fgEnc = if (inverse) row.bgColors[c] else row.fgColors[c]
                    val bgEnc = if (inverse) row.fgColors[c] else row.bgColors[c]

                    val bgResolved = if (inverse) {
                        if (bgEnc == TerminalColors.COLOR_DEFAULT_FG) currentTheme.foreground
                        else TerminalColors.resolveColor(bgEnc, currentTheme, isForeground = true)
                    } else {
                        TerminalColors.resolveColor(bgEnc, currentTheme, isForeground = false)
                    }

                    if (bgResolved != currentTheme.background) {
                        bgPaint.color = bgResolved
                        val xLeft = paddingH + c * cellWidth
                        canvas.drawRect(xLeft, yTop, xLeft + cellWidth + 0.5f, yBottom + 0.5f, bgPaint)
                    }
                    // Suppress unused warning on fgEnc here (used in pass 2)
                    @Suppress("UNUSED_VARIABLE")
                    val unused = fgEnc
                }

                // 2. Search highlight overlay
                rowMatchesMap?.get(absRow)?.forEach { (idx, m) ->
                    val paint = if (idx == activeSearchIndex) searchActivePaint else searchPaint
                    val x1 = paddingH + m.startCol * cellWidth
                    val x2 = paddingH + min(visibleCols, m.endColExclusive) * cellWidth
                    canvas.drawRect(x1, yTop, x2, yBottom, paint)
                }

                // 3. Selection highlight overlay
                if (selecting && absRow in sr1..sr2) {
                    val cFrom = if (absRow == sr1) sc1 else 0
                    val cTo = if (absRow == sr2) sc2 + 1 else visibleCols
                    val x1 = paddingH + cFrom * cellWidth
                    val x2 = paddingH + min(visibleCols, cTo) * cellWidth
                    canvas.drawRect(x1, yTop, x2, yBottom, selectionPaint)
                }

                // 4. Foreground glyphs + underline + strikethrough
                for (c in 0 until min(visibleCols, row.cols)) {
                    val attr = row.attrs[c].toInt()
                    if ((attr and CellAttrs.WIDE_TRAIL) != 0) continue
                    if ((attr and CellAttrs.HIDDEN) != 0) continue

                    val cp = row.codePoints[c]
                    val isSpace = (cp == ' '.code || cp == 0)
                    val hasLineDecor = (attr and (CellAttrs.UNDERLINE or CellAttrs.STRIKETHROUGH)) != 0
                    if (isSpace && !hasLineDecor) continue

                    val bold = (attr and CellAttrs.BOLD) != 0
                    val dim = (attr and CellAttrs.DIM) != 0
                    val italic = (attr and CellAttrs.ITALIC) != 0
                    val inverse = ((attr and CellAttrs.INVERSE) != 0) xor emu.reverseVideo

                    var fgColor = if (inverse) {
                        val enc = row.bgColors[c]
                        if (enc == TerminalColors.COLOR_DEFAULT_BG) currentTheme.background
                        else TerminalColors.resolveColor(enc, currentTheme, isForeground = false)
                    } else {
                        TerminalColors.resolveColor(row.fgColors[c], currentTheme, isForeground = true, boldBright = bold)
                    }
                    if (dim) fgColor = TerminalColors.applyDim(fgColor)

                    val xLeft = paddingH + c * cellWidth
                    val spanCols = if ((attr and CellAttrs.WIDE_LEAD) != 0) 2 else 1

                    if (!isSpace) {
                        textPaint.color = fgColor
                        textPaint.typeface = when {
                            bold && italic -> fontBoldItalic
                            bold -> fontBold
                            italic -> fontItalic
                            else -> fontRegular
                        }
                        val count = Character.toChars(cp, charBuf, 0)
                        canvas.drawText(charBuf, 0, count, xLeft, yBaseline, textPaint)
                    }

                    if ((attr and CellAttrs.UNDERLINE) != 0) {
                        linePaint.color = fgColor
                        val uy = yBottom - 2f
                        canvas.drawLine(xLeft, uy, xLeft + cellWidth * spanCols, uy, linePaint)
                    }
                    if ((attr and CellAttrs.STRIKETHROUGH) != 0) {
                        linePaint.color = fgColor
                        val sy = yTop + cellHeight * 0.52f
                        canvas.drawLine(xLeft, sy, xLeft + cellWidth * spanCols, sy, linePaint)
                    }
                }
            }

            // 5. Cursor rendering (only when live bottom is visible)
            if (emu.cursorVisible && (!cursorBlinkEnabled || cursorBlinkVisible)) {
                val cursorAbsRow = buf.scrollbackCount + emu.cursorRow
                val cursorScreenRow = cursorAbsRow - topTranscriptRow
                if (cursorScreenRow in 0 until visibleRows) {
                    val cx = paddingH + emu.cursorCol * cellWidth
                    val cyTop = paddingV + cursorScreenRow * cellHeight
                    val cyBottom = cyTop + cellHeight
                    val style = cursorStyleOverride ?: emu.cursorStyle

                    cursorPaint.color = currentTheme.cursor
                    when (style) {
                        TerminalEmulator.CursorStyle.BLOCK -> {
                            cursorPaint.alpha = 210
                            canvas.drawRect(cx, cyTop, cx + cellWidth, cyBottom, cursorPaint)
                            // Re-draw character underneath cursor in contrast color for legibility
                            val row = buf.getScreenRow(emu.cursorRow)
                            if (emu.cursorCol < row.cols) {
                                val cp = row.codePoints[emu.cursorCol]
                                if (cp > 0x20) {
                                    textPaint.color = currentTheme.background
                                    textPaint.typeface = fontBold
                                    val cnt = Character.toChars(cp, charBuf, 0)
                                    canvas.drawText(charBuf, 0, cnt, cx, cyTop + fontAscent, textPaint)
                                }
                            }
                        }
                        TerminalEmulator.CursorStyle.UNDERLINE -> {
                            cursorPaint.alpha = 255
                            val h = max(3f, cellHeight * 0.14f)
                            canvas.drawRect(cx, cyBottom - h, cx + cellWidth, cyBottom, cursorPaint)
                        }
                        TerminalEmulator.CursorStyle.BAR -> {
                            cursorPaint.alpha = 255
                            val w = max(3f, cellWidth * 0.18f)
                            canvas.drawRect(cx, cyTop, cx + w, cyBottom, cursorPaint)
                        }
                    }
                }
            }

            // 5.5. Crisp draggable teardrop selection handles (Start + End) for free-form text selection
            startHandleVisible = false
            endHandleVisible = false
            if (selecting && sr1 >= 0 && sr2 >= 0) {
                val d = resources.displayMetrics.density
                val knobR = 9.5f * d
                val barW = 2.5f * d
                handlePaint.color = currentTheme.accent

                // Start handle (left edge of first selected char)
                val startScreenRow = sr1 - topTranscriptRow
                if (startScreenRow in 0 until visibleRows) {
                    val hx = paddingH + sc1.coerceIn(0, visibleCols - 1) * cellWidth
                    val hyTop = paddingV + startScreenRow * cellHeight
                    val hyBottom = hyTop + cellHeight
                    val cx = (hx - knobR * 0.45f).coerceIn(knobR + 2f, width - knobR - 2f)
                    val cy = (hyBottom + knobR * 0.85f).coerceIn(knobR + 2f, height - knobR - 2f)
                    // Vertical anchor line on left edge of start cell
                    canvas.drawRect(hx - barW / 2f, hyTop, hx + barW / 2f, hyBottom + knobR * 0.35f, handlePaint)
                    // Teardrop / circular drag knob
                    canvas.drawCircle(cx, cy, knobR, handlePaint)
                    canvas.drawCircle(cx, cy, knobR, handleStrokePaint)
                    canvas.drawCircle(cx, cy, knobR * 0.32f, handleInnerPaint)
                    startHandleX = cx
                    startHandleY = cy
                    startHandleVisible = true
                }

                // End handle (right edge of last selected char)
                val endScreenRow = sr2 - topTranscriptRow
                if (endScreenRow in 0 until visibleRows) {
                    val hx = paddingH + (sc2.coerceIn(0, visibleCols - 1) + 1) * cellWidth
                    val hyTop = paddingV + endScreenRow * cellHeight
                    val hyBottom = hyTop + cellHeight
                    val cx = (hx + knobR * 0.45f).coerceIn(knobR + 2f, width - knobR - 2f)
                    val cy = (hyBottom + knobR * 0.85f).coerceIn(knobR + 2f, height - knobR - 2f)
                    // Vertical anchor line on right edge of end cell
                    canvas.drawRect(hx - barW / 2f, hyTop, hx + barW / 2f, hyBottom + knobR * 0.35f, handlePaint)
                    // Teardrop / circular drag knob
                    canvas.drawCircle(cx, cy, knobR, handlePaint)
                    canvas.drawCircle(cx, cy, knobR, handleStrokePaint)
                    canvas.drawCircle(cx, cy, knobR * 0.32f, handleInnerPaint)
                    endHandleX = cx
                    endHandleY = cy
                    endHandleVisible = true
                }
            }

            // 6. Subtle scrollback indicator when scrolled up
            if (scrollOffsetFromBottom > 0 && buf.scrollbackCount > 0) {
                val totalH = height - paddingV * 2f
                val ratio = visibleRows.toFloat() / totalRows.toFloat()
                val thumbH = max(32f, totalH * ratio)
                val progress = 1f - (scrollOffsetFromBottom.toFloat() / buf.scrollbackCount.toFloat())
                val thumbTop = paddingV + progress * (totalH - thumbH)
                val barW = 4f * resources.displayMetrics.density
                val rect = RectF(width - barW - 4f, thumbTop, width - 4f, thumbTop + thumbH)
                canvas.drawRoundRect(rect, barW / 2f, barW / 2f, scrollbarPaint)
            }

            // 7. Transient Zoom HUD Pill showing live scale & reflowed cols x rows
            val hud = zoomHudText
            if (hud != null) {
                val d = resources.displayMetrics.density
                val padX = 12f * d
                val padY = 7f * d
                val tw = zoomHudTextPaint.measureText(hud)
                val fm = zoomHudTextPaint.fontMetrics
                val th = fm.descent - fm.ascent
                val pillW = tw + padX * 2f
                val pillH = th + padY * 2f
                val left = (width - pillW) / 2f
                val top = 12f * d
                val pillRect = RectF(left, top, left + pillW, top + pillH)
                canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, zoomHudBgPaint)
                canvas.drawText(hud, left + padX, top + padY - fm.ascent, zoomHudTextPaint)
            }
        }
    }

    companion object {
        fun encodeCtrlChar(ch: Char): Byte? {
            return when (ch) {
                in 'a'..'z' -> (ch.code - 'a'.code + 1).toByte()
                in 'A'..'Z' -> (ch.code - 'A'.code + 1).toByte()
                '@', ' ' -> 0x00
                '[' -> 0x1B
                '\\' -> 0x1C
                ']' -> 0x1D
                '^', '6' -> 0x1E
                '_', '-', '/' -> 0x1F
                '?' -> 0x7F
                else -> null
            }
        }
    }
}
