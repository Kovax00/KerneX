package com.kaliterm.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.kaliterm.app.core.DebianEnvironment
import com.kaliterm.app.core.DebianPackage
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.concurrent.Executors

/**
 * Visual Kali Linux APT & Tools Manager sheet.
 * Provides one-tap Developer Stacks, custom package installer, live update/upgrade,
 * and instant searchable view of installed dpkg packages.
 */
object AptManagerSheet {

    private data class DevStack(
        val title: String,
        val subtitle: String,
        val packages: String,
        val accentColor: Int
    )

    private val DEV_STACKS = listOf(
        DevStack("Kali Top 10", "kali-tools-top10 metapackage", "kali-tools-top10", 0xFF367BF0.toInt()),
        DevStack("Web Recon", "gobuster + ffuf + nikto + whatweb", "gobuster ffuf nikto whatweb sqlmap", 0xFF00E5FF.toInt()),
        DevStack("Net & Sniff", "tshark + tcpdump + traceroute", "tshark tcpdump traceroute socat", 0xFF2EE67D.toInt()),
        DevStack("Passwords", "john + hydra + hashcat", "john hydra hashcat", 0xFFF59E0B.toInt()),
        DevStack("Forensics", "binwalk + gdb + exiftool + strace", "binwalk gdb exiftool strace ltrace", 0xFFA855F7.toInt()),
        DevStack("Python 3", "python3 + pip + venv", "python3 python3-pip python3-venv", 0xFF3B82F6.toInt()),
        DevStack("C/C++ GCC", "build-essential + cmake + gdb", "build-essential gcc g++ cmake make gdb", 0xFFEF4444.toInt()),
        DevStack("Pro CLI", "git + tmux + neovim + fzf + rg", "git tmux neovim fzf ripgrep", 0xFF06B6D4.toInt())
    )

    private val ioExecutor = Executors.newSingleThreadExecutor()

    fun show(
        context: Context,
        environment: DebianEnvironment,
        onRunInTerminal: (title: String, command: String) -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 14.dp(), 16.dp(), 20.dp())
        }

        // Header
        val header = TextView(context).apply {
            text = "Kali Linux APT & Tools Manager"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }
        val sub = TextView(context).apply {
            text = "Install real Kali Linux (Rolling) packages directly via APT"
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 12.5f
            setPadding(0, 2.dp(), 0, 12.dp())
        }
        root.addView(header)
        root.addView(sub)

        // Update & Upgrade CTA + Custom Install Row
        val btnUpdate = Button(context).apply {
            text = "↻  apt update && apt full-upgrade -y"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.debian_crimson))
            setTextColor(Color.WHITE)
            setOnClickListener {
                dialog.dismiss()
                onRunInTerminal("apt upgrade", "apt update && apt full-upgrade -y")
            }
        }
        root.addView(btnUpdate, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val installRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 10.dp(), 0, 10.dp())
        }
        val etPkg = EditText(context).apply {
            hint = "Package (e.g. gobuster sqlmap hydra kali-tools-top10)"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
            setPadding(12.dp(), 9.dp(), 12.dp(), 9.dp())
            textSize = 13.5f
            isSingleLine = true
        }
        val btnInstall = Button(context).apply {
            text = "Install"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.accent_cyan))
            setTextColor(0xFF0D1117.toInt())
            setOnClickListener {
                val pkgs = etPkg.text.toString().trim()
                if (pkgs.isNotEmpty()) {
                    dialog.dismiss()
                    onRunInTerminal("install $pkgs", "apt update && apt install -y $pkgs")
                }
            }
        }
        installRow.addView(etPkg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = 8.dp()
        })
        installRow.addView(btnInstall, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(installRow)

        // Quick Developer Stacks horizontal cards
        val stacksLabel = TextView(context).apply {
            text = "KALI SECURITY & DEV STACKS"
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 4.dp(), 0, 6.dp())
        }
        root.addView(stacksLabel)

        val hScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val stackRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (stack in DEV_STACKS) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
                setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                setOnClickListener {
                    dialog.dismiss()
                    onRunInTerminal(stack.title, "apt update && apt install -y ${stack.packages}")
                }
            }
            val titleTv = TextView(context).apply {
                text = stack.title
                setTextColor(stack.accentColor)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            }
            val descTv = TextView(context).apply {
                text = stack.subtitle
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                textSize = 11.5f
                setPadding(0, 3.dp(), 0, 0)
            }
            card.addView(titleTv)
            card.addView(descTv)
            stackRow.addView(card, LinearLayout.LayoutParams(154.dp(), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = 8.dp()
            })
        }
        hScroll.addView(stackRow)
        root.addView(hScroll)

        // Installed Packages Header + Filter
        val installedHeader = TextView(context).apply {
            text = "INSTALLED KALI PACKAGES (loading…)"
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 14.dp(), 0, 6.dp())
        }
        root.addView(installedHeader)

        val etFilter = EditText(context).apply {
            hint = "Filter installed packages…"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
            setPadding(12.dp(), 8.dp(), 12.dp(), 8.dp())
            textSize = 13f
            isSingleLine = true
        }
        root.addView(etFilter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val pkgScroll = ScrollView(context)
        val pkgListContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8.dp(), 0, 0)
        }
        pkgScroll.addView(pkgListContainer)
        root.addView(pkgScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 260.dp()))

        var allPackages: List<DebianPackage> = emptyList()

        fun renderPackages(filter: String) {
            pkgListContainer.removeAllViews()
            val q = filter.trim().lowercase()
            val filtered = if (q.isEmpty()) allPackages else allPackages.filter {
                it.name.lowercase().contains(q) || it.summary.lowercase().contains(q)
            }
            installedHeader.text = "INSTALLED KALI PACKAGES (${filtered.size} / ${allPackages.size})"
            val shown = filtered.take(80)
            for (pkg in shown) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
                    setPadding(12.dp(), 8.dp(), 12.dp(), 8.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onRunInTerminal("pkg: ${pkg.name}", "apt show ${pkg.name}")
                    }
                }
                val topLine = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                val nameTv = TextView(context).apply {
                    text = pkg.name
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 13.5f
                    typeface = Typeface.MONOSPACE
                }
                val verTv = TextView(context).apply {
                    text = "${pkg.version} • ${pkg.installedSizeKb} KB"
                    setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
                    textSize = 11f
                    gravity = Gravity.END
                }
                topLine.addView(nameTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                topLine.addView(verTv)
                val sumTv = TextView(context).apply {
                    text = pkg.summary.ifBlank { pkg.section }
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 11.5f
                    maxLines = 1
                }
                row.addView(topLine)
                row.addView(sumTv)
                pkgListContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 6.dp()
                })
            }
            if (filtered.size > 80) {
                val moreTv = TextView(context).apply {
                    text = "Showing first 80 of ${filtered.size} matches — refine filter to see more."
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setPadding(0, 6.dp(), 0, 6.dp())
                }
                pkgListContainer.addView(moreTv)
            }
        }

        etFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderPackages(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        ioExecutor.execute {
            val pkgs = environment.readInstalledPackages()
            root.post {
                allPackages = pkgs
                renderPackages(etFilter.text.toString())
            }
        }

        dialog.setContentView(root)
        dialog.show()
    }
}
