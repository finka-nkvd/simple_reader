package com.simple.reader

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private var books: List<Book> = emptyList()
    private lateinit var adapter: LibraryAdapter
    private lateinit var empty: TextView
    private lateinit var total: TextView
    private lateinit var pal: Ui.Pal
    private lateinit var prefs: SharedPreferences
    private lateinit var sortLabel: TextView
    private var resumeLastBook = false
    private val sortNames by lazy { resources.getStringArray(R.array.library_sort_options) }
    private val bookPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::importBooks)
    private val backupSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let { uri -> manageBackup(uri, restore = false) }
    }
    private val backupPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { uri -> manageBackup(uri, restore = true) }
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        resumeLastBook = s == null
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
        title.setText(R.string.library_title)
        title.textSize = 26f
        title.typeface = Typeface.DEFAULT_BOLD
        title.setTextColor(pal.text)
        total = TextView(this)
        total.textSize = 13f
        total.setTextColor(pal.sub)
        col.addView(title)
        col.addView(total)
        sortLabel = TextView(this)
        sortLabel.textSize = 13f
        sortLabel.setTextColor(pal.accent)
        sortLabel.setPadding(0, (6 * d).toInt(), (12 * d).toInt(), (2 * d).toInt())
        sortLabel.setOnClickListener {
            val cur = prefs.getInt("sort", 2).coerceIn(0, sortNames.size - 1)
            AlertDialog.Builder(this)
                .setTitle(R.string.library_sort)
                .setSingleChoiceItems(sortNames, cur) { dlg, which ->
                    prefs.edit().putInt("sort", which).apply()
                    dlg.dismiss()
                    refresh()
                }
                .show()
        }
        head.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val theme = Ui.chip(this, getString(R.string.theme_toggle), pal.chip, pal.text)
        theme.setOnClickListener {
            prefs.edit().putBoolean("dark", !pal.dark).apply()
            recreate()
        }
        val add = Ui.chip(this, getString(R.string.library_add), pal.accent, Ui.color(this, R.color.on_accent))
        add.setOnClickListener {
            bookPicker.launch(arrayOf("*/*"))
        }
        head.addView(theme)
        val lpAdd = LinearLayout.LayoutParams(-2, -2)
        lpAdd.leftMargin = (8 * d).toInt()
        head.addView(add, lpAdd)
        root.addView(head)
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(pad, 0, pad, (4 * d).toInt())
        bar.addView(sortLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val bk = TextView(this)
        bk.setText(R.string.backup_shortcut)
        bk.textSize = 13f
        bk.setTextColor(pal.accent)
        bk.setPadding((12 * d).toInt(), (6 * d).toInt(), 0, (2 * d).toInt())
        bk.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.backup_title)
                .setItems(R.array.backup_options) { _, which ->
                    if (which == 0) {
                        val date = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
                        backupSaver.launch("simple_reader_$date.zip")
                    } else {
                        backupPicker.launch(arrayOf("*/*"))
                    }
                }
                .show()
        }
        bar.addView(bk)
        root.addView(bar)

        empty = TextView(this)
        empty.setText(R.string.library_empty)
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
        adapter = LibraryAdapter(this, prefs, pal)
        lv.adapter = adapter
        lv.setOnItemClickListener { _, _, i, _ -> openBook(books[i]) }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            val b = books[i]
            AlertDialog.Builder(this)
                .setMessage(getString(R.string.library_delete_question, b.title))
                .setPositiveButton(R.string.delete) { _, _ ->
                    Store.delete(this, b.id)
                    prefs.edit().remove("p_" + b.id).remove("o_" + b.id)
                        .remove("pct_" + b.id).remove("t_" + b.id)
                        .remove("lo_" + b.id).remove("bm_" + b.id).apply()
                    refresh()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
        root.addView(lv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (resumeLastBook) {
            resumeLastBook = false
            books.asSequence()
                .map { it to prefs.getLong("lo_${it.id}", 0L) }
                .filter { (book, opened) ->
                    opened > 0 && Store.file(this, book.id, book.format).isFile
                }
                .maxByOrNull { it.second }
                ?.let { openBook(it.first) }
        }
    }

    private fun openBook(book: Book) {
        startActivity(Intent(this, ReaderActivity::class.java)
            .putExtra("id", book.id)
            .putExtra("format", book.format.extension))
    }

    private fun refresh() {
        books = LibrarySort.sorted(Store.list(this), prefs)
        sortLabel.text = getString(R.string.library_sort_label, sortNames[prefs.getInt("sort", 2).coerceIn(0, sortNames.size - 1)])
        adapter.submit(books)
        empty.visibility = if (books.isEmpty()) View.VISIBLE else View.GONE
        total.text = getString(R.string.library_total, Ui.fmt(this, prefs.getLong("t_all", 0)))
    }

    private fun manageBackup(uri: Uri, restore: Boolean) {
        Toast.makeText(this, if (restore) R.string.backup_restoring else R.string.backup_saving, Toast.LENGTH_SHORT).show()
        val context = applicationContext
        operations.execute {
            val result = runCatching {
                if (restore) context.getString(R.string.backup_restored, Backup.restore(context, uri))
                else {
                    Backup.export(context, uri)
                    context.getString(R.string.backup_saved)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (restore && result.isSuccess) refresh()
                val message = result.getOrElse {
                    val detail = if (it is ImportLimitException) getString(R.string.import_limit)
                    else it.localizedMessage ?: it.javaClass.simpleName
                    getString(R.string.operation_error, detail)
                }
                AlertDialog.Builder(this).setMessage(message).setPositiveButton(android.R.string.ok) { _, _ ->
                    if (restore && result.isSuccess && pal.dark != Ui.pal(this).dark) recreate()
                }.show()
            }
        }
    }

    private fun importBooks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        Toast.makeText(this, R.string.import_running, Toast.LENGTH_SHORT).show()
        val context = applicationContext
        operations.execute {
            var ok = 0
            var error: String? = null
            for (uri in uris) {
                val result = Store.import(context, uri)
                if (result == null) ok++ else error = result
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                refresh()
                val message = getString(R.string.import_result, ok, uris.size)
                if (error == null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                else AlertDialog.Builder(this)
                    .setMessage(getString(R.string.import_result_with_error, message, error))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private companion object {
        val operations = Executors.newSingleThreadExecutor()
    }
}
