package com.kaliterm.app.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.kaliterm.app.core.CommandSnippet
import com.kaliterm.app.core.DebTermPreferences
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.UUID

/**
 * Command Snippets & Macro Palette with built-in Kali Linux commands and custom user snippets.
 */
object SnippetsSheet {

    fun show(
        context: Context,
        prefs: DebTermPreferences,
        onExecuteSnippet: (command: String, runImmediately: Boolean) -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 14.dp(), 16.dp(), 20.dp())
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = "Command Snippets"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }
        val btnAdd = Button(context).apply {
            text = "+ New"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.debian_crimson))
            setTextColor(Color.WHITE)
            textSize = 12.5f
        }
        headerRow.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(btnAdd)
        root.addView(headerRow)

        val scroll = ScrollView(context)
        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 10.dp(), 0, 0)
        }
        scroll.addView(listContainer)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 360.dp()))

        lateinit var render: () -> Unit

        btnAdd.setOnClickListener {
            val form = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(18.dp(), 12.dp(), 18.dp(), 4.dp())
            }
            val etTitle = EditText(context).apply { hint = "Title (e.g. Start SSH Server)" }
            val etCmd = EditText(context).apply {
                hint = "Command (e.g. ssh -p 2222 user@host)"
                typeface = Typeface.MONOSPACE
            }
            val etDesc = EditText(context).apply { hint = "Short description (optional)" }
            form.addView(etTitle)
            form.addView(etCmd)
            form.addView(etDesc)

            AlertDialog.Builder(context)
                .setTitle("Add Custom Snippet")
                .setView(form)
                .setPositiveButton("Save") { _, _ ->
                    val t = etTitle.text.toString().trim()
                    val c = etCmd.text.toString().trim()
                    if (t.isNotEmpty() && c.isNotEmpty()) {
                        val updated = prefs.getCustomSnippets() + CommandSnippet(
                            id = UUID.randomUUID().toString(),
                            title = t,
                            command = c,
                            description = etDesc.text.toString().trim(),
                            isBuiltIn = false
                        )
                        prefs.saveCustomSnippets(updated)
                        render()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        render = {
            listContainer.removeAllViews()
            for (snippet in prefs.getAllSnippets()) {
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
                    setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                }
                val topRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val nameTv = TextView(context).apply {
                    text = snippet.title
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                }
                topRow.addView(nameTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                if (!snippet.isBuiltIn) {
                    val delTv = TextView(context).apply {
                        text = "Delete"
                        setTextColor(ContextCompat.getColor(context, R.color.debian_crimson))
                        textSize = 12f
                        setPadding(8.dp(), 2.dp(), 4.dp(), 2.dp())
                        setOnClickListener {
                            val remaining = prefs.getCustomSnippets().filterNot { it.id == snippet.id }
                            prefs.saveCustomSnippets(remaining)
                            render()
                        }
                    }
                    topRow.addView(delTv)
                }

                val cmdTv = TextView(context).apply {
                    text = "$ ${snippet.command}"
                    setTextColor(ContextCompat.getColor(context, R.color.accent_green))
                    typeface = Typeface.MONOSPACE
                    textSize = 12f
                    setPadding(0, 4.dp(), 0, 2.dp())
                }
                val descTv = TextView(context).apply {
                    text = snippet.description
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 11.5f
                }

                val btnRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 8.dp(), 0, 0)
                }
                val btnRun = TextView(context).apply {
                    text = "▶ Run Now"
                    setTextColor(Color.WHITE)
                    background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key_active)
                    textSize = 12f
                    setPadding(12.dp(), 5.dp(), 12.dp(), 5.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onExecuteSnippet(snippet.command, true)
                    }
                }
                val btnInsert = TextView(context).apply {
                    text = "Insert Only"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key)
                    textSize = 12f
                    setPadding(12.dp(), 5.dp(), 12.dp(), 5.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onExecuteSnippet(snippet.command, false)
                    }
                }
                btnRow.addView(btnRun, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 8.dp()
                })
                btnRow.addView(btnInsert)

                card.addView(topRow)
                card.addView(cmdTv)
                if (snippet.description.isNotEmpty()) card.addView(descTv)
                card.addView(btnRow)

                listContainer.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 8.dp()
                })
            }
        }

        render()
        dialog.setContentView(root)
        dialog.show()
    }
}
