package com.debterm.app

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.debterm.app.core.AiAgentCatalog
import com.debterm.app.core.BackgroundExecutionHelper
import com.debterm.app.core.DebTermBridgeServer
import com.debterm.app.core.DebTermPreferences
import com.debterm.app.core.DebianEnvironment
import com.debterm.app.core.DebianInstaller
import com.debterm.app.core.NativePty
import com.debterm.app.core.RootChrootEngine
import com.debterm.app.terminal.TerminalSession
import com.debterm.app.ui.BackgroundSetupDialog
import com.debterm.app.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * End-to-End Instrumentation Test Suite running on a real Android 14 device/emulator.
 * Verifies:
 *  1. Native JNI PTY creation, I/O, TIOCSWINSZ resize, and clean waitFor exit codes
 *  2. Bundled PRoot + Loader ELF executables and Debian 12 Bookworm rootfs extraction
 *  3. Real Debian bash, /etc/os-release, fake root id=0, dpkg package DB, debterm-info
 *  4. Real online `apt-get update` and `apt-get install -y bc` executing natively inside Debian!
 *  5. Authenticated DebTerm Android <-> Debian IPC Bridge (clipboard set/get)
 *  6. RootFS .tar.gz Backup export
 *  7. Full MainActivity interactive UI, multi-tab sessions, search, and all bottom sheets
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DebTermEndToEndTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun runProotCommand(
        env: DebianEnvironment,
        bashCommand: String,
        bridgePort: Int = -1,
        bridgeToken: String = "",
        timeoutSec: Long = 120
    ): Pair<Int, String> {
        val spec = env.buildProotLaunchSpec(
            workingDir = "/root",
            bridgePort = bridgePort,
            bridgeToken = bridgeToken,
            commandArgs = listOf("/bin/bash", "-c", bashCommand)
        )
        val pidOut = IntArray(1)
        val fd = NativePty.createSubprocess(
            cmd = spec.executable,
            cwd = spec.cwd,
            args = spec.args,
            envVars = spec.envVars,
            processIdOut = pidOut,
            rows = 30,
            cols = 100
        )
        assertTrue("createSubprocess failed (fd=$fd, pid=${pidOut[0]})", fd >= 0 && pidOut[0] > 0)

        val pfd = ParcelFileDescriptor.adoptFd(fd)
        val out = ByteArrayOutputStream()
        val readerThread = Thread {
            try {
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val buf = ByteArray(4096)
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            } catch (_: Throwable) {}
        }.apply { start() }

        var exitCode = -999
        val waitThread = Thread {
            exitCode = NativePty.waitFor(pidOut[0])
        }.apply { start() }

        waitThread.join(timeoutSec * 1000L)
        if (waitThread.isAlive) {
            NativePty.killProcessGroup(pidOut[0], 9)
            waitThread.join(2000)
        }
        readerThread.join(3000)
        try {
            pfd.close()
        } catch (_: Throwable) {}
        return exitCode to out.toString(Charsets.UTF_8.name())
    }

    @Test
    fun test01_nativePtyAndResize() {
        val pidOut = IntArray(1)
        val fd = NativePty.createSubprocess(
            cmd = "/system/bin/sh",
            cwd = context.filesDir.absolutePath,
            args = arrayOf("sh", "-c", "echo PTY_NATIVE_OK && exit 0"),
            envVars = arrayOf("PATH=/system/bin", "TERM=xterm-256color"),
            processIdOut = pidOut,
            rows = 24,
            cols = 80
        )
        assertTrue("PTY fd must be valid", fd >= 0)
        NativePty.setPtyWindowSize(fd, 40, 120, 10, 20)
        val pfd = ParcelFileDescriptor.adoptFd(fd)
        val out = ByteArrayOutputStream()
        val t = Thread {
            try {
                FileInputStream(pfd.fileDescriptor).use { it.copyTo(out) }
            } catch (_: Throwable) {}
        }.apply { start() }
        val exitCode = NativePty.waitFor(pidOut[0])
        t.join(2000)
        pfd.close()

        val text = out.toString(Charsets.UTF_8.name())
        assertEquals("Exit code should be 0. Output=$text", 0, exitCode)
        assertTrue("Expected PTY_NATIVE_OK in output: $text", text.contains("PTY_NATIVE_OK"))
    }

    @Test
    fun test02_installBundledDebianRootfsAndVerifyPRoot() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)

        assertTrue("libproot.so must exist & be executable", env.prootBinary.canExecute())
        assertTrue("libproot_loader.so must exist & be executable", env.prootLoader.canExecute())
        assertTrue("Bundled rootfs asset must exist for ${installer.detectDeviceAbi()}", installer.hasBundledRootfs())

        if (!installer.isInstalled()) {
            var lastPct = 0
            installer.installBundledRootfs { p -> lastPct = p.percent }
            assertEquals(100, lastPct)
        }
        assertTrue("Debian rootfs must report installed", installer.isInstalled())
        env.prepareRuntime()

        val (code, output) = runProotCommand(
            env,
            "cat /etc/os-release && echo 'ID='$(id -u) && echo 'BASH='\"${'$'}BASH_VERSION\" && dpkg -l | grep -c '^ii' && /usr/local/bin/debterm-info"
        )
        assertEquals("Debian PRoot command failed (code=$code): $output", 0, code)
        assertTrue("Must be Debian GNU/Linux 12 (bookworm): $output", output.contains("Debian GNU/Linux 12 (bookworm)"))
        assertTrue("Fake root UID must be 0: $output", output.contains("ID=0"))
        assertTrue("Must run genuine GNU bash: $output", output.contains("BASH=5."))
        assertTrue("debterm-info must run cleanly: $output", output.contains("DebTerm Debian Runtime Active"))

        val installedPkgs = env.readInstalledPackages()
        assertTrue("Should have > 70 installed Debian packages, got ${installedPkgs.size}", installedPkgs.size > 70)
    }

    @Test
    fun test03_realAptUpdateAndPackageInstall() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        assertTrue(installer.isInstalled())
        env.prepareRuntime()

        val (code, output) = runProotCommand(
            env,
            "export DEBIAN_FRONTEND=noninteractive && apt-get update && apt-get install -y bc && echo 'CALC='$(echo '21 * 2' | bc)",
            timeoutSec = 180
        )
        assertEquals("apt-get update/install bc failed (code=$code): $output", 0, code)
        assertTrue("Installed Debian 'bc' binary must compute 21*2=42! Output:\n$output", output.contains("CALC=42"))

        val pkgs = env.readInstalledPackages()
        assertTrue("dpkg status must now contain 'bc'", pkgs.any { it.name == "bc" })
    }

    @Test
    fun test04_androidDebianBridgeClipboard() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        env.prepareRuntime()

        val bridge = DebTermBridgeServer(context).apply { start() }
        try {
            assertTrue("Bridge port must be bound", bridge.port > 0)
            val (code, output) = runProotCommand(
                env,
                "printf 'DEBTERM_BRIDGE_VERIFIED_2026' | /usr/local/bin/debterm-clip-set && echo 'GOT='$(/usr/local/bin/debterm-clip-get)",
                bridgePort = bridge.port,
                bridgeToken = bridge.token
            )
            assertEquals("Bridge test failed (code=$code): $output", 0, code)
            assertTrue("Clipboard roundtrip failed: $output", output.contains("GOT=DEBTERM_BRIDGE_VERIFIED_2026"))
        } finally {
            bridge.stop()
        }
    }

    @Test
    fun test05_backupExportTarGz() {
        val installer = DebianInstaller(context)
        assertTrue(installer.isInstalled())
        val backupFile = File(context.cacheDir, "debterm-test-backup.tar.gz")
        if (backupFile.exists()) backupFile.delete()
        try {
            installer.exportBackupTarGz(backupFile) { _, _ -> }
            assertTrue("Backup archive must exist", backupFile.exists())
            assertTrue("Backup archive must be > 10MB, got ${backupFile.length()}", backupFile.length() > 10L * 1024L * 1024L)
        } finally {
            backupFile.delete()
        }
    }

    @Test
    fun test06_mainActivityFullInteractiveTerminalAndUi() {
        MainActivity.suppressStartupBackgroundAlert = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // Wait up to 30s for bound service + first live Debian bash session
            var session: TerminalSession? = null
            val deadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < deadline) {
                scenario.onActivity { act ->
                    session = act.getActiveTerminalSession()
                }
                if (session != null && session!!.isRunning) break
                Thread.sleep(300)
            }
            assertNotNull("MainActivity must launch an active Debian TerminalSession", session)
            assertTrue("Active Debian session must be running", session!!.isRunning)

            // Wait briefly for bash login prompt & banner, then execute an interactive Debian command
            Thread.sleep(2000)
            session!!.writeText("echo LIVE_UI_CHECK_OK && cat /etc/debian_version\r")

            var screenText = ""
            val cmdDeadline = System.currentTimeMillis() + 15_000L
            while (System.currentTimeMillis() < cmdDeadline) {
                screenText = session!!.emulator.getScreenText()
                if (screenText.contains("LIVE_UI_CHECK_OK") && screenText.contains("12.")) break
                Thread.sleep(250)
            }
            assertTrue("Terminal screen should show LIVE_UI_CHECK_OK, got:\n$screenText", screenText.contains("LIVE_UI_CHECK_OK"))
            assertTrue("Terminal screen should show Debian 12.x version, got:\n$screenText", screenText.contains("12."))

            // Verify Multi-Tab creation via MainActivity
            val latch = CountDownLatch(1)
            var tabCount = 0
            scenario.onActivity { act ->
                act.createNewTerminalTab(initialTitle = "tab2")
                tabCount = act.getDebTermService()?.sessions?.size ?: 0
                latch.countDown()
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertTrue("Expected at least 2 live tabs, got $tabCount", tabCount >= 2)

            // Verify all toolbar sheets open cleanly without crashing
            val uiCheckLatch = CountDownLatch(1)
            scenario.onActivity { act ->
                act.findViewById<android.view.View>(R.id.btnSearch).performClick()
                act.findViewById<android.widget.EditText>(R.id.etSearchQuery).setText("DebTerm")
                act.findViewById<android.view.View>(R.id.btnSearchClose).performClick()

                act.findViewById<android.view.View>(R.id.btnAptManager).performClick()
                act.findViewById<android.view.View>(R.id.btnFileBrowser).performClick()
                act.findViewById<android.view.View>(R.id.btnDashboard).performClick()
                act.findViewById<android.view.View>(R.id.btnSnippets).performClick()
                act.findViewById<android.view.View>(R.id.btnSettings).performClick()
                uiCheckLatch.countDown()
            }
            assertTrue(uiCheckLatch.await(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun test07_realLinuxWorkloadsHttpsAndZeroBannerErrors() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        assertTrue(installer.isInstalled())
        env.prepareRuntime()

        val cmd = """
            set -e
            /usr/local/bin/debterm-banner 2>&1
            /usr/local/bin/debterm-info 2>&1
            echo '{"distro":"debian","ver":12}' | jq -r '.distro + "-" + (.ver|tostring)'
            nano --version | head -n 1
            htop --version
            curl -fsSI https://deb.debian.org/debian/dists/bookworm/Release | head -n 1
            mkdir -p /tmp/debterm_test_dir && ln -sf /etc/debian_version /tmp/debterm_test_dir/ver_link
            cat /tmp/debterm_test_dir/ver_link
            rm -rf /tmp/debterm_test_dir
            echo WORKLOAD_ALL_OK
        """.trimIndent()

        val (code, output) = runProotCommand(env, cmd, timeoutSec = 90)
        assertEquals("Workload test failed (code=$code):\n$output", 0, code)
        assertTrue("Banner/info must not have printf errors:\n$output", !output.contains("invalid format character"))
        assertTrue("jq JSON parsing must return debian-12:\n$output", output.contains("debian-12"))
        assertTrue("nano must run:\n$output", output.contains("GNU nano"))
        assertTrue("htop must run:\n$output", output.contains("htop"))
        assertTrue("HTTPS curl to deb.debian.org must succeed (HTTP 200):\n$output", output.contains("200"))
        assertTrue("Final workload marker must succeed:\n$output", output.contains("WORKLOAD_ALL_OK"))
    }

    @Test
    fun test08_liveZoomReflowAndAiHubUi() {
        MainActivity.suppressStartupBackgroundAlert = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var session: TerminalSession? = null
            val deadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < deadline) {
                scenario.onActivity { act -> session = act.getActiveTerminalSession() }
                if (session != null && session!!.isRunning) break
                Thread.sleep(300)
            }
            assertNotNull("Active session required for zoom reflow test", session)
            Thread.sleep(1500)

            // Print a 78-char line that will wrap on zoom-in and unwrap on zoom-out!
            val marker = "REFLOW_START_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_REFLOW_END"
            session!!.writeText("echo $marker\r")
            val waitEnd = System.currentTimeMillis() + 12_000L
            while (System.currentTimeMillis() < waitEnd) {
                if (session!!.emulator.getScreenText().contains("REFLOW_END")) break
                Thread.sleep(200)
            }

            var colsDefault = 0
            var colsZoomedIn = 0
            var colsZoomedOut = 0
            var screenZoomedIn = ""
            var screenZoomedOut = ""

            val latch = CountDownLatch(1)
            scenario.onActivity { act ->
                val tv = act.getTerminalView()
                tv.resetZoom(12.0f)
                colsDefault = session!!.emulator.cols

                // Zoom IN (larger text -> narrower columns -> text wraps onto multiple lines!)
                act.findViewById<android.view.View>(R.id.btnZoomIn).performClick()
                act.findViewById<android.view.View>(R.id.btnZoomIn).performClick()
                act.findViewById<android.view.View>(R.id.btnZoomIn).performClick()
                colsZoomedIn = session!!.emulator.cols
                screenZoomedIn = session!!.emulator.getScreenText()

                // Zoom OUT (smaller text -> wider columns -> wrapped line unwraps cleanly!)
                act.findViewById<android.view.View>(R.id.btnZoomOut).performClick()
                act.findViewById<android.view.View>(R.id.btnZoomOut).performClick()
                act.findViewById<android.view.View>(R.id.btnZoomOut).performClick()
                act.findViewById<android.view.View>(R.id.btnZoomOut).performClick()
                act.findViewById<android.view.View>(R.id.btnZoomOut).performClick()
                colsZoomedOut = session!!.emulator.cols
                screenZoomedOut = session!!.emulator.getScreenText()

                // Reset back to default 12.0sp and open AI Agents Hub sheet cleanly
                tv.resetZoom(12.0f)
                act.findViewById<android.view.View>(R.id.btnAiAgents).performClick()
                latch.countDown()
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS))

            assertTrue("Zoom IN must reduce cols ($colsZoomedIn < $colsDefault)", colsZoomedIn < colsDefault)
            assertTrue("Zoom OUT must widen cols ($colsZoomedOut > $colsDefault)", colsZoomedOut > colsDefault)
            // After zooming IN and then zooming OUT, the full 72-char line MUST reconstruct cleanly on a single line!
            assertTrue(
                "Zoom OUT reflow must rejoin marker on a single line (cols=$colsZoomedOut)! Screen:\n$screenZoomedOut",
                screenZoomedOut.lines().any { it.contains(marker) }
            )
            // While zoomed in, zero characters of marker should be dropped (joining wrapped lines recovers full marker)
            val joinedZoomIn = screenZoomedIn.replace("\n", "")
            assertTrue(
                "Zoom IN reflow must preserve every character of marker (cols=$colsZoomedIn)! Screen:\n$screenZoomedIn",
                joinedZoomIn.contains(marker)
            )
        }
    }

    @Test
    fun test09_realNode22AndGeminiCliInstallOnAndroid14() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        assertTrue(installer.isInstalled())
        env.prepareRuntime()

        // Save test API key & verify propagation into Debian PRoot env + BROWSER=/usr/local/bin/debterm-open
        AiAgentCatalog.saveApiKeys(installer.rootfsDir, mapOf("GEMINI_API_KEY" to "TEST_KEY_DEBTERM_VERIFY"))
        val (envCode, envOut) = runProotCommand(
            env,
            "echo BROWSER=${'$'}BROWSER && echo KEY=${'$'}GEMINI_API_KEY",
            timeoutSec = 30
        )
        assertEquals("Env check failed: $envOut", 0, envCode)
        assertTrue("BROWSER must point to debterm-open: $envOut", envOut.contains("BROWSER=/usr/local/bin/debterm-open"))
        assertTrue("GEMINI_API_KEY must be propagated: $envOut", envOut.contains("KEY=TEST_KEY_DEBTERM_VERIFY"))
        // Clean up test placeholder key
        AiAgentCatalog.saveApiKeys(installer.rootfsDir, emptyMap())

        // 1. Install real Node.js 22 LTS with SHA-256 verification
        val (nodeCode, nodeOut) = runProotCommand(
            env,
            "debterm-install-node22 && echo NODE_VER=$(node -v) && echo NPM_VER=$(npm -v)",
            timeoutSec = 240
        )
        assertEquals("Node 22 install failed (code=$nodeCode):\n$nodeOut", 0, nodeCode)
        assertTrue("Node.js v22 LTS must be installed:\n$nodeOut", nodeOut.contains("NODE_VER=v22."))
        assertTrue("AiAgentCatalog must detect Node 22 installed", AiAgentCatalog.isNode22Installed(installer.rootfsDir))

        // 2. Verify real official Google Gemini CLI AND Claude Code CLI inside Debian PRoot on Android 14!
        val geminiSpec = AiAgentCatalog.AGENTS.first { it.id == "gemini" }
        val geminiCmd = if (geminiSpec.isInstalled(installer.rootfsDir)) {
            "echo GEMINI_VER=$(gemini --version)"
        } else {
            "${geminiSpec.installCommand} && echo GEMINI_VER=$(gemini --version)"
        }
        val (geminiCode, geminiOut) = runProotCommand(env, geminiCmd, timeoutSec = 420)
        assertEquals("Gemini CLI verification failed (code=$geminiCode):\n$geminiOut", 0, geminiCode)
        assertTrue("Gemini CLI must execute --version cleanly:\n$geminiOut", geminiOut.contains("GEMINI_VER="))
        assertTrue("AiAgentCatalog must detect Gemini CLI installed", geminiSpec.isInstalled(installer.rootfsDir))

        val claudeSpec = AiAgentCatalog.AGENTS.first { it.id == "claude" }
        val claudeCmd = if (claudeSpec.isInstalled(installer.rootfsDir)) {
            "echo CLAUDE_VER=$(claude --version)"
        } else {
            "${claudeSpec.installCommand} && echo CLAUDE_VER=$(claude --version)"
        }
        val (claudeCode, claudeOut) = runProotCommand(env, claudeCmd, timeoutSec = 420)
        assertEquals("Claude Code CLI verification failed (code=$claudeCode):\n$claudeOut", 0, claudeCode)
        assertTrue("Claude Code CLI must execute --version cleanly:\n$claudeOut", claudeOut.contains("CLAUDE_VER="))
        assertTrue("AiAgentCatalog must detect Claude Code installed", claudeSpec.isInstalled(installer.rootfsDir))
    }

    @Test
    fun test10_backgroundExecutionAlertSplitPaneWebPreviewAndWakeLock() {
        MainActivity.suppressStartupBackgroundAlert = true
        val installer = DebianInstaller(context)
        // Verify RootChrootEngine generates a clean chroot script
        val chrootSpec = RootChrootEngine.buildChrootLaunchSpec(
            suPath = "/system/bin/su",
            filesDir = context.filesDir,
            rootfsDir = installer.rootfsDir,
            workingDir = "/root",
            bridgePort = 12345,
            bridgeToken = "tok",
            mountSdcard = true,
            abi = installer.detectDeviceAbi()
        )
        val chrootScript = File(context.filesDir, "debterm-chroot-launch.sh")
        assertTrue("Chroot script must be generated & executable", chrootScript.canExecute())
        assertTrue("Chroot script must contain exec chroot", chrootScript.readText().contains("exec chroot"))
        assertEquals("/system/bin/su", chrootSpec.executable)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var session: TerminalSession? = null
            val deadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < deadline) {
                scenario.onActivity { act -> session = act.getActiveTerminalSession() }
                if (session != null && session!!.isRunning) break
                Thread.sleep(300)
            }
            assertNotNull(session)
            Thread.sleep(1500)

            var wakeLockHeld = false
            var splitActive = false
            var secondSession: TerminalSession? = null

            val splitLatch = CountDownLatch(1)
            scenario.onActivity { act ->
                // 1. Auto WakeLock + Wi-Fi Lock must be held while Debian session is active!
                wakeLockHeld = act.getDebTermService()?.isWakeLockHeld == true

                // 2. Toggle Split-Pane Mode -> spawns real 2nd Debian session in bottom pane
                act.findViewById<android.view.View>(R.id.btnSplitPane).performClick()
                splitActive = act.isSplitModeEnabled()
                secondSession = act.getSecondaryTerminalSession()
                splitLatch.countDown()
            }
            assertTrue(splitLatch.await(10, TimeUnit.SECONDS))
            assertTrue("Auto WakeLock must be active for background execution", wakeLockHeld)
            assertTrue("Split-pane mode must be enabled", splitActive)
            assertNotNull("Secondary split session must be created", secondSession)
            assertTrue("Secondary split session must be running", secondSession!!.isRunning)

            // 3. Execute real command in 2nd split pane independently!
            Thread.sleep(1500)
            secondSession!!.writeText("echo SPLIT_PANE_2_LIVE_OK\r")
            var secText = ""
            val waitEnd = System.currentTimeMillis() + 12_000L
            while (System.currentTimeMillis() < waitEnd) {
                secText = secondSession!!.emulator.getScreenText()
                if (secText.contains("SPLIT_PANE_2_LIVE_OK")) break
                Thread.sleep(200)
            }
            assertTrue("Second split pane must render SPLIT_PANE_2_LIVE_OK, got:\n$secText", secText.contains("SPLIT_PANE_2_LIVE_OK"))

            // 4. Verify BackgroundSetupDialog (multi-OEM Huawei/Xiaomi/Samsung alert) & WebPreviewSheet open cleanly!
            val dialogsLatch = CountDownLatch(1)
            scenario.onActivity { act ->
                val prefs = DebTermPreferences(act)
                BackgroundSetupDialog.show(act, prefs)
                act.findViewById<android.view.View>(R.id.btnWebPreview).performClick()
                act.findViewById<android.view.View>(R.id.btnSplitPane).performClick() // toggle split off cleanly
                dialogsLatch.countDown()
            }
            assertTrue(dialogsLatch.await(10, TimeUnit.SECONDS))
            assertTrue(BackgroundExecutionHelper.OemFamily.values().size >= 9)
        }
    }

    @Test
    fun test11_freeFormTextSelectionHandlesAndCopy() {
        MainActivity.suppressStartupBackgroundAlert = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var session: TerminalSession? = null
            val deadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < deadline) {
                scenario.onActivity { act -> session = act.getActiveTerminalSession() }
                if (session != null && session!!.isRunning) break
                Thread.sleep(300)
            }
            assertNotNull(session)
            Thread.sleep(1500)

            // Emit 3 clean lines into the live Debian shell
            session!!.writeText("printf 'ALPHA_ONE_111\\nBETA_TWO_222\\nGAMMA_THREE_333\\n'\r")
            val waitEnd = System.currentTimeMillis() + 12_000L
            while (System.currentTimeMillis() < waitEnd) {
                if (session!!.emulator.getScreenText().contains("GAMMA_THREE_333")) break
                Thread.sleep(200)
            }

            // Locate transcript row containing ALPHA_ONE_111
            var alphaRow = -1
            synchronized(session!!.emulator.lock) {
                val buf = session!!.emulator.activeBuffer
                for (r in 0 until buf.totalTranscriptRows) {
                    if (buf.getTranscriptRow(r).toPlainString().trim() == "ALPHA_ONE_111") {
                        alphaRow = r
                        break
                    }
                }
            }
            assertTrue("ALPHA_ONE_111 line must be found in transcript", alphaRow >= 0)

            // 1. Select initial partial word "ALPHA" (cols 0..4) and let Canvas draw handles
            scenario.onActivity { act ->
                act.getTerminalView().setSelectionRange(alphaRow, 0, alphaRow, 4)
                act.getTerminalView().invalidate()
            }
            Thread.sleep(400)

            var initialSel = ""
            var draggedMultiLineSel = ""
            var draggedStartAdjustedSel = ""
            var longPressDragSel = ""
            var selectLineText = ""
            var selectAllText = ""
            var copiedClip = ""

            // 2. Grab the End Handle with real MotionEvents and drag down 2 rows to select across all 3 lines!
            scenario.onActivity { act ->
                val tv = act.getTerminalView()
                initialSel = tv.getSelectedText()
                val endHandle = tv.getEndHandlePosition()
                assertNotNull("End selection handle must be rendered & visible", endHandle)
                val (cw, ch) = tv.getCellMetrics()
                val (hx, hy) = endHandle!!

                val downTime = android.os.SystemClock.uptimeMillis()
                val downEv = android.view.MotionEvent.obtain(downTime, downTime, android.view.MotionEvent.ACTION_DOWN, hx, hy, 0)
                val moveEv = android.view.MotionEvent.obtain(downTime, downTime + 40, android.view.MotionEvent.ACTION_MOVE, hx + cw * 10f, hy + ch * 2f, 0)
                val upEv = android.view.MotionEvent.obtain(downTime, downTime + 80, android.view.MotionEvent.ACTION_UP, hx + cw * 10f, hy + ch * 2f, 0)
                tv.onTouchEvent(downEv)
                tv.onTouchEvent(moveEv)
                tv.onTouchEvent(upEv)
                downEv.recycle(); moveEv.recycle(); upEv.recycle()

                draggedMultiLineSel = tv.getSelectedText()
            }
            Thread.sleep(300)

            // 3. Grab the Start Handle and drag right by 6 columns so selection starts EXACTLY at "ONE_111"!
            var lpStartX = 0f
            var lpStartY = 0f
            var cellW = 0f
            var cellH = 0f
            scenario.onActivity { act ->
                val tv = act.getTerminalView()
                val startHandle = tv.getStartHandlePosition()
                assertNotNull("Start selection handle must be rendered & visible", startHandle)
                val (cw, ch) = tv.getCellMetrics()
                cellW = cw; cellH = ch
                val (sx, sy) = startHandle!!

                val downTime = android.os.SystemClock.uptimeMillis()
                val downEv = android.view.MotionEvent.obtain(downTime, downTime, android.view.MotionEvent.ACTION_DOWN, sx, sy, 0)
                val moveEv = android.view.MotionEvent.obtain(downTime, downTime + 40, android.view.MotionEvent.ACTION_MOVE, sx + cw * 6f, sy, 0)
                val upEv = android.view.MotionEvent.obtain(downTime, downTime + 80, android.view.MotionEvent.ACTION_UP, sx + cw * 6f, sy, 0)
                tv.onTouchEvent(downEv)
                tv.onTouchEvent(moveEv)
                tv.onTouchEvent(upEv)
                downEv.recycle(); moveEv.recycle(); upEv.recycle()

                draggedStartAdjustedSel = tv.getSelectedText()

                // Compute center of col 2 on alphaRow for step 3.5 (real long-press + continuous drag)
                val d = tv.resources.displayMetrics.density
                lpStartX = 6f * d + cw * 2.5f
                lpStartY = sy - (0.85f * 9.5f * d + ch * 0.5f)
                tv.clearSelection()
            }
            Thread.sleep(150)

            // 3.5 Real Long-Press + Immediate Continuous Finger Drag (without lifting finger!) across 2 lines
            val lpDownTime = android.os.SystemClock.uptimeMillis()
            scenario.onActivity { act ->
                val tv = act.getTerminalView()
                val downEv = android.view.MotionEvent.obtain(lpDownTime, lpDownTime, android.view.MotionEvent.ACTION_DOWN, lpStartX, lpStartY, 0)
                tv.onTouchEvent(downEv)
                downEv.recycle()
            }
            Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 250L)
            scenario.onActivity { act ->
                val tv = act.getTerminalView()
                val now = android.os.SystemClock.uptimeMillis()
                val moveEv = android.view.MotionEvent.obtain(lpDownTime, now, android.view.MotionEvent.ACTION_MOVE, lpStartX + cellW * 9f, lpStartY + cellH, 0)
                val upEv = android.view.MotionEvent.obtain(lpDownTime, now + 30, android.view.MotionEvent.ACTION_UP, lpStartX + cellW * 9f, lpStartY + cellH, 0)
                tv.onTouchEvent(moveEv)
                tv.onTouchEvent(upEv)
                moveEv.recycle(); upEv.recycle()
                longPressDragSel = tv.getSelectedText()

                // 4. Verify "Línea", "Todo", and "Copiar" buttons!
                act.findViewById<android.view.View>(R.id.btnSelLine).performClick()
                selectLineText = tv.getSelectedText()
                act.findViewById<android.view.View>(R.id.btnSelAll).performClick()
                selectAllText = tv.getSelectedText()
                act.findViewById<android.view.View>(R.id.btnSelCopy).performClick()
                val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                copiedClip = cm.primaryClip?.getItemAt(0)?.coerceToText(act)?.toString() ?: ""
            }

            assertEquals("Initial selection must be ALPHA", "ALPHA", initialSel)
            assertTrue("Dragging end handle must freely select across multiple lines! Got:\n$draggedMultiLineSel",
                draggedMultiLineSel.contains("ALPHA_ONE_111") &&
                    draggedMultiLineSel.contains("BETA_TWO_222") &&
                    draggedMultiLineSel.contains("GAMMA_THREE_333"))
            assertTrue("Dragging start handle right by 6 cols must land cleanly on ONE_111! Got:\n$draggedStartAdjustedSel",
                draggedStartAdjustedSel.startsWith("ONE_111") && draggedStartAdjustedSel.contains("BETA_TWO_222"))
            assertTrue("Long-press + continuous finger drag must freely select across lines! Got:\n$longPressDragSel",
                longPressDragSel.contains("PHA_ONE_111") && longPressDragSel.contains("BETA_TWO_222"))
            assertEquals("Línea button must select entire current line", "ALPHA_ONE_111", selectLineText)
            assertTrue("Todo button must select visible screen text", selectAllText.contains("GAMMA_THREE_333"))
            assertTrue("Copiar must copy selection to Android clipboard", copiedClip.contains("GAMMA_THREE_333"))
        }
    }

    @Test
    fun test12_geminiOAuthBrowserBridgeAndFileStorage() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        assertTrue("RootFS must be installed", installer.isInstalled())
        env.prepareRuntime()

        val bridge = DebTermBridgeServer(context).apply { start() }
        try {
            val cmd = """
                set -e
                echo "DISPLAY=${'$'}DISPLAY"
                echo "FORCE_FILE=${'$'}GEMINI_FORCE_FILE_STORAGE"
                which xdg-open sensible-browser x-www-browser debterm-gemini-reset
                xdg-open 'https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=http%3A%2F%2F127.0.0.1%3A8085%2Foauth2callback&state=ok'
                mkdir -p /root/.gemini
                printf '{"security":{"auth":{"selectedType":"gemini-api-key"}},"theme":"Default"}\n' > /root/.gemini/settings.json
                printf 'stale-key' > /root/.gemini/gemini-credentials.json
                debterm-gemini-reset
                test ! -f /root/.gemini/gemini-credentials.json
                echo "POST_RESET=$(cat /root/.gemini/settings.json | jq -c .)"
                rm -rf /root/.gemini
                echo "OAUTH_BRIDGE_OK"
            """.trimIndent()
            val (code, output) = runProotCommand(
                env,
                cmd,
                bridgePort = bridge.port,
                bridgeToken = bridge.token,
                timeoutSec = 60
            )
            assertEquals("Gemini OAuth bridge test failed (code=$code):\n$output", 0, code)
            assertTrue("DISPLAY=:0 must be set for browser launch: $output", output.contains("DISPLAY=:0"))
            assertTrue("GEMINI_FORCE_FILE_STORAGE=true must be set: $output", output.contains("FORCE_FILE=true"))
            assertTrue("debterm-gemini-reset must remove selectedType while preserving theme: $output",
                output.contains("\"theme\":\"Default\"") && !output.contains("gemini-api-key"))
            assertTrue("OAUTH_BRIDGE_OK marker missing: $output", output.contains("OAUTH_BRIDGE_OK"))
        } finally {
            bridge.stop()
        }
    }

    @Test
    fun test13_installAntigravityAndZCodeCli() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        assertTrue("RootFS must be installed", installer.isInstalled())
        env.prepareRuntime()

        val agySpec = AiAgentCatalog.AGENTS.first { it.id == "antigravity" }
        val zcodeSpec = AiAgentCatalog.AGENTS.first { it.id == "zcode" }

        // 1. Real live installation of Google Antigravity CLI (agy) via official install.sh!
        val (agyCode, agyOut) = runProotCommand(
            env,
            "${agySpec.installCommand} && agy --help | head -n 5 && echo AGY_LIVE_OK",
            timeoutSec = 180
        )
        assertEquals("Antigravity CLI install failed (code=$agyCode):\n$agyOut", 0, agyCode)
        assertTrue("Antigravity CLI must run cleanly: $agyOut", agyOut.contains("AGY_LIVE_OK"))
        assertTrue("AiAgentCatalog must detect agy as installed", agySpec.isInstalled(installer.rootfsDir))

        // 2. Real live installation of ZCode CLI (zcode-app-cli) via Node 22 + npm!
        val (zCode, zOut) = runProotCommand(
            env,
            "${zcodeSpec.installCommand} && zcode --help | head -n 5 && echo ZCODE_LIVE_OK",
            timeoutSec = 300
        )
        assertEquals("ZCode CLI install failed (code=$zCode):\n$zOut", 0, zCode)
        assertTrue("ZCode CLI must run cleanly: $zOut", zOut.contains("ZCODE_LIVE_OK"))
        assertTrue("AiAgentCatalog must detect zcode as installed", zcodeSpec.isInstalled(installer.rootfsDir))
    }

    @Test
    fun test14_preinstalledPopularTools() {
        val installer = DebianInstaller(context)
        val prefs = DebTermPreferences(context)
        val env = DebianEnvironment(context, installer, prefs)
        // Re-extract fresh v1.3.0 bundled rootfs so newly pre-installed tools are tested cleanly
        installer.installBundledRootfs { }
        assertTrue(installer.isInstalled())
        env.prepareRuntime()

        val cmd = """
            set -e
            neofetch --stdout | head -n 5
            git --version
            python3 --version
            tmux -V
            fzf --version
            rg --version | head -n 1
            bat --version
            fd --version
            ncdu -v
            ssh -V 2>&1
            nmap --version | head -n 1
            sqlite3 --version
            bc --version | head -n 1
            xxd -v 2>&1 | head -n 1
            dig -v 2>&1 | head -n 1
            which cmatrix traceroute whois lsof rsync ifconfig
            echo TOOLS_ALL_READY_OK
        """.trimIndent()
        val (code, out) = runProotCommand(env, cmd, timeoutSec = 90)
        assertEquals("Pre-installed tools verification failed (code=$code):\n$out", 0, code)
        assertTrue("neofetch must show Debian: $out", out.contains("Debian"))
        assertTrue("git must be installed: $out", out.contains("git version"))
        assertTrue("python3 must be installed: $out", out.contains("Python 3."))
        assertTrue("nmap must be installed: $out", out.contains("Nmap version"))
        assertTrue("TOOLS_ALL_READY_OK missing: $out", out.contains("TOOLS_ALL_READY_OK"))
    }
}
