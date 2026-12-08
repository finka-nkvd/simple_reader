package com.simple.reader

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal class LibraryAdapter(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val pal: Ui.Pal
) : BaseAdapter() {
    private val d = context.resources.displayMetrics.density
    private val pad = (16 * d).toInt()
    private var books: List<Book> = emptyList()

    fun submit(value: List<Book>) {
        books = value
        notifyDataSetChanged()
    }

    override fun getCount() = books.size
    override fun getItem(i: Int) = books[i]
    override fun getItemId(i: Int) = i.toLong()
    override fun getView(i: Int, v: View?, p: ViewGroup?): View {
        val outer = (v as? LinearLayout) ?: LinearLayout(context).also { o ->
            o.orientation = LinearLayout.VERTICAL
            o.setPadding(pad, (5 * d).toInt(), pad, (5 * d).toInt())
            val card = LinearLayout(context)
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            card.setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            card.background = Ui.round(pal.surface, 16 * d)
            val img = ImageView(context)
            img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.background = Ui.round(pal.chip, 8 * d)
            img.outlineProvider = ViewOutlineProvider.BACKGROUND
            img.clipToOutline = true
            card.addView(img, LinearLayout.LayoutParams((52 * d).toInt(), (78 * d).toInt()))
            val tc = LinearLayout(context)
            tc.orientation = LinearLayout.VERTICAL
            tc.setPadding((14 * d).toInt(), 0, 0, 0)
            val t = TextView(context)
            t.textSize = 16f
            t.typeface = Typeface.DEFAULT_BOLD
            t.setTextColor(pal.text)
            t.maxLines = 2
            t.ellipsize = TextUtils.TruncateAt.END
            val a = TextView(context)
            a.textSize = 13f
            a.setTextColor(pal.sub)
            a.maxLines = 1
            a.ellipsize = TextUtils.TruncateAt.END
            val inf = TextView(context)
            inf.textSize = 12f
            inf.setTextColor(pal.accent)
            inf.setPadding(0, (4 * d).toInt(), 0, 0)
            tc.addView(t)
            tc.addView(a)
            tc.addView(inf)
            card.addView(tc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            o.addView(card, LinearLayout.LayoutParams(-1, -2))
        }
        val b = books[i]
        val card = outer.getChildAt(0) as LinearLayout
        val img = card.getChildAt(0) as ImageView
        img.setImageBitmap(Covers.get(context, b.id))
        val tc = card.getChildAt(1) as LinearLayout
        (tc.getChildAt(0) as TextView).text = b.title
        (tc.getChildAt(1) as TextView).text = b.author
        val pct = prefs.getInt("pct_" + b.id, -1)
        (tc.getChildAt(2) as TextView).text =
            if (pct < 0) context.getString(R.string.book_new)
            else context.getString(R.string.book_progress, pct, Ui.fmt(context, prefs.getLong("t_" + b.id, 0)))
        return outer
    }
}
