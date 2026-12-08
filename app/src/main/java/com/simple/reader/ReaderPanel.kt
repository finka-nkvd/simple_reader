package com.simple.reader

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

internal class ReaderPanel(
    context: Context,
    animated: Boolean,
    brightness: Float,
    warmth: Float?,
    resize: ((Float) -> Unit)?,
    toggleTheme: () -> Unit,
    toggleAnimation: (() -> Boolean)?,
    vertical: Boolean,
    toggleDirection: () -> Boolean,
    contentsLabel: Int,
    contents: () -> Unit,
    marks: () -> Unit,
    addMark: () -> Unit,
    setBrightness: (Float) -> Unit,
    setWarmth: (Float) -> Unit
) : LinearLayout(context) {
    private val d = resources.displayMetrics.density
    private val chipColor = Ui.color(context, R.color.panel_chip)
    private val accent = Ui.color(context, R.color.panel_accent)
    private val info = TextView(context)

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(14))
        val radius = 18 * d
        background = GradientDrawable().apply {
            setColor(Ui.color(context, R.color.panel_bg))
            cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, radius, radius, radius, radius)
        }
        visibility = View.GONE

        val display = LinearLayout(context)
        if (resize != null) {
            display.addChip(R.string.smaller_font).setOnClickListener { resize(-1f) }
            display.addChip(R.string.larger_font).setOnClickListener { resize(1f) }
        }
        display.addChip(R.string.theme_toggle).setOnClickListener { toggleTheme() }
        if (toggleAnimation != null) {
            val animation = display.addChip(R.string.reader_animation, if (animated) accent else chipColor)
            animation.setOnClickListener {
                animation.background = Ui.round(if (toggleAnimation()) accent else chipColor, 20 * d)
            }
        }
        addView(display)

        fun directionLabel(isVertical: Boolean) =
            if (isVertical) R.string.reader_turn_vertical else R.string.reader_turn_horizontal
        val direction = chip(directionLabel(vertical), chipColor)
        direction.setOnClickListener { direction.setText(directionLabel(toggleDirection())) }
        addRow(direction, 8)

        val navigation = LinearLayout(context)
        navigation.addChip(contentsLabel, small = true).setOnClickListener { contents() }
        navigation.addChip(R.string.marks, small = true).setOnClickListener { marks() }
        navigation.addChip(R.string.mark, small = true).setOnClickListener { addMark() }
        addRow(navigation, 8)

        val auto = chip(R.string.reader_auto, chipColor)
        auto.setOnClickListener { setBrightness(-1f) }
        val brightnessStep = if (brightness >= 0f) ((brightness * 100).toInt() - 1).coerceIn(0, 99) else 50
        addRow(slider(R.string.reader_brightness, 99, brightnessStep, auto) { setBrightness((it + 1) / 100f) }, 10)
        if (warmth != null) {
            addRow(slider(R.string.reader_warmth, 100, (warmth * 100).toInt()) { setWarmth(it / 100f) }, 4)
        }

        info.textSize = 13f
        info.setTextColor(Ui.color(context, R.color.panel_sub))
        info.setLineSpacing(0f, 1.2f)
        info.setPadding(dp(4), 0, dp(4), 0)
        addRow(info, 12)
    }

    fun setInfo(value: String) {
        info.text = value
    }

    private fun dp(value: Int) = (value * d).toInt()

    private fun chip(label: Int, background: Int): TextView =
        Ui.chip(context, context.getString(label), background, Ui.color(context, R.color.on_accent))

    private fun LinearLayout.addChip(label: Int, background: Int = chipColor, small: Boolean = false): TextView {
        val view = chip(label, background)
        if (small) {
            view.textSize = 13f
            view.setPadding(dp(6), dp(9), dp(6), dp(9))
        }
        val params = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        params.setMargins(dp(4), 0, dp(4), 0)
        addView(view, params)
        return view
    }

    private fun addRow(view: View, top: Int) {
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
    }

    private fun slider(label: Int, limit: Int, initial: Int, extra: View? = null, change: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(context)
        row.gravity = Gravity.CENTER_VERTICAL
        val text = TextView(context)
        text.setText(label)
        text.textSize = 14f
        text.setTextColor(Ui.color(context, R.color.panel_text))
        text.minWidth = dp(72)
        text.setPadding(dp(4), 0, dp(8), 0)
        val seek = SeekBar(context)
        seek.contentDescription = context.getString(label)
        seek.max = limit
        seek.progress = initial
        seek.progressTintList = ColorStateList.valueOf(accent)
        seek.thumbTintList = ColorStateList.valueOf(accent)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) change(progress)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        row.addView(text)
        row.addView(seek, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (extra != null) row.addView(extra)
        return row
    }
}
