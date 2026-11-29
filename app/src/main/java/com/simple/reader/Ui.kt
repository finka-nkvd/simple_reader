package com.simple.reader

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

object Ui {
    class Pal(val dark: Boolean) {
        val bg = Color.parseColor(if (dark) "#0F0F10" else "#F4F1EA")
        val surface = Color.parseColor(if (dark) "#1C1C1E" else "#FFFFFF")
        val text = Color.parseColor(if (dark) "#E6E6E6" else "#1E1E1E")
        val sub = Color.parseColor(if (dark) "#8E8E93" else "#7A7A7A")
        val chip = Color.parseColor(if (dark) "#2C2C2E" else "#E6E2D8")
        val accent = Color.parseColor(if (dark) "#5C8FDC" else "#3B6FB6")
    }

    fun pal(c: Context) = Pal(c.getSharedPreferences("r", 0).getBoolean("dark", false))

    fun round(color: Int, r: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = r
        return g
    }

    fun chip(c: Context, text: String, bg: Int, fg: Int): TextView {
        val d = c.resources.displayMetrics.density
        val t = TextView(c)
        t.text = text
        t.textSize = 15f
        t.setTextColor(fg)
        t.gravity = Gravity.CENTER
        t.typeface = Typeface.DEFAULT_BOLD
        t.setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
        t.background = round(bg, 20 * d)
        return t
    }

    fun fmt(ms: Long): String {
        val m = ms / 60000
        if (m <= 0) return if (ms > 0) "меньше минуты" else "0 мин"
        val h = m / 60
        return if (h > 0) "$h ч ${m % 60} мин" else "$m мин"
    }

    fun bars(a: Activity, color: Int, dark: Boolean) {
        val w = a.window
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        w.statusBarColor = color
        w.navigationBarColor = color
        if (Build.VERSION.SDK_INT >= 26) {
            var f = w.decorView.systemUiVisibility
            val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            f = if (dark) f and light.inv() else f or light
            w.decorView.systemUiVisibility = f
        }
    }
}
