package com.kaliterm.app.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.kaliterm.app.R
import com.kaliterm.app.terminal.TerminalSession
import com.kaliterm.app.ui.MainActivity

/**
 * Persistent Foreground Service managing live Kali Linux terminal sessions, CPU WakeLock + WifiLock
 * for uninterrupted background execution, optional native root chroot, and the local IPC bridge.
 */
class DebTermService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): DebTermService = this@DebTermService
    }

    interface ServiceListener {
        fun onSessionsChanged()
        fun onSessionOutput(session: TerminalSession)
        fun onSessionTitleChanged(session: TerminalSession, title: String)
        fun onSessionFinished(session: TerminalSession, exitCode: Int)
        fun onSessionBell(session: TerminalSession)
        fun onClipboardCopy(session: TerminalSession, text: String)
        fun onWakeLockChanged(held: Boolean)
    }

    private val binder = LocalBinder()
    val sessions: MutableList<TerminalSession> = mutableListOf()

    lateinit var prefs: DebTermPreferences
        private set
    lateinit var installer: DebianInstaller
        private set
    lateinit var environment: DebianEnvironment
        private set
    lateinit var bridgeServer: DebTermBridgeServer
        private set

    var listener: ServiceListener? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    val isWakeLockHeld: Boolean
        get() = wakeLock?.isHeld == true

    val activeEngineName: String
        get() = if (prefs.useRootChroot && RootChrootEngine.isRootAvailable()) "Chroot (Root)" else "PRoot"

    override fun onCreate() {
        super.onCreate()
        prefs = DebTermPreferences(this)
        installer = DebianInstaller(this)
        environment = DebianEnvironment(this, installer, prefs)
        bridgeServer = DebTermBridgeServer(this).apply { start() }
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_EXIT_ALL -> {
                terminateAllSessions()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_WAKELOCK -> {
                toggleWakeLock()
            }
        }
        updateNotification()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep background Kali Linux sessions, servers, and AI agents alive even if swiped from Recents!
        if (sessions.any { it.isRunning }) {
            if (prefs.autoBackgroundWakeLock && !isWakeLockHeld) {
                acquireWakeLock()
            }
            updateNotification()
        } else {
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    fun createSession(
        workingDir: String = "/root",
        rows: Int = 24,
        cols: Int = 80,
        initialTitle: String? = null,
        initialCommand: String? = null
    ): TerminalSession {
        environment.prepareRuntime()

        val suPath = if (prefs.useRootChroot) RootChrootEngine.findSuBinary() else null
        val spec = if (suPath != null) {
            RootChrootEngine.buildChrootLaunchSpec(
                suPath = suPath,
                filesDir = filesDir,
                rootfsDir = installer.rootfsDir,
                workingDir = workingDir,
                bridgePort = bridgeServer.port,
                bridgeToken = bridgeServer.token,
                mountSdcard = prefs.mountSdcard,
                abi = installer.detectDeviceAbi()
            )
        } else {
            environment.buildProotLaunchSpec(
                workingDir = workingDir,
                bridgePort = bridgeServer.port,
                bridgeToken = bridgeServer.token
            )
        }

        val tabIndex = sessions.size + 1
        val title = initialTitle ?: "kali #$tabIndex"
        val session = TerminalSession(
            executablePath = spec.executable,
            cwd = spec.cwd,
            args = spec.args,
            envVars = spec.envVars,
            initialTitle = title,
            initialCommand = initialCommand
        )
        session.callback = object : TerminalSession.SessionCallback {
            override fun onTextChanged(session: TerminalSession) {
                listener?.onSessionOutput(session)
            }

            override fun onTitleChanged(session: TerminalSession, title: String) {
                listener?.onSessionTitleChanged(session, title)
            }

            override fun onSessionFinished(session: TerminalSession, exitCode: Int) {
                listener?.onSessionFinished(session, exitCode)
                if (sessions.none { it.isRunning }) {
                    releaseWakeLock()
                }
                updateNotification()
            }

            override fun onBell(session: TerminalSession) {
                listener?.onSessionBell(session)
            }

            override fun onClipboardCopy(session: TerminalSession, text: String) {
                listener?.onClipboardCopy(session, text)
            }
        }

        sessions.add(session)
        session.start(rows = rows, cols = cols)
        if (prefs.autoBackgroundWakeLock && !isWakeLockHeld) {
            acquireWakeLock()
        }
        updateNotification()
        listener?.onSessionsChanged()
        return session
    }

    fun closeSession(session: TerminalSession) {
        session.terminate()
        sessions.remove(session)
        if (sessions.none { it.isRunning }) {
            releaseWakeLock()
        }
        updateNotification()
        listener?.onSessionsChanged()
    }

    fun terminateAllSessions() {
        val copy = sessions.toList()
        sessions.clear()
        copy.forEach { it.terminate() }
        releaseWakeLock()
        listener?.onSessionsChanged()
    }

    fun toggleWakeLock(): Boolean {
        if (isWakeLockHeld) {
            releaseWakeLock()
        } else {
            acquireWakeLock()
        }
        updateNotification()
        listener?.onWakeLockChanged(isWakeLockHeld)
        return isWakeLockHeld
    }

    @Suppress("DEPRECATION")
    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                if (wakeLock == null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KerneX Kali::SessionWakeLock")
                }
                if (wakeLock?.isHeld == false) {
                    wakeLock?.acquire(12 * 60 * 60 * 1000L)
                }
            }
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                if (wifiLock == null) {
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = wm.createWifiLock(mode, "KerneX Kali::SessionWifiLock")
                }
                if (wifiLock?.isHeld == false) {
                    wifiLock?.acquire()
                }
            }
        } catch (_: Throwable) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {}
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        terminateAllSessions()
        releaseWakeLock()
        bridgeServer.stop()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "KerneX Kali Kali Linux Sessions",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps active Kali Linux terminal sessions running in background"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val exitIntent = Intent(this, DebTermService::class.java).apply { action = ACTION_EXIT_ALL }
        val exitPi = PendingIntent.getService(this, 1, exitIntent, piFlags)

        val wlIntent = Intent(this, DebTermService::class.java).apply { action = ACTION_TOGGLE_WAKELOCK }
        val wlPi = PendingIntent.getService(this, 2, wlIntent, piFlags)

        val runningCount = sessions.count { it.isRunning }
        val statusText = buildString {
            append("$runningCount active ($activeEngineName)")
            if (isWakeLockHeld) append(" • WakeLock+WiFi ON")
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kaliterm_notif)
            .setContentTitle("KerneX Kali — Kali GNU/Linux Rolling")
            .setContentText(statusText)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .addAction(0, if (isWakeLockHeld) "Release Lock" else "WakeLock", wlPi)
            .addAction(0, "Exit All", exitPi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "kaliterm_sessions"
        private const val NOTIFICATION_ID = 1042
        const val ACTION_EXIT_ALL = "com.kaliterm.app.ACTION_EXIT_ALL"
        const val ACTION_TOGGLE_WAKELOCK = "com.kaliterm.app.ACTION_TOGGLE_WAKELOCK"
    }
}
