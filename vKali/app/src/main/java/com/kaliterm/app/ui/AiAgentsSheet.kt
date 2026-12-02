package com.kaliterm.app.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.kaliterm.app.core.AiAgentCatalog
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File

/**
 * Dedicated AI Agent Terminals Hub:
 * Download, install, configure API keys, and launch real AI coding & chat terminals
 * (Gemini CLI, Claude Code, OpenAI Codex/ChatGPT, OpenCode, Qwen Code, Aider, ShellGPT, LLM CLI).
 */
object AiAgentsSheet {

    fun show(
        context: Context,
        rootfsDir: File,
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
        val titleTv = TextView(context).apply {
            text = "AI Agent Terminals"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 18.5f
            setTypeface(null, Typeface.BOLD)
        }
        val subtitleTv = TextView(context).apply {
            text = "Download & run Antigravity, ZCode, Gemini, Claude, ChatGPT/Codex & open AI CLIs natively in Kali Linux"
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 12f
            setPadding(0, 3.dp(), 0, 12.dp())
        }
        root.addView(titleTv)
        root.addView(subtitleTv)

        // Top utility bar: API Keys Vault + Node.js 22 Runtime status
        val topActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 12.dp())
        }

        val savedKeys = AiAgentCatalog.readApiKeys(rootfsDir)
        val btnApiKeys = Button(context).apply {
            text = if (savedKeys.isEmpty()) "🔑 API Keys" else "🔑 API Keys (${savedKeys.size})"
            isAllCaps = false
            textSize = 12.5f
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_elevated))
            setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
            setOnClickListener {
                showApiKeysDialog(context, rootfsDir) { count ->
                    text = if (count == 0) "🔑 API Keys" else "🔑 API Keys ($count)"
                }
            }
        }

        val nodeReady = AiAgentCatalog.isNode22Installed(rootfsDir)
        val btnNode = Button(context).apply {
            text = if (nodeReady) "✓ Node 22 LTS Ready" else "⬇ Install Node 22 LTS"
            isAllCaps = false
            textSize = 12.5f
            setBackgroundColor(
                if (nodeReady) 0xFF132F21.toInt() else ContextCompat.getColor(context, R.color.bg_elevated)
            )
            setTextColor(
                ContextCompat.getColor(context, if (nodeReady) R.color.accent_green else R.color.accent_cyan)
            )
            setOnClickListener {
                dialog.dismiss()
                onRunInTerminal("Node.js 22", "kaliterm-install-node22")
            }
        }

        topActions.addView(btnApiKeys, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = 8.dp()
        })
        topActions.addView(btnNode, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f))
        root.addView(topActions)

        // Built-in instant kaliterm-ai quick banner
        val quickHint = TextView(context).apply {
            text = "Tip: OAuth logins (Google / Claude / ChatGPT) automatically open Android's browser via kaliterm-open. Built-in quick CLI: kaliterm-ai \"prompt\""
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 11.5f
            background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
            setPadding(10.dp(), 8.dp(), 10.dp(), 8.dp())
        }
        root.addView(quickHint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 10.dp()
        })

        // Scrollable AI Agent Cards
        val scroll = ScrollView(context)
        val cardsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(cardsContainer)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 380.dp()))

        for (agent in AiAgentCatalog.AGENTS) {
            val installed = agent.isInstalled(rootfsDir)

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(context, R.color.bg_elevated))
                    cornerRadius = 14f * dp
                    setStroke(
                        1.dp(),
                        if (installed) agent.accentColor else ContextCompat.getColor(context, R.color.border_subtle)
                    )
                }
                setPadding(13.dp(), 11.dp(), 13.dp(), 11.dp())
            }

            // Card Top Row: Name + Provider badge + Status badge
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val nameTv = TextView(context).apply {
                text = agent.name
                setTextColor(agent.accentColor)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            }
            val metaBadge = TextView(context).apply {
                text = "${agent.provider} • ${agent.runtimeLabel}"
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                textSize = 11f
                setPadding(8.dp(), 0, 8.dp(), 0)
            }
            val statusPill = TextView(context).apply {
                text = if (installed) "● INSTALLED" else "Available"
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (installed) R.color.accent_green else R.color.text_secondary
                    )
                )
            }
            topRow.addView(nameTv)
            topRow.addView(metaBadge, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            topRow.addView(statusPill)

            val tagTv = TextView(context).apply {
                text = agent.tagline
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                textSize = 12.5f
                setPadding(0, 4.dp(), 0, 2.dp())
            }
            val authTv = TextView(context).apply {
                text = agent.authHint
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                textSize = 11f
                setPadding(0, 0, 0, 8.dp())
            }

            // Action Buttons Row
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            if (installed) {
                val btnLaunch = TextView(context).apply {
                    text = "▶ Launch ${agent.binaryName}"
                    setTextColor(Color.WHITE)
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        setColor(agent.accentColor)
                        cornerRadius = 8f * dp
                    }
                    setPadding(14.dp(), 7.dp(), 14.dp(), 7.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onRunInTerminal(agent.name, agent.launchCommand)
                    }
                }
                val btnUpdate = TextView(context).apply {
                    text = "↻ Update"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 12f
                    background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key)
                    setPadding(11.dp(), 7.dp(), 11.dp(), 7.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onRunInTerminal("Update ${agent.name}", agent.installCommand)
                    }
                }
                val btnRemove = TextView(context).apply {
                    text = "Remove"
                    setTextColor(ContextCompat.getColor(context, R.color.debian_crimson))
                    textSize = 12f
                    setPadding(10.dp(), 7.dp(), 6.dp(), 7.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onRunInTerminal("Remove ${agent.name}", agent.uninstallCommand)
                    }
                }
                btnRow.addView(btnLaunch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 8.dp()
                })
                if (agent.id == "gemini") {
                    val btnResetAuth = TextView(context).apply {
                        text = "🔑 Reset"
                        setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                        textSize = 12f
                        background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key)
                        setPadding(10.dp(), 7.dp(), 10.dp(), 7.dp())
                        setOnClickListener {
                            dialog.dismiss()
                            onRunInTerminal("Reset Gemini Auth", "kaliterm-gemini-reset && gemini")
                        }
                    }
                    btnRow.addView(btnResetAuth, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = 6.dp()
                    })
                }
                btnRow.addView(btnUpdate, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 4.dp()
                })
                btnRow.addView(btnRemove)
            } else {
                val btnDownload = TextView(context).apply {
                    text = "⬇ Download & Install ${agent.name}"
                    setTextColor(Color.WHITE)
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        setColor(agent.accentColor)
                        cornerRadius = 8f * dp
                    }
                    setPadding(14.dp(), 7.dp(), 14.dp(), 7.dp())
                    setOnClickListener {
                        dialog.dismiss()
                        onRunInTerminal("Install ${agent.name}", agent.installCommand)
                    }
                }
                btnRow.addView(btnDownload)
            }

            card.addView(topRow)
            card.addView(tagTv)
            card.addView(authTv)
            card.addView(btnRow)

            cardsContainer.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 9.dp()
            })
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun showApiKeysDialog(
        context: Context,
        rootfsDir: File,
        onSaved: (count: Int) -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        val existing = AiAgentCatalog.readApiKeys(rootfsDir)
        val scroll = ScrollView(context)
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 12.dp(), 18.dp(), 8.dp())
        }
        scroll.addView(form)

        val infoTv = TextView(context).apply {
            text = "Saved locally in /root/.kaliterm_ai_env (chmod 600) and auto-loaded into every Kali Linux terminal."
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(0, 0, 0, 10.dp())
        }
        form.addView(infoTv)

        val inputs = LinkedHashMap<String, EditText>()
        for ((envVar, hintText) in AiAgentCatalog.API_KEY_FIELDS) {
            val label = TextView(context).apply {
                text = envVar
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
                setPadding(0, 6.dp(), 0, 2.dp())
            }
            val et = EditText(context).apply {
                hint = hintText
                setText(existing[envVar] ?: "")
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                typeface = Typeface.MONOSPACE
                textSize = 12.5f
                isSingleLine = true
            }
            inputs[envVar] = et
            form.addView(label)
            form.addView(et)
        }

        AlertDialog.Builder(context)
            .setTitle("AI Agent API Keys")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                val toSave = LinkedHashMap<String, String>()
                for ((k, et) in inputs) {
                    val v = et.text.toString().trim()
                    if (v.isNotEmpty()) toSave[k] = v
                }
                AiAgentCatalog.saveApiKeys(rootfsDir, toSave)
                onSaved(toSave.size)
                Toast.makeText(context, "Saved ${toSave.size} API key(s) to /root/.kaliterm_ai_env", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
