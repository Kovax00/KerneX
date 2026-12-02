package com.kaliterm.app.core

import android.os.Environment
import java.io.File

/**
 * Optional Native Root (`chroot`) Engine for already-rooted Android devices (Magisk / KernelSU / APatch).
 * Automatically detects `su` and builds a clean, leak-free native Linux chroot launcher giving
 * 100% native kernel I/O speed & true Linux root inside Kali Linux — with instant fallback to PRoot!
 */
object RootChrootEngine {

    private val SU_CANDIDATES = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/adb/magisk/magisk",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
        "/vendor/bin/su"
    )

    fun findSuBinary(): String? {
        for (path in SU_CANDIDATES) {
            val f = File(path)
            if (f.exists() && f.canExecute()) return path
        }
        return null
    }

    fun isRootAvailable(): Boolean = findSuBinary() != null

    /**
     * Writes an idempotent root chroot bootstrap script into app private storage
     * and returns a [LaunchSpec] executing Kali Linux natively via `su` + `chroot`.
     */
    fun buildChrootLaunchSpec(
        suPath: String,
        filesDir: File,
        rootfsDir: File,
        workingDir: String,
        bridgePort: Int,
        bridgeToken: String,
        mountSdcard: Boolean,
        abi: String,
        commandArgs: List<String> = listOf("/bin/bash", "--login")
    ): LaunchSpec {
        val scriptFile = File(filesDir, "kaliterm-chroot-launch.sh")
        val rootfs = rootfsDir.absolutePath
        val sdcardPath = Environment.getExternalStorageDirectory()?.absolutePath ?: "/sdcard"
        val apiExports = AiAgentCatalog.readApiKeys(rootfsDir).entries.joinToString(" ") { (k, v) ->
            val safe = v.replace("'", "'\"'\"'")
            "$k='$safe'"
        }
        val cmdJoined = commandArgs.joinToString(" ") { arg ->
            "'" + arg.replace("'", "'\"'\"'") + "'"
        }

        val script = buildString {
            appendLine("#!/system/bin/sh")
            appendLine("ROOTFS='$rootfs'")
            appendLine("mount_if_needed() {")
            appendLine("  if ! grep -qs \" \$2 \" /proc/mounts; then")
            appendLine("    mkdir -p \"\$2\"")
            appendLine("    mount \$1 \"\$2\" 2>/dev/null || true")
            appendLine("  fi")
            appendLine("}")
            appendLine("mount_if_needed '-t proc proc' \"\$ROOTFS/proc\"")
            appendLine("mount_if_needed '-t sysfs sysfs' \"\$ROOTFS/sys\"")
            appendLine("mount_if_needed '--bind /dev' \"\$ROOTFS/dev\"")
            appendLine("mount_if_needed '-t devpts devpts' \"\$ROOTFS/dev/pts\"")
            if (mountSdcard) {
                appendLine("if [ -d '$sdcardPath' ]; then")
                appendLine("  mount_if_needed '--bind $sdcardPath' \"\$ROOTFS/sdcard\"")
                appendLine("  mount_if_needed '--bind $sdcardPath' \"\$ROOTFS/mnt/sdcard\"")
                appendLine("fi")
            }
            appendLine("unset LD_PRELOAD")
            appendLine("exec chroot \"\$ROOTFS\" /usr/bin/env -i \\")
            appendLine("  HOME=/root USER=root LOGNAME=root SHELL=/bin/bash \\")
            appendLine("  TERM=xterm-256color COLORTERM=truecolor LANG=C.UTF-8 LC_ALL=C.UTF-8 \\")
            appendLine("  PATH=/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \\")
            appendLine("  DISPLAY=:0 BROWSER=/usr/local/bin/kaliterm-open GEMINI_FORCE_FILE_STORAGE=true \\")
            appendLine("  UV_USE_IO_URING=0 NODE_OPTIONS=--dns-result-order=ipv4first \\")
            appendLine("  KALITERM_ENGINE=chroot KALITERM_VERSION=1.4.0-kali ANDROID_ABI=$abi \\")
            if (bridgePort > 0 && bridgeToken.isNotEmpty()) {
                appendLine("  KALITERM_BRIDGE_PORT=$bridgePort KALITERM_BRIDGE_TOKEN=$bridgeToken \\")
            }
            if (apiExports.isNotEmpty()) {
                appendLine("  $apiExports \\")
            }
            appendLine("  /bin/bash -c \"cd '$workingDir' 2>/dev/null || cd /root; exec $cmdJoined\"")
        }

        scriptFile.writeText(script, Charsets.UTF_8)
        NativePty.chmodPath(scriptFile.absolutePath, 0x1ED) // 0755

        return LaunchSpec(
            executable = suPath,
            cwd = filesDir.absolutePath,
            args = arrayOf("su", "-c", "/system/bin/sh '${scriptFile.absolutePath}'"),
            envVars = arrayOf(
                "PATH=/system/bin:/system/xbin:/sbin:/vendor/bin",
                "TERM=xterm-256color",
                "HOME=/root"
            )
        )
    }
}
