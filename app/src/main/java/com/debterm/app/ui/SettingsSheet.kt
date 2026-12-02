package com.debterm.app.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.debterm.app.core.DebTermPreferences
import com.debterm.app.terminal.TerminalColors
import com.debterm.app.terminal.TerminalEmulator
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt

/**
 * Minimalist dark Appearance & Terminal Settings Sheet with Theme Swatches,
 * Zoom / Font Size control, Cursor style segmented picker, preferences, and creator info.
 */
object SettingsSheet {

    private const val COLOR_SHEET_BG = 0xFF11161D.toInt()
    private const val COLOR_CARD_BG = 0xFF161B22.toInt()
    private const val COLOR_ACTIVE_BG = 0xFF262E3A.toInt()
    private const val COLOR_BORDER = 0xFF28303D.toInt()
    private const val COLOR_BORDER_ACTIVE = 0xFF6E7681.toInt()
    private const val COLOR_DIVIDER = 0xFF21262D.toInt()
    private const val COLOR_TEXT_PRIMARY = 0xFFF0F6FC.toInt()
    private const val COLOR_TEXT_BODY = 0xFFC9D1D9.toInt()
    private const val COLOR_TEXT_MUTED = 0xFF8B949E.toInt()
    private const val COLOR_TEXT_SUBTLE = 0xFF6E7681.toInt()
    private const val COLOR_RIPPLE = 0x22FFFFFF

    fun show(
        context: Context,
        prefs: DebTermPreferences,
        onSettingsChanged: () -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()

        fun roundedBox(
            fillColor: Int,
            strokeColor: Int? = null,
            radiusDp: Float = 12f,
            strokeWidthDp: Int = 1
        ): GradientDrawable = GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = radiusDp * dp
            if (strokeColor != null) setStroke(strokeWidthDp.dp(), strokeColor)
        }

        fun interactiveBox(
            fillColor: Int,
            strokeColor: Int,
            radiusDp: Float = 12f
        ): RippleDrawable {
            val content = roundedBox(fillColor, strokeColor, radiusDp)
            val mask = roundedBox(Color.WHITE, null, radiusDp)
            return RippleDrawable(ColorStateList.valueOf(COLOR_RIPPLE), content, mask)
        }

