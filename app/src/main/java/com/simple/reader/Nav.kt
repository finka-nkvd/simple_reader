package com.simple.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Закладка: абзац p, смещение символа o, имя (может быть пустым), фрагмент текста. */
class Mark(val p: Int, val o: Int, val name: String, val snip: String)

/** Пункт содержания: номер абзаца, уровень 1..3, текст. */
class Head(val p: Int, val level: Int, val title: String)

object Marks {
    private fun key(id: String) = "bm_$id"

    fun load(prefs: SharedPreferences, id: String): MutableList<Mark> {
        val out = mutableListOf<Mark>()
        try {
            val a = JSONArray(prefs.getString(key(id), "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Mark(o.getInt("p"), o.getInt("o"), o.optString("n", ""), o.optString("s", "")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun save(prefs: SharedPreferences, id: String, list: List<Mark>) {
        val a = JSONArray()
        for (m in list.sortedWith(compareBy({ it.p }, { it.o }))) {
            a.put(JSONObject().put("p", m.p).put("o", m.o).put("n", m.name).put("s", m.snip))
        }
        prefs.edit().putString(key(id), a.toString()).apply()
    }

    fun clear(prefs: SharedPreferences, id: String) {
        prefs.edit().remove(key(id)).apply()
    }
}

object Toc {
    /** Содержание строится из строк с префиксом '#' (число '#' = уровень). Подряд идущие заголовки одного уровня склеиваются. */
    internal fun build(lines: BookText): List<Head> {
        val out = ArrayList<Head>()
        var i = 0
        val n = lines.size
        while (i < n && out.size < 10000 && !Thread.currentThread().isInterrupted) {
            val s = lines[i]
            if (lines.isContinuation(i) || !s.startsWith("#")) {
                i++
                continue
            }
            val lv = level(s)
            val sb = StringBuilder(s.substring(lv).trim().take(512))
            var j = i + 1
            while (j < n) {
                val s2 = lines[j]
                if (lines.isContinuation(j) || !s2.startsWith("#") || level(s2) != lv) break
                val t = s2.substring(lv).trim()
                if (t.isNotEmpty() && sb.length < 512) {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(t.take(512 - sb.length))
                }
                j++
            }
            if (sb.isNotEmpty()) out.add(Head(i, lv.coerceAtMost(3), sb.toString()))
            i = j
        }
        return out
    }

    private fun level(s: String): Int {
        var k = 0
        while (k < s.length && s[k] == '#') k++
        return k
    }
}

object NavUi {
    private fun dlg(a: Activity, pal: Ui.Pal, v: View): AlertDialog {
        val d = a.resources.displayMetrics.density
        val dialog = AlertDialog.Builder(a).setView(v).create()
        dialog.window?.setBackgroundDrawable(Ui.round(pal.surface, 16 * d))
        return dialog
    }

    private fun titleView(a: Activity, pal: Ui.Pal, text: String): TextView {
        val d = a.resources.displayMetrics.density
        val t = TextView(a)
        t.text = text
        t.textSize = 18f
        t.typeface = Typeface.DEFAULT_BOLD
        t.setTextColor(pal.text)
        t.setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
        return t
    }

    private fun msgView(a: Activity, pal: Ui.Pal, text: String): TextView {
        val d = a.resources.displayMetrics.density
        val t = TextView(a)
        t.text = text
        t.textSize = 14f
        t.setTextColor(pal.sub)
        t.setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
        return t
    }

    private fun listHeight(a: Activity) = (a.resources.displayMetrics.heightPixels * 0.6f).toInt()

    /** Содержание. curPara — абзац начала текущей страницы (для выделения текущей главы). */
    fun showToc(a: Activity, pal: Ui.Pal, heads: List<Head>, curPara: Int, onPick: (Int) -> Unit) {
        val d = a.resources.displayMetrics.density
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.addView(titleView(a, pal, a.getString(R.string.contents)))
        val dialog = dlg(a, pal, box)
        if (heads.isEmpty()) {
            box.addView(msgView(a, pal, a.getString(R.string.contents_empty)))
        } else {
            var cur = -1
            for (i in heads.indices) {
                if (heads[i].p <= curPara) cur = i else break
            }
            val lv = ListView(a)
            lv.divider = null
            lv.dividerHeight = 0
            lv.setSelector(android.R.color.transparent)
            lv.adapter = object : BaseAdapter() {
                override fun getCount() = heads.size
                override fun getItem(i: Int) = heads[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                    val t = (v as? TextView) ?: TextView(a).also {
                        it.maxLines = 2
                        it.ellipsize = TextUtils.TruncateAt.END
                    }
                    val h = heads[i]
                    t.text = h.title
                    t.textSize = if (h.level == 1) 15f else 14f
                    val isCur = i == cur
                    t.typeface = if (isCur || h.level == 1) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    t.setTextColor(if (isCur) pal.accent else if (h.level == 1) pal.text else pal.sub)
                    t.background = if (isCur) Ui.round(pal.chip, 10 * d) else null
                    t.setPadding(((14 + 16 * (h.level - 1)) * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
                    return t
                }
            }
            lv.setOnItemClickListener { _, _, i, _ ->
                dialog.dismiss()
                onPick(heads[i].p)
            }
            if (cur > 1) lv.setSelection(cur - 2)
            box.addView(lv, LinearLayout.LayoutParams(-1, listHeight(a)))
        }
        dialog.show()
    }

    private fun ask(a: Activity, title: String, initial: String, ok: String, onOk: (String) -> Unit) {
        val d = a.resources.displayMetrics.density
        val et = EditText(a)
        et.setText(initial)
        et.setSelection(et.text.length)
        et.setHint(R.string.mark_hint)
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        et.setSingleLine(true)
        et.filters = arrayOf(InputFilter.LengthFilter(60))
        val box = LinearLayout(a)
        box.setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
        box.addView(et, LinearLayout.LayoutParams(-1, -2))
        val dialog = AlertDialog.Builder(a)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(ok) { _, _ -> onOk(et.text.toString().trim()) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    /** Диалог создания закладки: имя необязательно. */
    fun askNewMark(a: Activity, onOk: (String) -> Unit) = ask(a, a.getString(R.string.mark_new), "", a.getString(R.string.mark_add), onOk)

    /** Список закладок. list изменяется на месте; onChange вызывается после переименования/удаления. */
    fun showMarks(
        a: Activity, pal: Ui.Pal, list: MutableList<Mark>, meta: (Mark) -> String,
        onPick: (Mark) -> Unit, onChange: (List<Mark>) -> Unit
    ) {
        val d = a.resources.displayMetrics.density
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.addView(titleView(a, pal, a.getString(R.string.marks)))
        val dialog = dlg(a, pal, box)
        val emptyMsg = msgView(a, pal, a.getString(R.string.mark_empty))
        val maxH = listHeight(a)
        val lv = object : ListView(a) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
            }
        }
        lv.divider = null
        lv.dividerHeight = 0
        lv.setSelector(android.R.color.transparent)
        lateinit var ad: BaseAdapter
        fun sync() {
            emptyMsg.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            lv.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
            ad.notifyDataSetChanged()
        }
        fun menu(i: Int) {
            val m = list[i]
            AlertDialog.Builder(a)
                .setItems(R.array.mark_options) { _, which ->
                    if (which == 0) {
                        ask(a, a.getString(R.string.mark_name), m.name, a.getString(android.R.string.ok)) { nm ->
                            val k = list.indexOf(m)
                            if (k >= 0) {
                                list[k] = Mark(m.p, m.o, nm, m.snip)
                                onChange(list)
                                sync()
                            }
                        }
                    } else {
                        list.remove(m)
                        onChange(list)
                        sync()
                        Toast.makeText(a, R.string.mark_deleted, Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }
        ad = object : BaseAdapter() {
            override fun getCount() = list.size
            override fun getItem(i: Int) = list[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                val row = (v as? LinearLayout) ?: LinearLayout(a).also { r ->
                    r.orientation = LinearLayout.HORIZONTAL
                    r.gravity = Gravity.CENTER_VERTICAL
                    r.setPadding((14 * d).toInt(), (6 * d).toInt(), 0, (6 * d).toInt())
                    val col = LinearLayout(a)
                    col.orientation = LinearLayout.VERTICAL
                    val t = TextView(a)
                    t.textSize = 15f
                    t.typeface = Typeface.DEFAULT_BOLD
                    t.setTextColor(pal.text)
                    t.maxLines = 1
                    t.ellipsize = TextUtils.TruncateAt.END
                    val mt = TextView(a)
                    mt.textSize = 12f
                    mt.setTextColor(pal.accent)
                    val sn = TextView(a)
                    sn.textSize = 13f
                    sn.setTextColor(pal.sub)
                    sn.maxLines = 2
                    sn.ellipsize = TextUtils.TruncateAt.END
                    col.addView(t)
                    col.addView(mt)
                    col.addView(sn)
                    r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                    val more = TextView(a)
                    more.setText(R.string.more)
                    more.textSize = 22f
                    more.gravity = Gravity.CENTER
                    more.setTextColor(pal.sub)
                    more.setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
                    r.addView(more)
                }
                val m = list[i]
                val col = row.getChildAt(0) as LinearLayout
                val t = col.getChildAt(0) as TextView
                if (m.name.isBlank()) {
                    t.setText(R.string.mark_label)
                    t.setTextColor(pal.sub)
                } else {
                    t.text = m.name
                    t.setTextColor(pal.text)
                }
                (col.getChildAt(1) as TextView).text = meta(m)
                val sn = col.getChildAt(2) as TextView
                sn.text = m.snip
                sn.visibility = if (m.snip.isBlank()) View.GONE else View.VISIBLE
                val more = row.getChildAt(1)
                val pos = i
                more.setOnClickListener { menu(pos) }
                return row
            }
        }
        lv.adapter = ad
        lv.setOnItemClickListener { _, _, i, _ ->
            dialog.dismiss()
            onPick(list[i])
        }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            menu(i)
            true
        }
        box.addView(emptyMsg)
        box.addView(lv, LinearLayout.LayoutParams(-1, -2))
        val hint = TextView(a)
        hint.setText(R.string.mark_menu)
        hint.textSize = 11f
        hint.setTextColor(pal.sub)
        hint.setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        box.addView(hint)
        sync()
        dialog.show()
    }
}
