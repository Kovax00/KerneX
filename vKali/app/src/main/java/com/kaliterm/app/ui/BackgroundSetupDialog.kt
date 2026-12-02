package com.kaliterm.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.kaliterm.app.core.BackgroundExecutionHelper
import com.kaliterm.app.core.DebTermPreferences
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Minimalist dark OEM background execution guide sheet.
 * Detects device manufacturer and provides clean configuration steps + direct links
 * to Android battery & manufacturer app-launch settings.
 */
object BackgroundSetupDialog {

    private const val COLOR_SHEET_BG = 0xFF11161D.toInt()
    private const val COLOR_CARD_BG = 0xFF161B22.toInt()
    private const val COLOR_ROW_BG = 0xFF1B212A.toInt()
    private const val COLOR_ACTIVE_BG = 0xFF262E3A.toInt()
    private const val COLOR_BORDER = 0xFF28303D.toInt()
    private const val COLOR_BORDER_ACTIVE = 0xFF485263.toInt()
    private const val COLOR_DIVIDER = 0xFF21262D.toInt()
    private const val COLOR_TEXT_PRIMARY = 0xFFF0F6FC.toInt()
    private const val COLOR_TEXT_BODY = 0xFFC9D1D9.toInt()
    private const val COLOR_TEXT_MUTED = 0xFF8B949E.toInt()
    private const val COLOR_TEXT_SUBTLE = 0xFF6E7681.toInt()
    private const val COLOR_STATUS_OK = 0xFF3FB950.toInt()
    private const val COLOR_STATUS_OK_BG = 0xFF132219.toInt()
    private const val COLOR_STATUS_OK_BORDER = 0xFF244530.toInt()
    private const val COLOR_STATUS_WARN = 0xFFD29922.toInt()
    private const val COLOR_STATUS_WARN_BG = 0xFF221C11.toInt()
    private const val COLOR_STATUS_WARN_BORDER = 0xFF4A3B1E.toInt()
    private const val COLOR_RIPPLE = 0x22FFFFFF

    fun shouldShowOnStartup(context: Context, prefs: DebTermPreferences): Boolean {
        if (prefs.backgroundGuideCompleted) return false
        val ignoring = BackgroundExecutionHelper.isIgnoringBatteryOptimizations(context)
        val guide = BackgroundExecutionHelper.getGuide()
        return !ignoring || guide.requiresManualOemSteps
    }