        val sheetContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(COLOR_SHEET_BG)
                cornerRadii = floatArrayOf(20f * dp, 20f * dp, 20f * dp, 20f * dp, 0f, 0f, 0f, 0f)
            }
            setPadding(0, 10.dp(), 0, 0)
        }

        val dragPill = View(context).apply {
            background = roundedBox(0xFF333B48.toInt(), null, 99f)
        }
        sheetContainer.addView(
            dragPill,
            LinearLayout.LayoutParams(36.dp(), 4.dp()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = 14.dp()
            }
        )

        // Header
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20.dp(), 0, 20.dp(), 14.dp())
        }
        headerRow.addView(TextView(context).apply {
            text = "Configuración"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(TextView(context).apply {
            text = "KerneX-Debian v1.4.0"
            setTextColor(COLOR_TEXT_MUTED)
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            background = roundedBox(COLOR_CARD_BG, COLOR_BORDER, 99f)
            setPadding(10.dp(), 4.dp(), 10.dp(), 4.dp())
        })
        sheetContainer.addView(headerRow)

        sheetContainer.addView(View(context).apply {
            setBackgroundColor(COLOR_DIVIDER)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dp()))

        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 14.dp(), 20.dp(), 24.dp())
        }
        scroll.addView(root)

        fun sectionTitle(text: String, topMarginDp: Int = 0): TextView = TextView(context).apply {
            this.text = text
            setTextColor(COLOR_TEXT_MUTED)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(2.dp(), topMarginDp.dp(), 0, 8.dp())
        }

        // 1. Color Theme Picker
        root.addView(sectionTitle("Esquema de colores"))

        val themeScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val themeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        fun buildThemeCards() {
            themeRow.removeAllViews()
            val selectedId = prefs.themeId
            for (theme in TerminalColors.ALL_THEMES) {
                val isSelected = theme.id == selectedId
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                    background = GradientDrawable().apply {
                        setColor(theme.background)
                        cornerRadius = 11f * dp
                        setStroke(
                            if (isSelected) (1.5f * dp).toInt() else 1.dp(),
                            if (isSelected) COLOR_TEXT_BODY else COLOR_BORDER
                        )
                    }
                    setOnClickListener {
                        prefs.themeId = theme.id
                        buildThemeCards()
                        onSettingsChanged()
                    }
                }
                val nameTv = TextView(context).apply {
                    text = theme.name
                    setTextColor(theme.foreground)
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                }
                val swatchRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 7.dp(), 0, 0)
                }
                for (colorIdx in listOf(1, 2, 3, 4, 5, 6)) {
                    val dot = View(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(theme.ansi16[colorIdx])
                        }
                    }
                    swatchRow.addView(dot, LinearLayout.LayoutParams(10.dp(), 10.dp()).apply { marginEnd = 5.dp() })
                }
                card.addView(nameTv)
                card.addView(swatchRow)
                themeRow.addView(card, LinearLayout.LayoutParams(128.dp(), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 8.dp()
                })
            }
        }
        buildThemeCards()
        themeScroll.addView(themeRow)
        root.addView(themeScroll)

        // 2. Font Size & Zoom Card
        root.addView(sectionTitle("Tamaño de consola", topMarginDp = 16))
        val fontCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(COLOR_CARD_BG, COLOR_BORDER, 12f)
            setPadding(14.dp(), 12.dp(), 14.dp(), 10.dp())
        }
        val fontTopRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun formatZoom(sp: Float): String {
            val pct = ((sp / 12.0f) * 100f).roundToInt()
            return "$pct%  ·  ${"%.1f".format(sp)} sp"
        }
        val fontValueTv = TextView(context).apply {
            text = formatZoom(prefs.fontSizeSp)
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 13f
            typeface = Typeface.MONOSPACE
        }
        val seekFont = SeekBar(context).apply {
            max = 90 // 7.0sp..25.0sp in 0.2sp steps -> 9.6sp (80%) is exact at progress=13
            progress = ((prefs.fontSizeSp - 7f) * 5f).roundToInt().coerceIn(0, 90)
            thumbTintList = ColorStateList.valueOf(COLOR_TEXT_PRIMARY)
            progressTintList = ColorStateList.valueOf(COLOR_BORDER_ACTIVE)
            progressBackgroundTintList = ColorStateList.valueOf(COLOR_DIVIDER)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val sp = 7f + progress * 0.2f
                    prefs.fontSizeSp = sp
                    fontValueTv.text = formatZoom(sp)
                    onSettingsChanged()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val btnReset80 = TextView(context).apply {
            text = "80%"
            setTextColor(COLOR_TEXT_BODY)
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            background = interactiveBox(COLOR_ACTIVE_BG, COLOR_BORDER, 8f)
            setPadding(10.dp(), 4.dp(), 10.dp(), 4.dp())
            setOnClickListener {
                val target = DebTermPreferences.DEFAULT_FONT_SIZE_SP
                prefs.fontSizeSp = target
                seekFont.progress = ((target - 7f) * 5f).roundToInt().coerceIn(0, 90)
                fontValueTv.text = formatZoom(target)
                onSettingsChanged()
            }
        }
        fontTopRow.addView(fontValueTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fontTopRow.addView(btnReset80)
        fontCard.addView(fontTopRow)
        fontCard.addView(seekFont, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dp()
        })
        root.addView(fontCard)

        // 3. Cursor Style Segmented Control
        root.addView(sectionTitle("Cursor", topMarginDp = 16))
        val cursorSegment = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBox(COLOR_CARD_BG, COLOR_BORDER, 10f)
            setPadding(4.dp(), 4.dp(), 4.dp(), 4.dp())
        }
        fun buildCursorSegment() {
            cursorSegment.removeAllViews()
            val current = prefs.cursorStyle
            val items = listOf(
                TerminalEmulator.CursorStyle.BLOCK to "Bloque",
                TerminalEmulator.CursorStyle.UNDERLINE to "Línea baja",
                TerminalEmulator.CursorStyle.BAR to "Barra"
            )
            for ((style, label) in items) {
                val active = style == current
                val pill = TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = 12.5f
                    typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (active) COLOR_TEXT_PRIMARY else COLOR_TEXT_MUTED)
                    background = if (active) roundedBox(COLOR_ACTIVE_BG, COLOR_BORDER, 7f) else null
                    setPadding(0, 8.dp(), 0, 8.dp())
                    setOnClickListener {
                        prefs.cursorStyle = style
                        buildCursorSegment()
                        onSettingsChanged()
                    }
                }
                cursorSegment.addView(pill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        buildCursorSegment()
        root.addView(cursorSegment)

        // 4. Preferences Card
        root.addView(sectionTitle("Preferencias", topMarginDp = 16))
        val prefsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(COLOR_CARD_BG, COLOR_BORDER, 12f)
            setPadding(14.dp(), 2.dp(), 14.dp(), 2.dp())
        }
        val switchThumbColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(COLOR_TEXT_PRIMARY, COLOR_TEXT_MUTED)
        )
        val switchTrackColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(COLOR_BORDER_ACTIVE, COLOR_DIVIDER)
        )

        var switchCount = 0
        fun addSwitch(label: String, initial: Boolean, setter: (Boolean) -> Unit) {
            if (switchCount > 0) {
                prefsCard.addView(View(context).apply {
                    setBackgroundColor(COLOR_DIVIDER)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dp()))
            }
            switchCount++
            val sw = Switch(context).apply {
                text = label
                isChecked = initial
                setTextColor(COLOR_TEXT_BODY)
                textSize = 13.5f
                thumbTintList = switchThumbColors
                trackTintList = switchTrackColors
                setPadding(0, 12.dp(), 0, 12.dp())
                setOnCheckedChangeListener { _, checked ->
                    setter(checked)
                    onSettingsChanged()
                }
            }
            prefsCard.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        addSwitch("Cursor parpadeante", prefs.cursorBlink) { prefs.cursorBlink = it }
        addSwitch("Barra de teclas rápidas", prefs.showExtraKeys) { prefs.showExtraKeys = it }
        addSwitch("Vibración al pulsar teclas", prefs.hapticFeedback) { prefs.hapticFeedback = it }
        addSwitch("Mantener pantalla encendida", prefs.keepScreenOn) { prefs.keepScreenOn = it }
        root.addView(prefsCard)

        // 5. Creator Credit Row
        root.addView(sectionTitle("Acerca de", topMarginDp = 16))
        val aboutRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = interactiveBox(COLOR_CARD_BG, COLOR_BORDER, 12f)
            setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
            isClickable = true
            isFocusable = true
            setOnClickListener {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Kovax00")))
                } catch (e: Throwable) {
                    Toast.makeText(context, "https://github.com/Kovax00", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val aboutCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        aboutCol.addView(TextView(context).apply {
            text = "KerneX-Debian"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        aboutCol.addView(TextView(context).apply {
            text = "Kovax00 -> https://github.com/Kovax00"
            setTextColor(COLOR_TEXT_MUTED)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 2.dp(), 0, 0)
        })
        aboutRow.addView(aboutCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        aboutRow.addView(TextView(context).apply {
            text = "›"
            setTextColor(COLOR_TEXT_SUBTLE)
            textSize = 19f
        })
        root.addView(aboutRow)

        sheetContainer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(sheetContainer)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
    }
}
