package com.simple.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private var books = mutableListOf<Book>()
    private lateinit var adapter: BaseAdapter
    private lateinit var empty: TextView

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(pad, pad / 2, pad / 2, pad / 2)
        val title = TextView(this)
        title.text = "Книги"
        title.textSize = 22f
        title.setTextColor(Color.BLACK)
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val add = Button(this)
        add.text = "+ Добавить"
        add.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            startActivityForResult(i, 1)
        }
        bar.addView(add)
        root.addView(bar)

        empty = TextView(this)
        empty.text = "Нажмите «Добавить» и выберите файлы fb2 или fb2.zip"
        empty.setPadding(pad, pad, pad, pad)
        root.addView(empty)

        val lv = ListView(this)
        adapter = object : BaseAdapter() {
            override fun getCount() = books.size
            override fun getItem(i: Int) = books[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                val row = (v as? LinearLayout) ?: LinearLayout(this@MainActivity).also { r ->
                    r.orientation = LinearLayout.HORIZONTAL
                    r.gravity = Gravity.CENTER_VERTICAL
                    r.setPadding(pad, pad / 2, pad, pad / 2)
                    val img = ImageView(this@MainActivity)
                    img.scaleType = ImageView.ScaleType.CENTER_CROP
                    r.addView(img, LinearLayout.LayoutParams((52 * d).toInt(), (78 * d).toInt()))
                    val col = LinearLayout(this@MainActivity)
                    col.orientation = LinearLayout.VERTICAL
                    col.setPadding(pad, 0, 0, 0)
                    val t = TextView(this@MainActivity)
                    t.textSize = 17f
                    t.setTextColor(Color.BLACK)
                    t.typeface = Typeface.DEFAULT_BOLD
                    val a = TextView(this@MainActivity)
                    a.textSize = 14f
                    a.setTextColor(Color.GRAY)
                    col.addView(t)
                    col.addView(a)
                    r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                val b = books[i]
                val img = row.getChildAt(0) as ImageView
                val bmp = Covers.get(this@MainActivity, b.id)
                if (bmp != null) {
                    img.setImageBitmap(bmp)
                    img.setBackgroundColor(0)
                } else {
                    img.setImageDrawable(null)
                    img.setBackgroundColor(Color.parseColor("#DDDDDD"))
                }
                val col = row.getChildAt(1) as LinearLayout
                (col.getChildAt(0) as TextView).text = b.title
                (col.getChildAt(1) as TextView).text = b.author
                return row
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
                    getSharedPreferences("r", 0).edit().remove("p_" + b.id).remove("o_" + b.id).apply()
                    refresh()
                }
                .setNegativeButton("Отмена", null)
                .show()
            true
        }
        root.addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        books = Store.list(this)
        adapter.notifyDataSetChanged()
        empty.visibility = if (books.isEmpty()) View.VISIBLE else View.GONE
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
