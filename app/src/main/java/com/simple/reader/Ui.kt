package com.simple.reader

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

object Ui {
    class Pal(context: Context, val dark: Boolean) {
        val bg = color(context, if (dark) R.color.library_dark_bg else R.color.library_light_bg)
        val surface = color(context, if (dark) R.color.library_dark_surface else R.color.library_light_surface)
        val text = color(context, if (dark) R.color.library_dark_text else R.color.library_light_text)
        val sub = color(context, if (dark) R.color.library_dark_sub else R.color.library_light_sub)
        val chip = color(context, if (dark) R.color.library_dark_chip else R.color.library_light_chip)
        val accent = color(context, if (dark) R.color.library_dark_accent else R.color.library_light_accent)
    }

    @Suppress("DEPRECATION")
    fun color(context: Context, resource: Int) =
        if (Build.VERSION.SDK_INT >= 23) context.getColor(resource) else context.resources.getColor(resource)

    fun pal(c: Context) = Pal(c, c.getSharedPreferences("r", 0).getBoolean("dark", false))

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

    fun fmt(context: Context, ms: Long): String {
        val m = ms / 60000
        if (m <= 0 && ms > 0) return context.getString(R.string.minutes_less)
        val h = m / 60
        return if (h > 0) context.getString(R.string.hours_minutes, h, m % 60)
        else context.getString(R.string.minutes, m)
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
