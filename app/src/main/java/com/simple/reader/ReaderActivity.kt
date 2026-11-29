package com.simple.reader

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout

class ReaderActivity : Activity() {
    private lateinit var pv: PageView
    private lateinit var prefs: SharedPreferences
    private lateinit var id: String
    private var size = 18f
    private var dark = false

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        id = intent.getStringExtra("id") ?: run { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        prefs = getSharedPreferences("r", 0)
        size = prefs.getFloat("size", 18f)
        dark = prefs.getBoolean("dark", false)
        val lines = try {
            Store.file(this, id).readLines()
        } catch (e: Exception) {
            emptyList()
        }

        pv = PageView(this, lines)
        pv.keepScreenOn = true
        pv.setStyle(size, dark)
        pv.setPosition(prefs.getInt("p_$id", 0), prefs.getInt("o_$id", 0))

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.HORIZONTAL
        panel.gravity = Gravity.CENTER
        panel.setBackgroundColor(Color.parseColor("#DD333333"))
        panel.visibility = View.GONE
        val minus = Button(this)
        minus.text = "A−"
        minus.setOnClickListener {
            size = (size - 1f).coerceAtLeast(12f)
            prefs.edit().putFloat("size", size).apply()
            pv.setStyle(size, dark)
        }
        val plus = Button(this)
        plus.text = "A+"
        plus.setOnClickListener {
            size = (size + 1f).coerceAtMost(36f)
            prefs.edit().putFloat("size", size).apply()
            pv.setStyle(size, dark)
        }
        val theme = Button(this)
        theme.text = "Тема"
        theme.setOnClickListener {
            dark = !dark
            prefs.edit().putBoolean("dark", dark).apply()
            pv.setStyle(size, dark)
        }
        panel.addView(minus)
        panel.addView(plus)
        panel.addView(theme)

        pv.onCenterTap = {
            panel.visibility = if (panel.visibility == View.GONE) View.VISIBLE else View.GONE
        }

        val root = FrameLayout(this)
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { pv.next(); return true }
        if (code == KeyEvent.KEYCODE_VOLUME_UP) { pv.prev(); return true }
        return super.onKeyDown(code, e)
    }

    override fun onPause() {
        super.onPause()
        if (::pv.isInitialized) {
            prefs.edit().putInt("p_$id", pv.savedPara()).putInt("o_$id", pv.savedOffset()).apply()
        }
    }
}
