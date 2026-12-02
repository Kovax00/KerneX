package com.kaliterm.app.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Localhost-only authenticated bridge enabling Kali Linux CLI utilities
 * (kaliterm-open, kaliterm-clip-get, kaliterm-clip-set, kaliterm-toast)
 * to seamlessly interact with Android OS capabilities.
 *
 * Line-oriented protocol over 127.0.0.1:<port>:
 *   <token> <ACTION> [payload]
 */
class DebTermBridgeServer(private val context: Context) {
    val token: String = ByteArray(16).apply { SecureRandom().nextBytes(this) }
        .joinToString("") { "%02x".format(it) }

    @Volatile
    var port: Int = -1
        private set

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var thread: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastClipText: String = ""

    fun start() {
        if (!running.compareAndSet(false, true)) return
        try {
            val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            port = ss.localPort
            thread = Thread({
                while (running.get()) {
                    try {
                        val client = ss.accept()
                        handleClient(client)
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            }, "DebTerm-Bridge").apply {
                isDaemon = true
                start()
            }
            Log.i(TAG, "Bridge listening on 127.0.0.1:$port")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to start bridge server", e)
            running.set(false)
        }
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Throwable) {}
        serverSocket = null
        port = -1
    }

    private fun handleClient(socket: Socket) {
        Thread {
            socket.use { s ->
                s.soTimeout = 3000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val writer = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
                val header = reader.readLine() ?: return@use
                val parts = header.split(" ", limit = 3)
                if (parts.size < 2 || parts[0] != token) {
                    writer.write("ERR unauthorized\n")
                    writer.flush()
                    return@use
                }
                val action = parts[1]
                val arg = parts.getOrElse(2) { "" }

                when (action) {
                    "OPEN" -> {
                        val url = arg.trim()
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            mainHandler.post {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (e: Throwable) {
                                    Toast.makeText(context, "Cannot open URL: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                            writer.write("OK\n")
                        } else {
                            writer.write("ERR invalid_url\n")
                        }
                    }
                    "TOAST" -> {
                        val msg = arg.ifBlank { "KerneX Kali" }
                        mainHandler.post {
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        writer.write("OK\n")
                    }
                    "CLIP_SET" -> {
                        val sb = StringBuilder()
                        if (arg.isNotEmpty()) sb.append(arg)
                        val cbuf = CharArray(4096)
                        var n = reader.read(cbuf)
                        while (n != -1) {
                            sb.append(cbuf, 0, n)
                            n = reader.read(cbuf)
                        }
                        val clipText = sb.toString()
                        lastClipText = clipText
                        val latch = CountDownLatch(1)
                        mainHandler.post {
                            try {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("KerneX Kali", clipText))
                            } finally {
                                latch.countDown()
                            }
                        }
                        latch.await(2, TimeUnit.SECONDS)
                        writer.write("OK\n")
                    }
                    "CLIP_GET" -> {
                        var clipResult = ""
                        val latch = CountDownLatch(1)
                        mainHandler.post {
                            try {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val item = cm.primaryClip?.getItemAt(0)
                                clipResult = item?.coerceToText(context)?.toString() ?: ""
                            } finally {
                                latch.countDown()
                            }
                        }
                        latch.await(2, TimeUnit.SECONDS)
                        if (clipResult.isEmpty() && lastClipText.isNotEmpty()) {
                            clipResult = lastClipText
                        }
                        writer.write(clipResult)
                    }
                    else -> writer.write("ERR unknown_action\n")
                }
                writer.flush()
            }
        }.start()
    }

    companion object {
        private const val TAG = "DebTermBridge"
    }
}
