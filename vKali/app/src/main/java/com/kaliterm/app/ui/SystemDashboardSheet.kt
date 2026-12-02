package com.kaliterm.app.ui

import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.kaliterm.app.core.BackgroundExecutionHelper
import com.kaliterm.app.core.DebTermPreferences
import com.kaliterm.app.core.DebTermService
import com.kaliterm.app.core.DebianInstaller
import com.kaliterm.app.core.RootChrootEngine
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Real-time System & Kali Linux Environment Dashboard:
 * Hardware metrics, PRoot/Kali Linux health diagnostics, WakeLock & Seccomp toggles,
 * DNS sync, RootFS .tar.gz Backup, and Factory Reset.
 */
object SystemDashboardSheet {
    private val ioExecutor = Executors.newSingleThreadExecutor()

    fun show(
        context: Context,
        service: DebTermService,
        onFactoryResetRequested: () -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        val scroll = ScrollView(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 14.dp(), 16.dp(), 22.dp())
        }
        scroll.addView(root)

        val titleTv = TextView(context).apply {
            text = "Kali Linux System Dashboard"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(titleTv)

        val env = service.environment
        val installer = service.installer
        val prefs = service.prefs

        // Collect live hardware stats
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val usedMem = memInfo.totalMem - memInfo.availMem
        val dnsList = env.getActiveDnsServers().joinToString(", ")

        val infoCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
            setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
        }

        val diskTv = TextView(context).apply {
            text = "RootFS Disk:  calculating…"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            typeface = Typeface.MONOSPACE
            textSize = 12f
        }

        val rootAvailable = RootChrootEngine.isRootAvailable()
        val bgProtected = BackgroundExecutionHelper.isIgnoringBatteryOptimizations(context)
        val oem = BackgroundExecutionHelper.detectOem()