    fun show(
        context: Context,
        prefs: DebTermPreferences,
        onCompleted: (() -> Unit)? = null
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
            if (strokeColor != null) {
                setStroke(strokeWidthDp.dp(), strokeColor)
            }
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

        val detected = BackgroundExecutionHelper.detectOem()
        var selectedFamily = detected
        val ignoringBattery = BackgroundExecutionHelper.isIgnoringBatteryOptimizations(context)

        val sheetContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(COLOR_SHEET_BG)
                cornerRadii = floatArrayOf(20f * dp, 20f * dp, 20f * dp, 20f * dp, 0f, 0f, 0f, 0f)
            }
            setPadding(0, 10.dp(), 0, 0)
        }

        // Top drag indicator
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

        // Header Row
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20.dp(), 0, 20.dp(), 14.dp())
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        titleCol.addView(TextView(context).apply {
            text = "Ejecución en segundo plano"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        titleCol.addView(TextView(context).apply {
            text = "${Build.MANUFACTURER} ${Build.MODEL}"
            setTextColor(COLOR_TEXT_MUTED)
            textSize = 12f
            setPadding(0, 2.dp(), 0, 0)
        })
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val statusBadge = TextView(context).apply {
            text = if (ignoringBattery) "• Activa" else "• Restringida"
            setTextColor(if (ignoringBattery) COLOR_STATUS_OK else COLOR_STATUS_WARN)
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = roundedBox(
                if (ignoringBattery) COLOR_STATUS_OK_BG else COLOR_STATUS_WARN_BG,
                if (ignoringBattery) COLOR_STATUS_OK_BORDER else COLOR_STATUS_WARN_BORDER,
                99f
            )
            setPadding(10.dp(), 4.dp(), 10.dp(), 4.dp())
        }
        headerRow.addView(statusBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = 10.dp()
        })
        sheetContainer.addView(headerRow)

        // Hairline divider
        sheetContainer.addView(View(context).apply {
            setBackgroundColor(COLOR_DIVIDER)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dp()))

        // Scrollable Body
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 14.dp(), 20.dp(), 16.dp())
        }
        scroll.addView(body)

        // Manufacturer header
        val oemHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8.dp())
        }
        oemHeaderRow.addView(TextView(context).apply {
            text = "Fabricante"
            setTextColor(COLOR_TEXT_MUTED)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        oemHeaderRow.addView(TextView(context).apply {
            text = "  ·  ${detected.displayName}"
            setTextColor(COLOR_TEXT_SUBTLE)
            textSize = 12f
        })
        body.addView(oemHeaderRow)

        // Manufacturer selector chips
        val chipScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        chipScroll.addView(chipRow)
        body.addView(chipScroll)

        // Steps card
        val stepsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(COLOR_CARD_BG, COLOR_BORDER, 12f)
            setPadding(14.dp(), 13.dp(), 14.dp(), 12.dp())
        }
        val headlineTv = TextView(context).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(0, 0, 0, 8.dp())
        }
        val stepsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        stepsCard.addView(headlineTv)
        stepsCard.addView(stepsList)
        body.addView(stepsCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 12.dp()
        })

        // Subtle note
        val tipTv = TextView(context).apply {
            setTextColor(COLOR_TEXT_SUBTLE)
            textSize = 11.5f
            setLineSpacing(2f * dp, 1f)
            setPadding(2.dp(), 9.dp(), 2.dp(), 14.dp())
        }
        body.addView(tipTv)

        // Clean dark action row builder (no neon buttons)
        fun createActionRow(
            badge: String,
            title: String,
            subtitle: String,
            subtitleColor: Int = COLOR_TEXT_MUTED,
            onClick: () -> Unit
        ): Triple<LinearLayout, TextView, TextView> {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = interactiveBox(COLOR_ROW_BG, COLOR_BORDER, 12f)
                setPadding(12.dp(), 11.dp(), 14.dp(), 11.dp())
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            val badgeTv = TextView(context).apply {
                text = badge
                setTextColor(COLOR_TEXT_MUTED)
                textSize = 11f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                background = roundedBox(COLOR_ACTIVE_BG, COLOR_BORDER, 7f)
            }
            row.addView(badgeTv, LinearLayout.LayoutParams(28.dp(), 28.dp()).apply {
                marginEnd = 12.dp()
            })

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            val titleView = TextView(context).apply {
                text = title
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = 13.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            val subView = TextView(context).apply {
                text = subtitle
                setTextColor(subtitleColor)
                textSize = 11.5f
                setPadding(0, 1.dp(), 0, 0)
            }
            textCol.addView(titleView)
            textCol.addView(subView)
            row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val chevron = TextView(context).apply {
                text = "›"
                setTextColor(COLOR_TEXT_SUBTLE)
                textSize = 19f
                setPadding(8.dp(), 0, 0, 0)
            }
            row.addView(chevron)
            return Triple(row, titleView, subView)
        }

        val (batteryRow, _, _) = createActionRow(
            badge = "01",
            title = if (ignoringBattery) "Batería sin restricciones" else "Desactivar optimización de batería",
            subtitle = if (ignoringBattery) "Configurado correctamente" else "Permite mantener procesos activos al minimizar",
            subtitleColor = if (ignoringBattery) COLOR_STATUS_OK else COLOR_TEXT_MUTED
        ) {
            BackgroundExecutionHelper.requestIgnoreBatteryOptimizations(context)
        }

        var oemClickAction: () -> Unit = {}
        val (oemRow, oemTitleTv, oemSubTv) = createActionRow(
            badge = "02",
            title = "Abrir ajustes del fabricante",
            subtitle = "Configuración manual del sistema"
        ) {
            oemClickAction()
        }

        body.addView(batteryRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(oemRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dp()
        })

        // Footer buttons (understated monochrome, no neon / all-caps)
        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 16.dp(), 0, 6.dp())
        }

        val btnLater = TextView(context).apply {
            text = "Más tarde"
            gravity = Gravity.CENTER
            setTextColor(COLOR_TEXT_MUTED)
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = interactiveBox(COLOR_SHEET_BG, COLOR_BORDER, 10f)
            setOnClickListener { dialog.dismiss() }
        }
        val btnDone = TextView(context).apply {
            text = "Listo"
            gravity = Gravity.CENTER
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = interactiveBox(COLOR_ACTIVE_BG, COLOR_BORDER_ACTIVE, 10f)
            setOnClickListener {
                prefs.backgroundGuideCompleted = true
                onCompleted?.invoke()
                dialog.dismiss()
            }
        }
        footerRow.addView(btnLater, LinearLayout.LayoutParams(0, 44.dp(), 1f).apply { marginEnd = 8.dp() })
        footerRow.addView(btnDone, LinearLayout.LayoutParams(0, 44.dp(), 1f))
        body.addView(footerRow)

        sheetContainer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        fun renderGuide(family: BackgroundExecutionHelper.OemFamily) {
            selectedFamily = family
            val guide = BackgroundExecutionHelper.getGuide(family)
            headlineTv.text = guide.headline
            tipTv.text = guide.extraTip
            oemTitleTv.text = guide.primaryButtonLabel
            oemSubTv.text = "Ajustes de ${family.displayName}"
            oemClickAction = {
                BackgroundExecutionHelper.openOemBackgroundSettings(context, guide)
            }

            stepsList.removeAllViews()
            guide.steps.forEachIndexed { idx, rawStep ->
                val cleanStep = rawStep
                    .replace(Regex("^\\d+\\.\\s*"), "")
                    .replace(" ✅", "")
                    .replace("✅", "")
                    .trim()

                val stepRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    setPadding(0, if (idx == 0) 0 else 7.dp(), 0, 0)
                }
                val numTv = TextView(context).apply {
                    text = "${idx + 1}"
                    setTextColor(COLOR_TEXT_MUTED)
                    textSize = 10.5f
                    typeface = Typeface.MONOSPACE
                    gravity = Gravity.CENTER
                    background = roundedBox(COLOR_ROW_BG, COLOR_BORDER, 99f)
                }
                stepRow.addView(numTv, LinearLayout.LayoutParams(20.dp(), 20.dp()).apply {
                    topMargin = 1.dp()
                    marginEnd = 10.dp()
                })
                stepRow.addView(TextView(context).apply {
                    text = cleanStep
                    setTextColor(COLOR_TEXT_BODY)
                    textSize = 12.5f
                    setLineSpacing(2f * dp, 1f)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                stepsList.addView(stepRow)
            }

            chipRow.removeAllViews()
            for (fam in BackgroundExecutionHelper.OemFamily.values()) {
                val active = (fam == selectedFamily)
                val shortName = when (fam) {
                    BackgroundExecutionHelper.OemFamily.HUAWEI_HONOR -> "Huawei / Honor"
                    BackgroundExecutionHelper.OemFamily.XIAOMI -> "Xiaomi / POCO"
                    BackgroundExecutionHelper.OemFamily.SAMSUNG -> "Samsung"
                    BackgroundExecutionHelper.OemFamily.OPPO_REALME_ONEPLUS -> "OPPO / OnePlus"
                    BackgroundExecutionHelper.OemFamily.VIVO -> "Vivo / iQOO"
                    BackgroundExecutionHelper.OemFamily.TRANSSION -> "Tecno / Infinix"
                    BackgroundExecutionHelper.OemFamily.ASUS -> "ASUS"
                    BackgroundExecutionHelper.OemFamily.MOTOROLA -> "Motorola"
                    BackgroundExecutionHelper.OemFamily.GENERIC_ANDROID -> "Android / Pixel"
                }
                val chip = TextView(context).apply {
                    text = shortName
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (active) COLOR_TEXT_PRIMARY else COLOR_TEXT_MUTED)
                    background = roundedBox(
                        if (active) COLOR_ACTIVE_BG else COLOR_CARD_BG,
                        if (active) COLOR_BORDER_ACTIVE else COLOR_BORDER,
                        99f
                    )
                    setPadding(12.dp(), 6.dp(), 12.dp(), 6.dp())
                    setOnClickListener { renderGuide(fam) }
                }
                chipRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 6.dp()
                })
            }
        }

        renderGuide(detected)

        dialog.setContentView(sheetContainer)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
    }
}
