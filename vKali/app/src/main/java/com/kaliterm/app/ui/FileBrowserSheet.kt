package com.kaliterm.app.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.kaliterm.app.core.DebianInstaller
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File

/**
 * Built-in Kali RootFS & Android /sdcard File Explorer with integrated text/code editor
 * and one-tap "Open in Terminal" action.
 */
object FileBrowserSheet {

    fun show(
        context: Context,
        rootfsDir: File,
        onOpenDirectoryInTerminal: (guestPath: String) -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        var currentGuestPath = "/root"

        fun guestToHost(guestPath: String): File {
            val normalized = guestPath.trimEnd('/').ifEmpty { "/" }
            if (normalized == "/sdcard" || normalized.startsWith("/sdcard/")) {
                val sd = Environment.getExternalStorageDirectory()
                val rel = normalized.removePrefix("/sdcard").trimStart('/')
                return if (rel.isEmpty()) sd else File(sd, rel)
            }
            val rel = normalized.trimStart('/')
            return if (rel.isEmpty()) rootfsDir else File(rootfsDir, rel)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 14.dp(), 16.dp(), 18.dp())
        }

        val titleTv = TextView(context).apply {
            text = "Kali Linux File Explorer"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }
        val pathTv = TextView(context).apply {
            text = currentGuestPath
            setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setPadding(0, 4.dp(), 0, 8.dp())
        }
        root.addView(titleTv)
        root.addView(pathTv)

        // Quick-jump shortcut chips
        val shortcutsScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val shortcutsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val shortcuts = listOf("/root", "/etc", "/home", "/var/log", "/usr/local/bin", "/sdcard")

        val listScroll = ScrollView(context)
        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8.dp(), 0, 0)
        }
        listScroll.addView(listContainer)

        lateinit var navigate: (String) -> Unit

        for (sc in shortcuts) {
            val chip = TextView(context).apply {
                text = sc
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                background = ContextCompat.getDrawable(context, R.drawable.bg_tab_inactive)
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setPadding(10.dp(), 6.dp(), 10.dp(), 6.dp())
                setOnClickListener { navigate(sc) }
            }
            shortcutsRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = 6.dp()
            })
        }
        shortcutsScroll.addView(shortcutsRow)
        root.addView(shortcutsScroll)

        // Action bar: Open in Terminal + Copy Path + New File
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10.dp(), 0, 4.dp())
        }
        val btnOpenHere = Button(context).apply {
            text = "Open Here in Terminal"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.debian_crimson))
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setOnClickListener {
                dialog.dismiss()
                onOpenDirectoryInTerminal(currentGuestPath)
            }
        }
        val btnCopyPath = Button(context).apply {
            text = "Copy Path"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_elevated))
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 12.5f
            setOnClickListener {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Path", currentGuestPath))
                Toast.makeText(context, "Copied: $currentGuestPath", Toast.LENGTH_SHORT).show()
            }
        }
        actionsRow.addView(btnOpenHere, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = 6.dp() })
        actionsRow.addView(btnCopyPath, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f))
        root.addView(actionsRow)
        root.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 310.dp()))

        fun openEditorDialog(hostFile: File, guestPath: String) {
            if (hostFile.length() > 512 * 1024) {
                Toast.makeText(context, "File is larger than 512 KB — edit with nano/vim in terminal.", Toast.LENGTH_SHORT).show()
                return
            }
            val content = try {
                hostFile.readText(Charsets.UTF_8)
            } catch (e: Throwable) {
                Toast.makeText(context, "Cannot read file: ${e.message}", Toast.LENGTH_SHORT).show()
                return
            }
            val editor = EditText(context).apply {
                setText(content)
                typeface = Typeface.MONOSPACE
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setBackgroundColor(ContextCompat.getColor(context, R.color.bg_primary))
                setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
                gravity = Gravity.TOP or Gravity.START
                minLines = 12
                maxLines = 20
            }
            AlertDialog.Builder(context)
                .setTitle(guestPath)
                .setView(editor)
                .setPositiveButton("Save") { _, _ ->
                    try {
                        hostFile.writeText(editor.text.toString(), Charsets.UTF_8)
                        Toast.makeText(context, "Saved $guestPath", Toast.LENGTH_SHORT).show()
                        navigate(currentGuestPath)
                    } catch (e: Throwable) {
                        Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Close", null)
                .show()
        }

        navigate = { targetGuest ->
            val clean = targetGuest.replace(Regex("/+"), "/").let {
                if (it.length > 1) it.trimEnd('/') else "/"
            }
            currentGuestPath = clean
            pathTv.text = currentGuestPath
            listContainer.removeAllViews()

            val hostDir = guestToHost(currentGuestPath)
            if (currentGuestPath != "/") {
                val parent = currentGuestPath.substringBeforeLast('/', "").ifEmpty { "/" }
                val upRow = TextView(context).apply {
                    text = "📁  ..  (parent directory)"
                    setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                    textSize = 13.5f
                    typeface = Typeface.MONOSPACE
                    background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
                    setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                    setOnClickListener { navigate(parent) }
                }
                listContainer.addView(upRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 5.dp()
                })
            }

            val entries = hostDir.listFiles()?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
            if (entries.isEmpty()) {
                val emptyTv = TextView(context).apply {
                    text = if (hostDir.exists()) "(Empty directory)" else "(Directory not accessible — grant storage permission for /sdcard)"
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12.5f
                    setPadding(8.dp(), 16.dp(), 8.dp(), 16.dp())
                }
                listContainer.addView(emptyTv)
            } else {
                for (entry in entries.take(150)) {
                    val isLink = DebianInstaller.isSymlink(entry)
                    val isDir = entry.isDirectory
                    val icon = when {
                        isLink -> "🔗"
                        isDir -> "📁"
                        else -> "📄"
                    }
                    val meta = if (isDir) "dir" else DebianInstaller.formatSize(entry.length())
                    val childGuest = if (currentGuestPath == "/") "/${entry.name}" else "$currentGuestPath/${entry.name}"

                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
                        setPadding(12.dp(), 9.dp(), 12.dp(), 9.dp())
                        setOnClickListener {
                            if (isDir) navigate(childGuest) else openEditorDialog(entry, childGuest)
                        }
                    }
                    val nameTv = TextView(context).apply {
                        text = "$icon  ${entry.name}"
                        setTextColor(
                            ContextCompat.getColor(
                                context,
                                if (isDir) R.color.accent_cyan else R.color.text_primary
                            )
                        )
                        textSize = 13f
                        typeface = Typeface.MONOSPACE
                    }
                    val metaTv = TextView(context).apply {
                        text = meta
                        setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                        textSize = 11.5f
                        typeface = Typeface.MONOSPACE
                    }
                    row.addView(nameTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(metaTv)
                    listContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = 5.dp()
                    })
                }
            }
        }

        navigate("/root")
        dialog.setContentView(root)
        dialog.show()
    }
}