        val statsLines = listOf(
            "OS Release:   ${env.readDebianPrettyName()}",
            "Device ABI:   ${installer.detectDeviceAbi()} (Android ${Build.VERSION.RELEASE})",
            "OEM / ROM:    ${oem.displayName}",
            "Engine:       ${service.activeEngineName} (su: ${if (rootAvailable) "DETECTED" else "no root"})",
            "Background:   ${if (bgProtected) "UNRESTRICTED ✓" else "OPTIMIZED ⚠ (tap below)"}",
            "Kernel:       ${System.getProperty("os.version") ?: "Linux"}",
            "CPU Cores:    ${Runtime.getRuntime().availableProcessors()} cores",
            "Memory:       ${DebianInstaller.formatSize(usedMem)} / ${DebianInstaller.formatSize(memInfo.totalMem)}",
            "Active DNS:   $dnsList",
            "PRoot Bin:    ${if (env.prootBinary.canExecute()) "READY" else "MISSING"}",
            "IPC Bridge:   127.0.0.1:${service.bridgeServer.port}",
            "Sessions:     ${service.sessions.count { it.isRunning }} running / ${service.sessions.size} tabs"
        )
        for (line in statsLines) {
            infoCard.addView(TextView(context).apply {
                text = line
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setPadding(0, 2.dp(), 0, 2.dp())
            })
        }
        infoCard.addView(diskTv)
        root.addView(infoCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
            bottomMargin = 12.dp()
        })

        ioExecutor.execute {
            val sizeBytes = installer.getRootfsSizeBytes()
            root.post {
                diskTv.text = "RootFS Disk:  ${DebianInstaller.formatSize(sizeBytes)}"
            }
        }

        fun addToggle(label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
            val sw = Switch(context).apply {
                text = label
                isChecked = checked
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                textSize = 13.5f
                setPadding(4.dp(), 8.dp(), 4.dp(), 8.dp())
                setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
            }
            root.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // Prominent Multi-OEM Background Execution Configurator CTA
        val btnBgSetup = Button(context).apply {
            text = if (bgProtected) {
                "⚡ Guía Segundo Plano (${oem.displayName})"
            } else {
                "⚠ Configurar Segundo Plano (${oem.displayName})"
            }
            isAllCaps = false
            setBackgroundColor(
                if (bgProtected) 0xFF132F21.toInt() else ContextCompat.getColor(context, R.color.debian_crimson)
            )
            setTextColor(Color.WHITE)
            setOnClickListener {
                dialog.dismiss()
                BackgroundSetupDialog.show(context, prefs)
            }
        }
        root.addView(btnBgSetup, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 10.dp()
        })

        addToggle("Auto WakeLock + Wi-Fi Lock en segundo plano", prefs.autoBackgroundWakeLock) {
            prefs.autoBackgroundWakeLock = it
        }
        addToggle("Keep CPU & Wi-Fi Awake Now (WakeLock)", service.isWakeLockHeld) {
            if (it != service.isWakeLockHeld) service.toggleWakeLock()
        }
        addToggle(
            if (rootAvailable) "Native Root Chroot Engine (su detectado ⚡)" else "Native Root Chroot Engine (requiere su)",
            prefs.useRootChroot && rootAvailable
        ) { enabled ->
            if (enabled && !rootAvailable) {
                Toast.makeText(context, "No se detectó binario su (Magisk/KernelSU). Usando PRoot.", Toast.LENGTH_SHORT).show()
            } else {
                prefs.useRootChroot = enabled
                Toast.makeText(
                    context,
                    if (enabled) "Nuevas pestañas usarán Chroot Nativo (su)" else "Nuevas pestañas usarán PRoot",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        addToggle("Mount Android Storage (/sdcard)", prefs.mountSdcard) {
            prefs.mountSdcard = it
            Toast.makeText(context, "Applies to new terminal tabs", Toast.LENGTH_SHORT).show()
        }
        addToggle("PRoot Compatibility Mode (PROOT_NO_SECCOMP)", prefs.disableSeccomp) {
            prefs.disableSeccomp = it
            Toast.makeText(context, "Applies to new terminal tabs", Toast.LENGTH_SHORT).show()
        }

        // Action buttons
        val btnSyncDns = Button(context).apply {
            text = "Sync /etc/resolv.conf from Android Network"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_elevated))
            setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            setOnClickListener {
                env.syncDnsConfig()
                Toast.makeText(context, "Synced DNS: ${env.getActiveDnsServers().joinToString(", ")}", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(btnSyncDns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dp()
        })

        val btnBackup = Button(context).apply {
            text = "Export Kali RootFS Backup (.tar.gz)"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_elevated))
            setTextColor(ContextCompat.getColor(context, R.color.accent_green))
            setOnClickListener {
                isEnabled = false
                text = "Exporting backup…"
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val outDir = context.getExternalFilesDir(null) ?: context.filesDir
                val outFile = File(outDir, "kaliterm-backup-$stamp.tar.gz")
                ioExecutor.execute {
                    try {
                        installer.exportBackupTarGz(outFile) { _, msg ->
                            root.post { text = msg }
                        }
                        root.post {
                            isEnabled = true
                            text = "Backup Saved: ${outFile.name}"
                            Toast.makeText(context, "Saved to ${outFile.absolutePath}", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Throwable) {
                        root.post {
                            isEnabled = true
                            text = "Export Kali RootFS Backup (.tar.gz)"
                            Toast.makeText(context, "Backup failed: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        root.addView(btnBackup, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dp()
        })

        val btnReset = Button(context).apply {
            text = "Factory Reset Kali Linux RootFS"
            isAllCaps = false
            setBackgroundColor(0xFF4A1525.toInt())
            setTextColor(Color.WHITE)
            setOnClickListener {
                AlertDialog.Builder(context)
                    .setTitle("Reset Kali Linux Environment?")
                    .setMessage("This will close all active sessions, erase the current Kali rootfs, and re-extract a clean Kali Linux (Rolling) installation.")
                    .setPositiveButton("Reset") { _, _ ->
                        dialog.dismiss()
                        onFactoryResetRequested()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        root.addView(btnReset, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dp()
        })

        dialog.setContentView(scroll)
        dialog.show()
    }
}
