package com.kaliterm.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.kaliterm.app.core.DebTermPreferences
import com.kaliterm.app.core.DebTermService
import com.kaliterm.app.terminal.SearchMatch
import com.kaliterm.app.terminal.TerminalEmulator
import com.kaliterm.app.terminal.TerminalSession
import com.kaliterm.app.terminal.TerminalView
import java.util.concurrent.Executors

/**
 * Primary workspace Activity for KerneX Kali — Kali Linux Terminal.
 */
class MainActivity : AppCompatActivity(), DebTermService.ServiceListener {

    private lateinit var topBar: LinearLayout
    private lateinit var tabsContainer: LinearLayout
    private lateinit var terminalView: TerminalView
    private lateinit var terminalViewSecondary: TerminalView
    private lateinit var primaryFocusBar: View
    private lateinit var secondaryFocusBar: View
    private lateinit var splitDivider: View
    private lateinit var btnSplitPane: TextView
    private lateinit var searchBar: LinearLayout
    private lateinit var etSearchQuery: EditText
    private lateinit var tvSearchCount: TextView
    private lateinit var selectionActionBar: LinearLayout
    private lateinit var btnSelOpenUrl: TextView
    private lateinit var extraKeysContainer: LinearLayout
    private lateinit var extraKeysRow1: LinearLayout
    private lateinit var extraKeysRow2: LinearLayout

    // First-run Kali Linux bootstrap overlay
    private lateinit var setupOverlay: LinearLayout
    private lateinit var tvSetupAbi: TextView
    private lateinit var tvSetupStatus: TextView
    private lateinit var setupProgressBar: ProgressBar
    private lateinit var tvSetupPercent: TextView
    private lateinit var btnSetupRetry: Button

    private lateinit var prefs: DebTermPreferences
    private var service: DebTermService? = null
    private var bound: Boolean = false
    private var activeSession: TerminalSession? = null
    private var secondarySession: TerminalSession? = null
    private var splitMode: Boolean = false
    private var focusOnSecondary: Boolean = false
    private var bgAlertCheckedThisLaunch: Boolean = false

    private val focusedTerminalView: TerminalView
        get() = if (splitMode && focusOnSecondary) terminalViewSecondary else terminalView

    private val focusedSession: TerminalSession?
        get() = if (splitMode && focusOnSecondary) secondarySession else activeSession

    private var selectedText: String = ""
    private var selectedUrl: String? = null

    // Search state
    private var searchMatches: List<SearchMatch> = emptyList()
    private var searchIndex: Int = -1

    // Sticky Extra-Key modifier states: 0 = OFF, 1 = STICKY (one-shot), 2 = LOCKED
    private var ctrlState: Int = 0
    private var altState: Int = 0
    private var fnMode: Boolean = false
    private var ctrlKeyView: TextView? = null
    private var altKeyView: TextView? = null

    private val setupExecutor = Executors.newSingleThreadExecutor()
    private var setupInProgress = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val local = binder as? DebTermService.LocalBinder ?: return
            val svc = local.getService()
            service = svc
            svc.listener = this@MainActivity
            bound = true
            onServiceReady(svc)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bound = false
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = DebTermPreferences(this)
        bindViews()
        setupToolbarActions()
        setupSearchBar()
        setupSelectionBar()
        setupTerminalView()
        buildExtraKeys()
        applyPreferences()

