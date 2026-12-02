package com.kaliterm.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kaliterm.app.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Integrated Localhost / Web Preview Sheet:
 * Instantly preview web servers, APIs, React/Vite apps, or VS Code (code-server)
 * launched inside Kali Linux or built by Gemini/Claude/Codex without leaving KerneX Debian!
 */
object WebPreviewSheet {

    private val QUICK_PORTS = listOf(
        "8080 (HTTP)" to "http://127.0.0.1:8080",
        "3000 (Node)" to "http://127.0.0.1:3000",
        "5173 (Vite)" to "http://127.0.0.1:5173",
        "8000 (Py)" to "http://127.0.0.1:8000",
        "8081 (VS Code)" to "http://127.0.0.1:8081"
    )

    @SuppressLint("SetJavaScriptEnabled")
    fun show(
        context: Context,
        initialUrl: String = "http://127.0.0.1:8080"
    ) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()
        val screenH = context.resources.displayMetrics.heightPixels

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10.dp(), 10.dp(), 10.dp(), 10.dp())
        }

        // URL Bar + Reload + External Browser
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val etUrl = EditText(context).apply {
            setText(initialUrl)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            background = ContextCompat.getDrawable(context, R.drawable.bg_card_surface)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(10.dp(), 7.dp(), 10.dp(), 7.dp())
        }

        val webView = WebView(context)

        fun navigateTo(raw: String) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return
            val finalUrl = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
            etUrl.setText(finalUrl)
            webView.loadUrl(finalUrl)
        }

        val btnGo = TextView(context).apply {
            text = "↻"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key_active)
            setOnClickListener { navigateTo(etUrl.text.toString()) }
        }
        val btnExt = TextView(context).apply {
            text = "↗"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.accent_cyan))
            background = ContextCompat.getDrawable(context, R.drawable.bg_extra_key)
            setOnClickListener {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(etUrl.text.toString())))
                } catch (_: Throwable) {}
            }
        }
        bar.addView(etUrl, LinearLayout.LayoutParams(0, 36.dp(), 1f).apply { marginEnd = 5.dp() })
        bar.addView(btnGo, LinearLayout.LayoutParams(36.dp(), 36.dp()).apply { marginEnd = 4.dp() })
        bar.addView(btnExt, LinearLayout.LayoutParams(36.dp(), 36.dp()))
        root.addView(bar)

        // Quick localhost port chips
        val chipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 6.dp(), 0, 6.dp())
        }
        val chipsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, url) in QUICK_PORTS) {
            val chip = TextView(context).apply {
                text = label
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                background = ContextCompat.getDrawable(context, R.drawable.bg_tab_inactive)
                setPadding(9.dp(), 4.dp(), 9.dp(), 4.dp())
                setOnClickListener { navigateTo(url) }
            }
            chipsRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = 5.dp()
            })
        }
        chipsScroll.addView(chipsRow)
        root.addView(chipsScroll)

        val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 3.dp()))

        webView.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_primary))
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    request?.url?.toString()?.let { etUrl.setText(it) }
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                }
            }
        }
        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                navigateTo(etUrl.text.toString())
                true
            } else false
        }

        val webHeight = (screenH * 0.68f).toInt().coerceAtLeast(360.dp())
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, webHeight))

        dialog.setContentView(root)
        dialog.setOnShowListener {
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.behavior.skipCollapsed = true
        }
        dialog.setOnDismissListener {
            try {
                webView.destroy()
            } catch (_: Throwable) {}
        }
        navigateTo(initialUrl)
        dialog.show()
    }
}
