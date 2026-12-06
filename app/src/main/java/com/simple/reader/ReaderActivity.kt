package com.simple.reader

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class ReaderActivity : Activity() {
    private lateinit var pv: PageView
    private lateinit var prefs: SharedPreferences
    private lateinit var id: String
    private lateinit var info: TextView
    private lateinit var panel: LinearLayout
    private var size = 18f
    private var dark = false
    private var warm = 0f
    private var animOn = true
    private var last = 0L
    private var lines: List<String> = emptyList()

    private fun applyBright(b: Float) {
        val lp = window.attributes
        lp.screenBrightness = b
        window.attributes = lp
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        if (last > 0) {
            val dt = minOf(now - last, 180000L)
            if (dt > 0) {
                prefs.edit()
                    .putLong("t_$id", prefs.getLong("t_$id", 0) + dt)
                    .putLong("t_all", prefs.getLong("t_all", 0) + dt)
                    .apply()
            }
        }
        last = now
    }

    private fun updateInfo() {
        val pi = pv.pageInfo()
        val pages = if (pi == null) "Считаю страницы…"
        else "Страница ${pi[0]} из ${pi[1]} · осталось ${pi[1] - pi[0]}"
        info.text = pages + "\nЭта книга: " + Ui.fmt(prefs.getLong("t_$id", 0)) +
            "  •  Всего: " + Ui.fmt(prefs.getLong("t_all", 0))
    }

    private fun sliderRow(label: String, seek: SeekBar, extra: View?, d: Float): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val lbl = TextView(this)
        lbl.text = label
        lbl.textSize = 14f
        lbl.setTextColor(Color.parseColor("#D0D0D5"))
        lbl.minWidth = (72 * d).toInt()
        lbl.setPadding((4 * d).toInt(), 0, (8 * d).toInt(), 0)
        seek.progressTintList = ColorStateList.valueOf(Color.parseColor("#4C82D6"))
        seek.thumbTintList = ColorStateList.valueOf(Color.parseColor("#4C82D6"))
        row.addView(lbl)
        row.addView(seek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (extra != null) row.addView(extra)
        return row
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        id = intent.getStringExtra("id") ?: run { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        prefs = getSharedPreferences("r", 0)
        prefs.edit().putLong("lo_$id", System.currentTimeMillis()).apply()
        size = prefs.getFloat("size", 18f)
        dark = prefs.getBoolean("dark", false)
        warm = prefs.getFloat("warm", 0f)
        animOn = prefs.getBoolean("anim", true)
        lines = try {
            Store.file(this, id).readLines()
        } catch (e: Exception) {
            emptyList()
        }

        val d = resources.displayMetrics.density
        val m = (4 * d).toInt()
        val chipBg = Color.parseColor("#3A3A3C")
        val acc = Color.parseColor("#4C82D6")

        pv = PageView(this, lines)
        pv.keepScreenOn = true
        pv.animEnabled = animOn
        pv.setStyle(size, dark, warm)
        pv.setPosition(prefs.getInt("p_$id", 0), prefs.getInt("o_$id", 0))
        pv.onTurn = {
            tick()
            if (panel.visibility == View.VISIBLE) updateInfo()
        }
        pv.onCounted = {
            if (panel.visibility == View.VISIBLE) updateInfo()
        }
        Ui.bars(this, pv.bgColor(), dark)
        applyBright(prefs.getFloat("bright", -1f))

        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
        val bgd = GradientDrawable()
        bgd.setColor(Color.parseColor("#F0202022"))
        val r = 18 * d
        bgd.cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
        panel.background = bgd
        panel.visibility = View.GONE

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        fun mk(text: String, bg: Int): TextView {
            val t = Ui.chip(this, text, bg, Color.WHITE)
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(m, 0, m, 0)
            row1.addView(t, lp)
            return t
        }
        val minus = mk("A−", chipBg)
        val plus = mk("A+", chipBg)
        val theme = mk("Тема", chipBg)
        val animChip = mk("Анимация", if (animOn) acc else chipBg)
        minus.setOnClickListener {
            size = (size - 1f).coerceAtLeast(12f)
            prefs.edit().putFloat("size", size).apply()
            pv.setStyle(size, dark, warm)
            updateInfo()
            pv.ensureCount()
        }
        plus.setOnClickListener {
            size = (size + 1f).coerceAtMost(36f)
            prefs.edit().putFloat("size", size).apply()
            pv.setStyle(size, dark, warm)
            updateInfo()
            pv.ensureCount()
        }
        theme.setOnClickListener {
            dark = !dark
            prefs.edit().putBoolean("dark", dark).apply()
            pv.setColors(dark, warm)
            Ui.bars(this, pv.bgColor(), dark)
        }
        animChip.setOnClickListener {
            animOn = !animOn
            prefs.edit().putBoolean("anim", animOn).apply()
            pv.animEnabled = animOn
            animChip.background = Ui.round(if (animOn) acc else chipBg, 20 * d)
        }
        panel.addView(row1)

        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.HORIZONTAL
        fun mk2(text: String): TextView {
            val t = Ui.chip(this, text, chipBg, Color.WHITE)
            t.textSize = 13f
            t.setPadding((6 * d).toInt(), (9 * d).toInt(), (6 * d).toInt(), (9 * d).toInt())
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(m, 0, m, 0)
            row2.addView(t, lp)
            return t
        }
        mk2("Содержание").setOnClickListener { openToc() }
        mk2("Закладки").setOnClickListener { openMarks() }
        mk2("+ Закладка").setOnClickListener { addMark() }
        val lpRow2 = LinearLayout.LayoutParams(-1, -2)
        lpRow2.topMargin = (8 * d).toInt()
        panel.addView(row2, lpRow2)

        val seek = SeekBar(this)
        seek.max = 99
        val b0 = prefs.getFloat("bright", -1f)
        seek.progress = if (b0 >= 0f) ((b0 * 100).toInt() - 1).coerceIn(0, 99) else 50
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    val b = (p + 1) / 100f
                    applyBright(b)
                    prefs.edit().putFloat("bright", b).apply()
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        val auto = Ui.chip(this, "Авто", chipBg, Color.WHITE)
        auto.setOnClickListener {
            applyBright(-1f)
            prefs.edit().putFloat("bright", -1f).apply()
        }
        val lp2 = LinearLayout.LayoutParams(-1, -2)
        lp2.topMargin = (10 * d).toInt()
        panel.addView(sliderRow("Яркость", seek, auto, d), lp2)

        val wseek = SeekBar(this)
        wseek.max = 100
        wseek.progress = (warm * 100).toInt()
        wseek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    warm = p / 100f
                    pv.setColors(dark, warm)
                    Ui.bars(this@ReaderActivity, pv.bgColor(), dark)
                    prefs.edit().putFloat("warm", warm).apply()
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        val lp4 = LinearLayout.LayoutParams(-1, -2)
        lp4.topMargin = (4 * d).toInt()
        panel.addView(sliderRow("Тепло", wseek, null, d), lp4)

        info = TextView(this)
        info.textSize = 13f
        info.setTextColor(Color.parseColor("#B0B0B5"))
        info.setLineSpacing(0f, 1.2f)
        info.setPadding(m, 0, m, 0)
        val lp3 = LinearLayout.LayoutParams(-1, -2)
        lp3.topMargin = (12 * d).toInt()
        panel.addView(info, lp3)

        pv.onCenterTap = {
            if (panel.visibility == View.GONE) {
                tick()
                updateInfo()
                pv.ensureCount()
                panel.visibility = View.VISIBLE
            } else {
                panel.visibility = View.GONE
            }
        }

        val root = FrameLayout(this)
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }

    private fun hidePanel() {
        panel.visibility = View.GONE
    }

    private fun openToc() {
        val heads = Toc.build(lines)
        NavUi.showToc(this, Ui.Pal(dark), heads, pv.currentPara()) { p ->
            pv.goTo(p, 0)
            hidePanel()
        }
    }

    private fun markMeta(m: Mark): String {
        val pg = pv.pageOf(m.p, m.o)
        val pi = pv.pageInfo()
        val pct = if (pg > 0 && pi != null && pi[1] > 1) ((pg - 1) * 100 / (pi[1] - 1)).coerceIn(0, 100)
        else m.p * 100 / maxOf(1, lines.size)
        return (if (pg > 0) "стр. $pg · " else "") + "$pct%"
    }

    private fun openMarks() {
        pv.ensureCount()
        val list = Marks.load(prefs, id)
        NavUi.showMarks(this, Ui.Pal(dark), list, { markMeta(it) }, { m ->
            pv.goTo(m.p, m.o)
            hidePanel()
        }, { Marks.save(prefs, id, it) })
    }

    private fun addMark() {
        val p = pv.savedPara()
        val o = pv.savedOffset()
        val list = Marks.load(prefs, id)
        if (list.any { it.p == p && it.o == o }) {
            Toast.makeText(this, "Закладка на этой странице уже есть", Toast.LENGTH_SHORT).show()
            return
        }
        NavUi.askNewMark(this) { name ->
            val snip = pv.snippetAt(p, o, 90)
            val cur = Marks.load(prefs, id)
            cur.add(Mark(p, o, name, snip))
            Marks.save(prefs, id, cur)
            Toast.makeText(this, "Закладка добавлена", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { pv.next(); return true }
        if (code == KeyEvent.KEYCODE_VOLUME_UP) { pv.prev(); return true }
        return super.onKeyDown(code, e)
    }

    override fun onResume() {
        super.onResume()
        last = SystemClock.elapsedRealtime()
    }

    override fun onPause() {
        super.onPause()
        if (::pv.isInitialized) {
            tick()
            last = 0
            prefs.edit()
                .putInt("p_$id", pv.savedPara())
                .putInt("o_$id", pv.savedOffset())
                .putInt("pct_$id", pv.percent())
                .apply()
        }
    }
}