        // Start & bind persistent Foreground Service
        val svcIntent = Intent(this, DebTermService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svcIntent)
        } else {
            startService(svcIntent)
        }
        bindService(svcIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        requestOptionalPermissions()
    }

    override fun onDestroy() {
        if (bound) {
            service?.listener = null
            unbindService(serviceConnection)
            bound = false
        }
        super.onDestroy()
    }

    private fun bindViews() {
        topBar = findViewById(R.id.topBar)
        tabsContainer = findViewById(R.id.tabsContainer)
        terminalView = findViewById(R.id.terminalView)
        terminalViewSecondary = findViewById(R.id.terminalViewSecondary)
        primaryFocusBar = findViewById(R.id.primaryFocusBar)
        secondaryFocusBar = findViewById(R.id.secondaryFocusBar)
        splitDivider = findViewById(R.id.splitDivider)
        btnSplitPane = findViewById(R.id.btnSplitPane)
        searchBar = findViewById(R.id.searchBar)
        etSearchQuery = findViewById(R.id.etSearchQuery)
        tvSearchCount = findViewById(R.id.tvSearchCount)
        selectionActionBar = findViewById(R.id.selectionActionBar)
        btnSelOpenUrl = findViewById(R.id.btnSelOpenUrl)
        extraKeysContainer = findViewById(R.id.extraKeysContainer)
        extraKeysRow1 = findViewById(R.id.extraKeysRow1)
        extraKeysRow2 = findViewById(R.id.extraKeysRow2)

        setupOverlay = findViewById(R.id.setupOverlay)
        tvSetupAbi = findViewById(R.id.tvSetupAbi)
        tvSetupStatus = findViewById(R.id.tvSetupStatus)
        setupProgressBar = findViewById(R.id.setupProgressBar)
        tvSetupPercent = findViewById(R.id.tvSetupPercent)
        btnSetupRetry = findViewById(R.id.btnSetupRetry)
    }

    private fun setupToolbarActions() {
        findViewById<View>(R.id.btnNewTab).setOnClickListener {
            createNewTerminalTab()
        }
        btnSplitPane.setOnClickListener {
            toggleSplitPane()
        }
        findViewById<View>(R.id.btnZoomOut).apply {
            setOnClickListener {
                if (prefs.hapticFeedback) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                zoomBothPanes(-1.5f)
            }
            setOnLongClickListener {
                resetZoomBothPanes()
                true
            }
        }
        findViewById<View>(R.id.btnZoomIn).apply {
            setOnClickListener {
                if (prefs.hapticFeedback) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                zoomBothPanes(+1.5f)
            }
            setOnLongClickListener {
                resetZoomBothPanes()
                true
            }
        }
        findViewById<View>(R.id.btnAiAgents).setOnClickListener {
            val svc = service ?: return@setOnClickListener
            if (!svc.installer.isInstalled()) return@setOnClickListener
            AiAgentsSheet.show(this, svc.installer.rootfsDir) { title, cmd ->
                createNewTerminalTab(initialTitle = title, initialCommand = cmd)
            }
        }
        findViewById<View>(R.id.btnSearch).setOnClickListener {
            toggleSearchBar()
        }
        findViewById<View>(R.id.btnAptManager).setOnClickListener {
            val svc = service ?: return@setOnClickListener
            if (!svc.installer.isInstalled()) return@setOnClickListener
            AptManagerSheet.show(this, svc.environment) { title, cmd ->
                createNewTerminalTab(initialTitle = title, initialCommand = cmd)
            }
        }
        findViewById<View>(R.id.btnFileBrowser).setOnClickListener {
            val svc = service ?: return@setOnClickListener
            if (!svc.installer.isInstalled()) return@setOnClickListener
            FileBrowserSheet.show(this, svc.installer.rootfsDir) { guestDir ->
                createNewTerminalTab(workingDir = guestDir, initialTitle = guestDir.substringAfterLast('/').ifEmpty { "/" })
            }
        }
        findViewById<View>(R.id.btnDashboard).setOnClickListener {
            val svc = service ?: return@setOnClickListener
            if (!svc.installer.isInstalled()) return@setOnClickListener
            SystemDashboardSheet.show(this, svc) {
                // Factory reset Kali Linux rootfs
                svc.terminateAllSessions()
                activeSession = null
                terminalView.attachSession(null)
                runRootfsBootstrap(svc, forceReinstall = true)
            }
        }
        findViewById<View>(R.id.btnSnippets).setOnClickListener {
            SnippetsSheet.show(this, prefs) { cmd, runImmediately ->
                val session = focusedSession ?: return@show
                focusedTerminalView.scrollToBottom()
                if (runImmediately) {
                    session.writeText("$cmd\r")
                } else {
                    session.writeText(cmd)
                }
            }
        }
        findViewById<View>(R.id.btnSettings).setOnClickListener {
            SettingsSheet.show(this, prefs) {
                applyPreferences()
            }
        }
        btnSetupRetry.setOnClickListener {
            service?.let { runRootfsBootstrap(it, forceReinstall = true) }
        }
    }

    private fun setupSearchBar() {
        etSearchQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                performTerminalSearch(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        findViewById<TextView>(R.id.btnSearchPrev).setOnClickListener {
            if (searchMatches.isNotEmpty()) {
                searchIndex = if (searchIndex <= 0) searchMatches.size - 1 else searchIndex - 1
                updateSearchHighlight()
            }
        }
        findViewById<TextView>(R.id.btnSearchNext).setOnClickListener {
            if (searchMatches.isNotEmpty()) {
                searchIndex = (searchIndex + 1) % searchMatches.size
                updateSearchHighlight()
            }
        }
        findViewById<ImageButton>(R.id.btnSearchClose).setOnClickListener {
            closeSearchBar()
        }
    }

    private fun toggleSearchBar() {
        if (searchBar.visibility == View.VISIBLE) {
            closeSearchBar()
        } else {
            searchBar.visibility = View.VISIBLE
            etSearchQuery.requestFocus()
        }
    }

    private fun closeSearchBar() {
        searchBar.visibility = View.GONE
        etSearchQuery.setText("")
        searchMatches = emptyList()
        searchIndex = -1
        terminalView.clearSearch()
        terminalView.requestFocus()
    }

    private fun performTerminalSearch(query: String) {
        val emu = focusedSession?.emulator ?: return
        if (query.isEmpty()) {
            searchMatches = emptyList()
            searchIndex = -1
            tvSearchCount.text = "0/0"
            focusedTerminalView.clearSearch()
            return
        }
        searchMatches = synchronized(emu.lock) {
            emu.activeBuffer.search(query, ignoreCase = true)
        }
        searchIndex = if (searchMatches.isNotEmpty()) searchMatches.size - 1 else -1
        updateSearchHighlight()
    }

    private fun updateSearchHighlight() {
        if (searchMatches.isEmpty() || searchIndex !in searchMatches.indices) {
            tvSearchCount.text = "0/0"
            focusedTerminalView.clearSearch()
        } else {
            tvSearchCount.text = "${searchIndex + 1}/${searchMatches.size}"
            focusedTerminalView.setSearchResults(searchMatches, searchIndex)
        }
    }

    private fun setupSelectionBar() {
        findViewById<TextView>(R.id.btnSelCopy).setOnClickListener {
            val text = focusedTerminalView.getSelectedText().ifEmpty { selectedText }
            if (text.isNotEmpty()) {
                copyToClipboard(text)
                Toast.makeText(this, "Copiado (${text.length} caracteres)", Toast.LENGTH_SHORT).show()
            }
            dismissSelection()
        }
        findViewById<TextView>(R.id.btnSelLine).setOnClickListener {
            focusedTerminalView.selectCurrentLine()
        }
        findViewById<TextView>(R.id.btnSelAll).setOnClickListener {
            focusedTerminalView.selectAllVisible()
        }
        findViewById<TextView>(R.id.btnSelPaste).setOnClickListener {
            pasteFromClipboard()
            dismissSelection()
        }
        btnSelOpenUrl.setOnClickListener {
            selectedUrl?.let { url ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: Throwable) {
                    Toast.makeText(this, "Cannot open URL: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            dismissSelection()
        }
        findViewById<TextView>(R.id.btnSelClear).setOnClickListener {
            dismissSelection()
        }
    }

    private fun dismissSelection() {
        selectionActionBar.visibility = View.GONE
        selectedText = ""
        selectedUrl = null
        terminalView.clearSelection()
        terminalViewSecondary.clearSelection()
    }

    private fun setupTerminalView() {
        fun makeListener(isSecondary: Boolean) = object : TerminalView.ViewListener {
            override fun onSelectionAction(selectedText: String, detectedUrl: String?) {
                setFocusedPane(isSecondary)
                this@MainActivity.selectedText = selectedText
                this@MainActivity.selectedUrl = detectedUrl
                btnSelOpenUrl.visibility = if (detectedUrl != null) View.VISIBLE else View.GONE
                // Smart auto-dock: avoid covering selected text or handles at the top of the terminal
                val activeTv = if (isSecondary) terminalViewSecondary else terminalView
                val lp = selectionActionBar.layoutParams as? android.widget.FrameLayout.LayoutParams
                if (lp != null && activeTv.height > 0) {
                    val topY = activeTv.getSelectionTopY() ?: 0f
                    val desiredGravity = if (!isSecondary && topY < activeTv.height * 0.35f) {
                        android.view.Gravity.BOTTOM or android.view.Gravity.END
                    } else {
                        android.view.Gravity.TOP or android.view.Gravity.END
                    }
                    if (lp.gravity != desiredGravity) {
                        lp.gravity = desiredGravity
                        selectionActionBar.layoutParams = lp
                    }
                }
                selectionActionBar.visibility = View.VISIBLE
            }

            override fun onSelectionCleared() {
                selectionActionBar.visibility = View.GONE
                selectedText = ""
                selectedUrl = null
            }

            override fun onFontSizeChanged(newSp: Float) {
                prefs.fontSizeSp = newSp
                val other = if (isSecondary) terminalView else terminalViewSecondary
                if (kotlin.math.abs(other.fontSizeSp - newSp) >= 0.05f) {
                    other.fontSizeSp = newSp
                }
            }

            override fun consumeStickyModifiers(): Pair<Boolean, Boolean> {
                val ctrlActive = ctrlState > 0
                val altActive = altState > 0
                if (ctrlState == 1) ctrlState = 0
                if (altState == 1) altState = 0
                updateModifierKeyVisuals()
                return ctrlActive to altActive
            }
        }
        terminalView.viewListener = makeListener(isSecondary = false)
        terminalViewSecondary.viewListener = makeListener(isSecondary = true)
        terminalView.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) setFocusedPane(false) }
        terminalViewSecondary.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) setFocusedPane(true) }
    }

    private fun setFocusedPane(secondary: Boolean) {
        focusOnSecondary = secondary && splitMode
        updateSplitFocusIndicators()
    }

    private fun updateSplitFocusIndicators() {
        if (!splitMode) {
            primaryFocusBar.visibility = View.GONE
            secondaryFocusBar.visibility = View.GONE
            splitDivider.visibility = View.GONE
            btnSplitPane.background = ContextCompat.getDrawable(this, R.drawable.bg_extra_key)
            btnSplitPane.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            return
        }
        primaryFocusBar.visibility = View.VISIBLE
        secondaryFocusBar.visibility = View.VISIBLE
        splitDivider.visibility = View.VISIBLE
        val activeColor = prefs.theme.accent
        val inactiveColor = ContextCompat.getColor(this, R.color.border_subtle)
        primaryFocusBar.setBackgroundColor(if (!focusOnSecondary) activeColor else inactiveColor)
        secondaryFocusBar.setBackgroundColor(if (focusOnSecondary) activeColor else inactiveColor)
        btnSplitPane.background = ContextCompat.getDrawable(this, R.drawable.bg_extra_key_active)
        btnSplitPane.setTextColor(Color.WHITE)
    }

    fun toggleSplitPane() {
        val svc = service ?: return
        if (!svc.installer.isInstalled()) return
        splitMode = !splitMode
        if (splitMode) {
            // Attach another existing session or spawn a fresh second Kali Linux session for the bottom pane
            val candidate = secondarySession?.takeIf { it in svc.sessions && it != activeSession }
                ?: svc.sessions.firstOrNull { it != activeSession }
                ?: run {
                    val (r, c) = terminalView.computeGridDimensions()
                    svc.createSession(rows = (r / 2).coerceAtLeast(6), cols = c, initialTitle = "split #2")
                }
            secondarySession = candidate
            terminalViewSecondary.visibility = View.VISIBLE
            terminalViewSecondary.attachSession(candidate)
            focusOnSecondary = true
            terminalViewSecondary.requestFocus()
        } else {
            terminalViewSecondary.visibility = View.GONE
            terminalViewSecondary.attachSession(null)
            focusOnSecondary = false
            terminalView.requestFocus()
        }
        updateSplitFocusIndicators()
        rebuildTabs()
    }

    private fun zoomBothPanes(deltaSp: Float) {
        if (deltaSp > 0f) {
            focusedTerminalView.zoomIn(deltaSp)
        } else {
            focusedTerminalView.zoomOut(-deltaSp)
        }
        val targetSp = focusedTerminalView.fontSizeSp
        terminalView.fontSizeSp = targetSp
        terminalViewSecondary.fontSizeSp = targetSp
        prefs.fontSizeSp = targetSp
    }

    private fun resetZoomBothPanes() {
        val defaultSp = DebTermPreferences.DEFAULT_FONT_SIZE_SP
        focusedTerminalView.resetZoom(defaultSp)
        terminalView.fontSizeSp = defaultSp
        terminalViewSecondary.fontSizeSp = defaultSp
        prefs.fontSizeSp = defaultSp
    }

    private fun buildExtraKeys() {
        extraKeysRow1.removeAllViews()
        extraKeysRow2.removeAllViews()
        ctrlKeyView = null
        altKeyView = null

        val dp = resources.displayMetrics.density
        val marginPx = (2 * dp).toInt()

        fun addKey(
            row: LinearLayout,
            label: String,
            onClick: () -> Unit,
            onLongClick: (() -> Unit)? = null
        ): TextView {
            val tv = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key)
                setOnClickListener {
                    if (prefs.hapticFeedback) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
                if (onLongClick != null) {
                    setOnLongClickListener {
                        if (prefs.hapticFeedback) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onLongClick()
                        true
                    }
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = marginPx
                marginEnd = marginPx
            })
            return tv
        }

        fun sendSpecial(key: TerminalEmulator.SpecialKey) {
            val s = focusedSession ?: return
            focusedTerminalView.scrollToBottom()
            val (ctrl, alt) = consumeSticky()
            s.write(s.emulator.encodeSpecialKey(key, ctrl = ctrl, alt = alt))
        }

        fun sendLiteral(str: String) {
            val s = focusedSession ?: return
            focusedTerminalView.scrollToBottom()
            val (ctrl, alt) = consumeSticky()
            if (ctrl && str.length == 1) {
                val cb = TerminalView.encodeCtrlChar(str[0])
                if (cb != null) {
                    s.write(if (alt) byteArrayOf(0x1B, cb) else byteArrayOf(cb))
                    return
                }
            }
            s.writeText(if (alt) "\u001B$str" else str)
        }

        if (!fnMode) {
            // Standard Developer 2-Row Layout
            addKey(extraKeysRow1, "ESC", { sendSpecial(TerminalEmulator.SpecialKey.ESC) })
            addKey(extraKeysRow1, "TAB", { sendSpecial(TerminalEmulator.SpecialKey.TAB) })
            ctrlKeyView = addKey(
                extraKeysRow1,
                "CTRL",
                onClick = {
                    ctrlState = if (ctrlState == 0) 1 else 0
                    updateModifierKeyVisuals()
                },
                onLongClick = {
                    ctrlState = if (ctrlState == 2) 0 else 2
                    updateModifierKeyVisuals()
                }
            )
            altKeyView = addKey(
                extraKeysRow1,
                "ALT",
                onClick = {
                    altState = if (altState == 0) 1 else 0
                    updateModifierKeyVisuals()
                },
                onLongClick = {
                    altState = if (altState == 2) 0 else 2
                    updateModifierKeyVisuals()
                }
            )
            addKey(extraKeysRow1, "/", { sendLiteral("/") })
            addKey(extraKeysRow1, "-", { sendLiteral("-") })
            addKey(extraKeysRow1, "|", { sendLiteral("|") })
            addKey(extraKeysRow1, "~", { sendLiteral("~") })
            addKey(extraKeysRow1, "PASTE", { pasteFromClipboard() })

            addKey(extraKeysRow2, "HOME", { sendSpecial(TerminalEmulator.SpecialKey.HOME) })
            addKey(extraKeysRow2, "END", { sendSpecial(TerminalEmulator.SpecialKey.END) })
            addKey(extraKeysRow2, "PGUP", { sendSpecial(TerminalEmulator.SpecialKey.PAGE_UP) })
            addKey(extraKeysRow2, "PGDN", { sendSpecial(TerminalEmulator.SpecialKey.PAGE_DOWN) })
            addKey(extraKeysRow2, "←", { sendSpecial(TerminalEmulator.SpecialKey.LEFT) })
            addKey(extraKeysRow2, "↓", { sendSpecial(TerminalEmulator.SpecialKey.DOWN) })
            addKey(extraKeysRow2, "↑", { sendSpecial(TerminalEmulator.SpecialKey.UP) })
            addKey(extraKeysRow2, "→", { sendSpecial(TerminalEmulator.SpecialKey.RIGHT) })
            addKey(extraKeysRow2, "FN", { fnMode = true; buildExtraKeys() })
        } else {
            // Function Keys & Signal Shortcuts Mode
            addKey(extraKeysRow1, "F1", { sendSpecial(TerminalEmulator.SpecialKey.F1) })
            addKey(extraKeysRow1, "F2", { sendSpecial(TerminalEmulator.SpecialKey.F2) })
            addKey(extraKeysRow1, "F3", { sendSpecial(TerminalEmulator.SpecialKey.F3) })
            addKey(extraKeysRow1, "F4", { sendSpecial(TerminalEmulator.SpecialKey.F4) })
            addKey(extraKeysRow1, "F5", { sendSpecial(TerminalEmulator.SpecialKey.F5) })
            addKey(extraKeysRow1, "F6", { sendSpecial(TerminalEmulator.SpecialKey.F6) })
            addKey(extraKeysRow1, "INS", { sendSpecial(TerminalEmulator.SpecialKey.INSERT) })
            addKey(extraKeysRow1, "DEL", { sendSpecial(TerminalEmulator.SpecialKey.DELETE) })
            addKey(extraKeysRow1, "^C", { focusedSession?.write(byteArrayOf(0x03)) })

            addKey(extraKeysRow2, "F7", { sendSpecial(TerminalEmulator.SpecialKey.F7) })
            addKey(extraKeysRow2, "F8", { sendSpecial(TerminalEmulator.SpecialKey.F8) })
            addKey(extraKeysRow2, "F9", { sendSpecial(TerminalEmulator.SpecialKey.F9) })
            addKey(extraKeysRow2, "F10", { sendSpecial(TerminalEmulator.SpecialKey.F10) })
            addKey(extraKeysRow2, "F11", { sendSpecial(TerminalEmulator.SpecialKey.F11) })
            addKey(extraKeysRow2, "F12", { sendSpecial(TerminalEmulator.SpecialKey.F12) })
            addKey(extraKeysRow2, "^D", { focusedSession?.write(byteArrayOf(0x04)) })
            addKey(extraKeysRow2, "^Z", { focusedSession?.write(byteArrayOf(0x1A)) })
            val fnBtn = addKey(extraKeysRow2, "FN", { fnMode = false; buildExtraKeys() })
            fnBtn.background = ContextCompat.getDrawable(this, R.drawable.bg_extra_key_active)
            fnBtn.setTextColor(Color.WHITE)
        }
        updateModifierKeyVisuals()
    }

    private fun consumeSticky(): Pair<Boolean, Boolean> {
        val c = ctrlState > 0
        val a = altState > 0
        if (ctrlState == 1) ctrlState = 0
        if (altState == 1) altState = 0
        updateModifierKeyVisuals()
        return c to a
    }

    private fun updateModifierKeyVisuals() {
        ctrlKeyView?.let { tv ->
            tv.text = if (ctrlState == 2) "CTRL*" else "CTRL"
            tv.background = ContextCompat.getDrawable(
                this,
                if (ctrlState > 0) R.drawable.bg_extra_key_active else R.drawable.bg_extra_key
            )
            tv.setTextColor(if (ctrlState > 0) Color.WHITE else ContextCompat.getColor(this, R.color.text_primary))
        }
        altKeyView?.let { tv ->
            tv.text = if (altState == 2) "ALT*" else "ALT"
            tv.background = ContextCompat.getDrawable(
                this,
                if (altState > 0) R.drawable.bg_extra_key_active else R.drawable.bg_extra_key
            )
            tv.setTextColor(if (altState > 0) Color.WHITE else ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun applyPreferences() {
        val theme = prefs.theme
        for (tv in listOf(terminalView, terminalViewSecondary)) {
            tv.theme = theme
            tv.fontSizeSp = prefs.fontSizeSp
            tv.cursorStyleOverride = prefs.cursorStyle
            tv.cursorBlinkEnabled = prefs.cursorBlink
        }
        extraKeysContainer.visibility = if (prefs.showExtraKeys) View.VISIBLE else View.GONE
        extraKeysContainer.setBackgroundColor(theme.surfaceBg)
        topBar.setBackgroundColor(theme.surfaceBg)
        window.statusBarColor = theme.surfaceBg
        window.navigationBarColor = theme.surfaceBg
        if (prefs.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        updateSplitFocusIndicators()
    }

    private fun onServiceReady(svc: DebTermService) {
        if (!svc.installer.isInstalled()) {
            runRootfsBootstrap(svc, forceReinstall = false)
            return
        }
        setupOverlay.visibility = View.GONE
        if (svc.sessions.isEmpty()) {
            createNewTerminalTab()
        } else {
            selectSession(activeSession?.takeIf { it in svc.sessions } ?: svc.sessions.first())
            rebuildTabs()
        }
        maybeShowBackgroundSetupAlert()
    }

    private fun maybeShowBackgroundSetupAlert() {
        if (bgAlertCheckedThisLaunch || suppressStartupBackgroundAlert) return
        bgAlertCheckedThisLaunch = true
        if (BackgroundSetupDialog.shouldShowOnStartup(this, prefs)) {
            terminalView.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    BackgroundSetupDialog.show(this, prefs)
                }
            }, 900)
        }
    }

    private fun runRootfsBootstrap(svc: DebTermService, forceReinstall: Boolean) {
        if (setupInProgress) return
        setupInProgress = true
        val abi = svc.installer.detectDeviceAbi()
        setupOverlay.visibility = View.VISIBLE
        btnSetupRetry.visibility = View.GONE
        tvSetupAbi.text = "Kali GNU/Linux Rolling (Kali Rolling) • $abi"
        tvSetupStatus.text = "Preparing Kali Linux Kali Rolling filesystem…"
        setupProgressBar.progress = 0
        tvSetupPercent.text = "0%"

        setupExecutor.execute {
            try {
                if (forceReinstall || !svc.installer.isInstalled()) {
                    svc.installer.installBundledRootfs { prog ->
                        runOnUiThread {
                            setupProgressBar.progress = prog.percent
                            tvSetupPercent.text = "${prog.percent}%"
                            tvSetupStatus.text = prog.message
                        }
                    }
                }
                svc.environment.prepareRuntime()
                runOnUiThread {
                    setupInProgress = false
                    setupOverlay.visibility = View.GONE
                    createNewTerminalTab()
                    maybeShowBackgroundSetupAlert()
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    setupInProgress = false
                    tvSetupStatus.text = "Setup failed: ${e.message}"
                    btnSetupRetry.visibility = View.VISIBLE
                }
            }
        }
    }

    fun createNewTerminalTab(
        workingDir: String = "/root",
        initialTitle: String? = null,
        initialCommand: String? = null
    ) {
        val svc = service ?: return
        if (!svc.installer.isInstalled()) return
        val (rows, cols) = terminalView.computeGridDimensions()
        val session = svc.createSession(
            workingDir = workingDir,
            rows = rows,
            cols = cols,
            initialTitle = initialTitle,
            initialCommand = initialCommand
        )
        selectSession(session)
        rebuildTabs()
        terminalView.requestFocus()
    }

    private fun selectSession(session: TerminalSession) {
        if (splitMode && focusOnSecondary) {
            secondarySession = session
            terminalViewSecondary.attachSession(session)
        } else {
            activeSession = session
            terminalView.attachSession(session)
        }
        dismissSelection()
        if (searchBar.visibility == View.VISIBLE) {
            performTerminalSearch(etSearchQuery.text.toString())
        }
        rebuildTabs()
    }

    private fun rebuildTabs() {
        val svc = service ?: return
        tabsContainer.removeAllViews()
        val dp = resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        for (s in svc.sessions) {
            val isActive = (s == activeSession)
            val tabPill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(
                    context,
                    if (isActive) R.drawable.bg_tab_active else R.drawable.bg_tab_inactive
                )
                setPadding(10.dp(), 4.dp(), 6.dp(), 4.dp())
                setOnClickListener { selectSession(s) }
            }

            // Live status dot
            val dot = TextView(this).apply {
                text = "●"
                textSize = 9f
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (s.isRunning) R.color.accent_green else R.color.text_secondary
                    )
                )
                setPadding(0, 0, 5.dp(), 0)
            }

            val titleTv = TextView(this).apply {
                text = s.title
                textSize = 12f
                typeface = Typeface.MONOSPACE
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = 175.dp()
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (isActive) R.color.text_primary else R.color.text_secondary
                    )
                )
            }

            val closeBtn = TextView(this).apply {
                text = "×"
                textSize = 15f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(8.dp(), 0, 4.dp(), 0)
                setOnClickListener {
                    svc.closeSession(s)
                    if (secondarySession == s) {
                        secondarySession = null
                        if (splitMode) {
                            splitMode = false
                            focusOnSecondary = false
                            terminalViewSecondary.visibility = View.GONE
                            terminalViewSecondary.attachSession(null)
                            updateSplitFocusIndicators()
                        }
                    }
                    if (svc.sessions.isEmpty()) {
                        createNewTerminalTab()
                    } else if (activeSession == s) {
                        focusOnSecondary = false
                        selectSession(svc.sessions.last())
                    } else {
                        rebuildTabs()
                    }
                }
            }

            tabPill.addView(dot)
            tabPill.addView(titleTv)
            tabPill.addView(closeBtn)

            tabsContainer.addView(tabPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 32.dp()).apply {
                marginEnd = 5.dp()
            })
        }
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("KerneX Kali", text))
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        val session = focusedSession ?: return
        focusedTerminalView.scrollToBottom()
        session.write(session.emulator.encodePaste(text))
    }

    private fun requestOptionalPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (perms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 1001)
        }
    }

    // ---- DebTermService.ServiceListener callbacks ----

    override fun onSessionsChanged() {
        runOnUiThread { rebuildTabs() }
    }

    override fun onSessionOutput(session: TerminalSession) {
        if (session == activeSession) {
            terminalView.onScreenUpdated()
        }
        if (splitMode && session == secondarySession) {
            terminalViewSecondary.onScreenUpdated()
        }
    }

    override fun onSessionTitleChanged(session: TerminalSession, title: String) {
        runOnUiThread { rebuildTabs() }
    }

    override fun onSessionFinished(session: TerminalSession, exitCode: Int) {
        runOnUiThread {
            if (session == activeSession) {
                terminalView.onScreenUpdated()
            }
            if (splitMode && session == secondarySession) {
                terminalViewSecondary.onScreenUpdated()
            }
            rebuildTabs()
        }
    }

    override fun onSessionBell(session: TerminalSession) {
        if (prefs.hapticFeedback && session == focusedSession) {
            focusedTerminalView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    override fun onClipboardCopy(session: TerminalSession, text: String) {
        copyToClipboard(text)
    }

    override fun onWakeLockChanged(held: Boolean) {
        runOnUiThread {
            Toast.makeText(this, if (held) "WakeLock + Wi-Fi Lock ON" else "WakeLock Released", Toast.LENGTH_SHORT).show()
        }
    }

    /** Exposed for instrumentation verification tests. */
    fun getActiveTerminalSession(): TerminalSession? = activeSession
    fun getSecondaryTerminalSession(): TerminalSession? = secondarySession
    fun isSplitModeEnabled(): Boolean = splitMode
    fun getDebTermService(): DebTermService? = service
    fun getTerminalView(): TerminalView = terminalView

    companion object {
        @Volatile
        var suppressStartupBackgroundAlert: Boolean = false
    }
}
