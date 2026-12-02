package com.kaliterm.app.core

import android.content.Context
import android.content.SharedPreferences
import com.kaliterm.app.terminal.TerminalColors
import com.kaliterm.app.terminal.TerminalEmulator
import org.json.JSONArray
import org.json.JSONObject

data class CommandSnippet(
    val id: String,
    val title: String,
    val command: String,
    val description: String,
    val isBuiltIn: Boolean = false
)

class DebTermPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("kaliterm_prefs", Context.MODE_PRIVATE)

    init {
        if (!prefs.getBoolean(KEY_ZOOM_DEFAULT_V2, false)) {
            val edit = prefs.edit().putBoolean(KEY_ZOOM_DEFAULT_V2, true)
            if (!prefs.contains(KEY_FONT_SIZE) || prefs.getFloat(KEY_FONT_SIZE, DEFAULT_FONT_SIZE_SP) == 12.0f) {
                edit.putFloat(KEY_FONT_SIZE, DEFAULT_FONT_SIZE_SP)
            }
            edit.apply()
        }
    }

    var themeId: String
        get() = prefs.getString(KEY_THEME_ID, TerminalColors.DEBIAN_DARK.id) ?: TerminalColors.DEBIAN_DARK.id
        set(value) = prefs.edit().putString(KEY_THEME_ID, value).apply()

    val theme: TerminalColors.Theme
        get() = TerminalColors.byId(themeId)

    var fontSizeSp: Float
        get() = prefs.getFloat(KEY_FONT_SIZE, DEFAULT_FONT_SIZE_SP).coerceIn(7f, 32f)
        set(value) = prefs.edit().putFloat(KEY_FONT_SIZE, value.coerceIn(7f, 32f)).apply()

    var cursorStyle: TerminalEmulator.CursorStyle
        get() = when (prefs.getString(KEY_CURSOR_STYLE, "BLOCK")) {
            "UNDERLINE" -> TerminalEmulator.CursorStyle.UNDERLINE
            "BAR" -> TerminalEmulator.CursorStyle.BAR
            else -> TerminalEmulator.CursorStyle.BLOCK
        }
        set(value) = prefs.edit().putString(KEY_CURSOR_STYLE, value.name).apply()

    var cursorBlink: Boolean
        get() = prefs.getBoolean(KEY_CURSOR_BLINK, true)
        set(value) = prefs.edit().putBoolean(KEY_CURSOR_BLINK, value).apply()

    var hapticFeedback: Boolean
        get() = prefs.getBoolean(KEY_HAPTIC, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTIC, value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var showExtraKeys: Boolean
        get() = prefs.getBoolean(KEY_EXTRA_KEYS, true)
        set(value) = prefs.edit().putBoolean(KEY_EXTRA_KEYS, value).apply()

    var disableSeccomp: Boolean
        get() = prefs.getBoolean(KEY_DISABLE_SECCOMP, false)
        set(value) = prefs.edit().putBoolean(KEY_DISABLE_SECCOMP, value).apply()

    var mountSdcard: Boolean
        get() = prefs.getBoolean(KEY_MOUNT_SDCARD, true)
        set(value) = prefs.edit().putBoolean(KEY_MOUNT_SDCARD, value).apply()

    var backgroundGuideCompleted: Boolean
        get() = prefs.getBoolean(KEY_BG_GUIDE_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_BG_GUIDE_DONE, value).apply()

    var autoBackgroundWakeLock: Boolean
        get() = prefs.getBoolean(KEY_AUTO_WAKELOCK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_WAKELOCK, value).apply()

    var useRootChroot: Boolean
        get() = prefs.getBoolean(KEY_USE_ROOT_CHROOT, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_ROOT_CHROOT, value).apply()

    fun getCustomSnippets(): List<CommandSnippet> {
        val raw = prefs.getString(KEY_CUSTOM_SNIPPETS, null) ?: return emptyList()
        val list = mutableListOf<CommandSnippet>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    CommandSnippet(
                        id = obj.optString("id", "custom_$i"),
                        title = obj.optString("title", "Snippet"),
                        command = obj.optString("command", ""),
                        description = obj.optString("description", ""),
                        isBuiltIn = false
                    )
                )
            }
        } catch (_: Throwable) {}
        return list
    }

    fun saveCustomSnippets(snippets: List<CommandSnippet>) {
        val arr = JSONArray()
        snippets.filter { !it.isBuiltIn }.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("command", s.command)
                    put("description", s.description)
                }
            )
        }
        prefs.edit().putString(KEY_CUSTOM_SNIPPETS, arr.toString()).apply()
    }

    fun getAllSnippets(): List<CommandSnippet> = BUILT_IN_SNIPPETS + getCustomSnippets()

    companion object {
        const val DEFAULT_FONT_SIZE_SP = 9.6f
        private const val KEY_ZOOM_DEFAULT_V2 = "zoom_default_80_migrated"
        private const val KEY_THEME_ID = "theme_id"
        private const val KEY_FONT_SIZE = "font_size_sp"
        private const val KEY_CURSOR_STYLE = "cursor_style"
        private const val KEY_CURSOR_BLINK = "cursor_blink"
        private const val KEY_HAPTIC = "haptic_feedback"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_EXTRA_KEYS = "show_extra_keys"
        private const val KEY_DISABLE_SECCOMP = "disable_seccomp"
        private const val KEY_MOUNT_SDCARD = "mount_sdcard"
        private const val KEY_BG_GUIDE_DONE = "bg_guide_completed"
        private const val KEY_AUTO_WAKELOCK = "auto_bg_wakelock"
        private const val KEY_USE_ROOT_CHROOT = "use_root_chroot"
        private const val KEY_CUSTOM_SNIPPETS = "custom_snippets"

        val BUILT_IN_SNIPPETS = listOf(
            CommandSnippet(
                "builtin_neofetch",
                "Neofetch / Fastfetch Kali Banner",
                "neofetch",
                "Classic Kali Dragon ASCII logo & hardware overview (or run fastfetch)",
                true
            ),
            CommandSnippet(
                "builtin_update",
                "Update & Full-Upgrade Kali",
                "apt update && apt full-upgrade -y",
                "Refresh Kali Rolling repositories and upgrade all packages",
                true
            ),
            CommandSnippet(
                "builtin_info",
                "Kali System Info (kaliterm-info)",
                "kaliterm-info",
                "Display Kali Rolling release, kernel, CPU, RAM, IP, and package stats",
                true
            ),
            CommandSnippet(
                "builtin_nmap",
                "Nmap Localhost Service Scan",
                "nmap -sV -T4 127.0.0.1",
                "Scan local listening services & versions with Nmap",
                true
            ),
            CommandSnippet(
                "builtin_ports",
                "Listening Sockets (ss)",
                "ss -tulnp",
                "List active TCP/UDP listening ports and processes",
                true
            ),
            CommandSnippet(
                "builtin_net",
                "Network Interfaces & Routes",
                "ip -br -c a && echo '' && ip route",
                "Show IPv4/IPv6 addresses and kernel routing table",
                true
            ),
            CommandSnippet(
                "builtin_dig",
                "DNS Diagnostics (dig)",
                "dig +short kali.org A && whois kali.org | head -n 20",
                "Verify DNS resolution and WHOIS queries inside Kali",
                true
            ),
            CommandSnippet(
                "builtin_htop",
                "Process Monitor (htop)",
                "htop",
                "Interactive terminal process & resource viewer",
                true
            ),
            CommandSnippet(
                "builtin_http",
                "Local Python HTTP Server",
                "python3 -m http.server 8080",
                "Serve current directory over HTTP on port 8080",
                true
            ),
            CommandSnippet(
                "builtin_sdcard",
                "Browse Android Shared Storage",
                "cd /sdcard && ls -la",
                "Jump directly into Android /sdcard directory",
                true
            ),
            CommandSnippet(
                "builtin_clean",
                "Clean APT Cache",
                "apt autoremove -y && apt clean",
                "Reclaim storage from unused Kali packages and caches",
                true
            )
        )
    }
}
