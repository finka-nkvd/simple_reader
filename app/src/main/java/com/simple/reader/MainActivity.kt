package com.simple.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private var books = mutableListOf<Book>()
    private lateinit var adapter: BaseAdapter
    private lateinit var empty: TextView
    private lateinit var total: TextView
    private lateinit var pal: Ui.Pal
    private lateinit var prefs: SharedPreferences

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        prefs = getSharedPreferences("r", 0)
        pal = Ui.pal(this)
        Ui.bars(this, pal.bg, pal.dark)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(pal.bg)

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(pad, (16 * d).toInt(), pad, (10 * d).toInt())
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val title = TextView(this)
        title.text = "Библиотека"
        title.textSize = 26f
        title.typeface = Typeface.DEFAULT_BOLD
        title.setTextColor(pal.text)
        total = TextView(this)
        total.textSize = 13f
        total.setTextColor(pal.sub)
        col.addView(title)
        col.addView(total)
        head.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val theme = Ui.chip(this, "Тема", pal.chip, pal.text)
        theme.setOnClickListener {
            prefs.edit().putBoolean("dark", !pal.dark).apply()
            recreate()
        }
        val add = Ui.chip(this, "+ Книга", pal.accent, Color.WHITE)
        add.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            startActivityForResult(i, 1)
        }
        head.addView(theme)
        val lpAdd = LinearLayout.LayoutParams(-2, -2)
        lpAdd.leftMargin = (8 * d).toInt()
        head.addView(add, lpAdd)
        root.addView(head)

        empty = TextView(this)
        empty.text = "Нажмите «+ Книга» и выберите файлы: fb2, epub, txt, docx, html"
        empty.setTextColor(pal.sub)
        empty.setPadding(pad, pad, pad, pad)
        root.addView(empty)

        val lv = ListView(this)
        lv.divider = null
        lv.dividerHeight = 0
        lv.setCacheColorHint(0)
        lv.setSelector(android.R.color.transparent)
        lv.clipToPadding = false
        lv.setPadding(0, 0, 0, pad)
        adapter = object : BaseAdapter() {
            override fun getCount() = books.size
            override fun getItem(i: Int) = books[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                val outer = (v as? LinearLayout) ?: LinearLayout(this@MainActivity).also { o ->
                    o.orientation = LinearLayout.VERTICAL
                    o.setPadding(pad, (5 * d).toInt(), pad, (5 * d).toInt())
                    val card = LinearLayout(this@MainActivity)
                    card.orientation = LinearLayout.HORIZONTAL
                    card.gravity = Gravity.CENTER_VERTICAL
                    card.setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
                    card.background = Ui.round(pal.surface, 16 * d)
                    val img = ImageView(this@MainActivity)
                    img.scaleType = ImageView.ScaleType.CENTER_CROP
                    img.background = Ui.round(pal.chip, 8 * d)
                    img.outlineProvider = ViewOutlineProvider.BACKGROUND
                    img.clipToOutline = true
                    card.addView(img, LinearLayout.LayoutParams((52 * d).toInt(), (78 * d).toInt()))
                    val tc = LinearLayout(this@MainActivity)
                    tc.orientation = LinearLayout.VERTICAL
                    tc.setPadding((14 * d).toInt(), 0, 0, 0)
                    val t = TextView(this@MainActivity)
                    t.textSize = 16f
                    t.typeface = Typeface.DEFAULT_BOLD
                    t.setTextColor(pal.text)
                    t.maxLines = 2
                    t.ellipsize = TextUtils.TruncateAt.END
                    val a = TextView(this@MainActivity)
                    a.textSize = 13f
                    a.setTextColor(pal.sub)
                    a.maxLines = 1
                    a.ellipsize = TextUtils.TruncateAt.END
                    val inf = TextView(this@MainActivity)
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
                img.setImageBitmap(Covers.get(this@MainActivity, b.id))
                val tc = card.getChildAt(1) as LinearLayout
                (tc.getChildAt(0) as TextView).text = b.title
                (tc.getChildAt(1) as TextView).text = b.author
                val pct = prefs.getInt("pct_" + b.id, -1)
                (tc.getChildAt(2) as TextView).text =
                    if (pct < 0) "Новая" else "$pct% · " + Ui.fmt(prefs.getLong("t_" + b.id, 0))
                return outer
            }
        }
        lv.adapter = adapter
        lv.setOnItemClickListener { _, _, i, _ ->
            val it = Intent(this, ReaderActivity::class.java)
            it.putExtra("id", books[i].id)
            startActivity(it)
        }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            val b = books[i]
            AlertDialog.Builder(this)
                .setMessage("Удалить «" + b.title + "»?")
                .setPositiveButton("Удалить") { _, _ ->
                    Store.delete(this, b.id)
                    prefs.edit().remove("p_" + b.id).remove("o_" + b.id)
                        .remove("pct_" + b.id).remove("t_" + b.id).apply()
                    refresh()
                }
                .setNegativeButton("Отмена", null)
                .show()
            true
        }
        root.addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        books = Store.list(this)
        adapter.notifyDataSetChanged()
        empty.visibility = if (books.isEmpty()) View.VISIBLE else View.GONE
        total.text = "Всего прочитано: " + Ui.fmt(prefs.getLong("t_all", 0))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != 1 || res != RESULT_OK || data == null) return
        val uris = mutableListOf<android.net.Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } else data.data?.let { uris.add(it) }
        Toast.makeText(this, "Добавляю…", Toast.LENGTH_SHORT).show()
        Thread {
            var ok = 0
            var err = ""
            for (u in uris) {
                val r = Store.import(this, u)
                if (r == null) ok++ else err = r
            }
            runOnUiThread {
                refresh()
                if (err.isEmpty()) {
                    Toast.makeText(this, "Добавлено: $ok из ${uris.size}", Toast.LENGTH_LONG).show()
                } else {
                    AlertDialog.Builder(this)
                        .setMessage("Добавлено: $ok из ${uris.size}\nОшибка: $err")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }
}
