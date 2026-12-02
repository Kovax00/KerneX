package com.debterm.app.terminal

import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import com.debterm.app.core.NativePty
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Represents a live Debian Linux PTY terminal session managed by DebTermService.
 */
class TerminalSession(
    val id: String = UUID.randomUUID().toString(),
    private val executablePath: String,
    private val cwd: String,
    private val args: Array<String>,
    private val envVars: Array<String>,
    initialTitle: String = "root@debian",
    private val initialCommand: String? = null
) {
    interface SessionCallback {
        fun onTextChanged(session: TerminalSession) {}
        fun onTitleChanged(session: TerminalSession, title: String) {}
        fun onSessionFinished(session: TerminalSession, exitCode: Int) {}
        fun onBell(session: TerminalSession) {}
        fun onClipboardCopy(session: TerminalSession, text: String) {}
    }

    val emulator = TerminalEmulator(
        initialRows = 24,
        initialCols = 80,
        maxScrollback = 5000,
        outputCallback = { reply -> write(reply) }
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val writeQueue = LinkedBlockingQueue<ByteArray>(4096)
    private val running = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)

    @Volatile
    var pid: Int = -1
        private set

    @Volatile
    var exitCode: Int? = null
        private set

    @Volatile
    var title: String = initialTitle
        private set

    @Volatile
    var callback: SessionCallback? = null

    private var pfd: ParcelFileDescriptor? = null
    private var ptyFd: Int = -1
    private var readerThread: Thread? = null
    private var writerThread: Thread? = null
    private var waiterThread: Thread? = null

    val isRunning: Boolean
        get() = running.get()

    init {
        emulator.listener = object : TerminalEmulator.Listener {
            override fun onScreenUpdated() {
                mainHandler.post { callback?.onTextChanged(this@TerminalSession) }
            }

            override fun onTitleChanged(title: String) {
                this@TerminalSession.title = title
                mainHandler.post { callback?.onTitleChanged(this@TerminalSession, title) }
            }

            override fun onBell() {
                mainHandler.post { callback?.onBell(this@TerminalSession) }
            }

            override fun onClipboardCopy(text: String) {
                mainHandler.post { callback?.onClipboardCopy(this@TerminalSession, text) }
            }
        }
    }

    fun start(rows: Int = 24, cols: Int = 80): Boolean {
        if (!initialized.compareAndSet(false, true)) return running.get()
        emulator.resize(rows, cols)

        val pidOut = IntArray(1)
        val fd = NativePty.createSubprocess(
            cmd = executablePath,
            cwd = cwd,
            args = args,
            envVars = envVars,
            processIdOut = pidOut,
            rows = rows,
            cols = cols
        )

        if (fd < 0 || pidOut[0] <= 0) {
            Log.e(TAG, "Failed to spawn subprocess: $executablePath")
            emulator.feedText("\r\n\u001B[1;31m[KerneX Debian Error]\u001B[0m Failed to spawn PTY subprocess ($executablePath).\r\n")
            exitCode = -1
            mainHandler.post { callback?.onSessionFinished(this, -1) }
            return false
        }

        ptyFd = fd
        pid = pidOut[0]
        pfd = ParcelFileDescriptor.adoptFd(fd)
        running.set(true)

        val fileDescriptor = pfd!!.fileDescriptor

        // Reader thread: PTY stdout/stderr -> TerminalEmulator
        readerThread = Thread({
            val buf = ByteArray(8192)
            try {
                FileInputStream(fileDescriptor).use { fis ->
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        emulator.feed(buf, 0, n)
                    }
                }
            } catch (e: Throwable) {
                if (running.get()) {
                    Log.d(TAG, "PTY reader ended: ${e.message}")
                }
            }
        }, "DebTerm-Reader-$pid").apply {
            isDaemon = true
            start()
        }

        // Writer thread: queued keystrokes/paste -> PTY stdin
        writerThread = Thread({
            try {
                FileOutputStream(fileDescriptor).use { fos ->
                    while (running.get()) {
                        val data = writeQueue.take()
                        if (data.isEmpty() && !running.get()) break
                        if (data.isNotEmpty()) {
                            fos.write(data)
                            fos.flush()
                        }
                    }
                }
            } catch (e: Throwable) {
                if (running.get()) {
                    Log.d(TAG, "PTY writer ended: ${e.message}")
                }
            }
        }, "DebTerm-Writer-$pid").apply {
            isDaemon = true
            start()
        }

        // Waiter thread: waitpid -> report exit status cleanly
        waiterThread = Thread({
            val code = NativePty.waitFor(pid)
            exitCode = code
            running.set(false)
            writeQueue.offer(ByteArray(0))
            // Give reader brief grace to flush final bytes before closing fd
            try {
                readerThread?.join(400)
            } catch (_: InterruptedException) {}

            val statusMsg = if (code == 0) {
                "\r\n\u001B[1;32m[Process exited cleanly (code 0)]\u001B[0m\r\n"
            } else {
                "\r\n\u001B[1;33m[Process exited with code $code]\u001B[0m\r\n"
            }
            emulator.feedText(statusMsg)
            closePfdQuietly()
            mainHandler.post { callback?.onSessionFinished(this, code) }
        }, "DebTerm-Waiter-$pid").apply {
            isDaemon = true
            start()
        }

        // If an initial command was requested (e.g., from APT Manager / File Browser), queue it
        if (!initialCommand.isNullOrBlank()) {
            mainHandler.postDelayed({
                if (running.get()) {
                    writeText("$initialCommand\r")
                }
            }, 350)
        }

        return true
    }

    fun write(bytes: ByteArray) {
        if (!running.get() || bytes.isEmpty()) return
        writeQueue.offer(bytes)
    }

    fun writeText(text: String) {
        write(text.toByteArray(Charsets.UTF_8))
    }

    fun resize(rows: Int, cols: Int, cellWidth: Int = 0, cellHeight: Int = 0) {
        val safeRows = rows.coerceAtLeast(2)
        val safeCols = cols.coerceAtLeast(10)
        emulator.resize(safeRows, safeCols)
        if (running.get() && ptyFd >= 0) {
            NativePty.setPtyWindowSize(ptyFd, safeRows, safeCols, cellWidth, cellHeight)
        }
    }

    fun sendInterrupt() {
        write(byteArrayOf(0x03)) // Ctrl+C
    }

    fun terminate() {
        val currentPid = pid
        running.set(false)
        writeQueue.offer(ByteArray(0))
        if (currentPid > 0) {
            NativePty.killProcessGroup(currentPid, SIGHUP)
            Thread {
                try {
                    Thread.sleep(250)
                    NativePty.killProcessGroup(currentPid, SIGKILL)
                } catch (_: Throwable) {}
            }.start()
        }
        closePfdQuietly()
    }

    @Synchronized
    private fun closePfdQuietly() {
        try {
            pfd?.close()
        } catch (_: Throwable) {}
        pfd = null
        ptyFd = -1
    }

    companion object {
        private const val TAG = "DebTermSession"
        private const val SIGHUP = 1
        private const val SIGKILL = 9
    }
}
