package com.simple.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

class ReaderActivity : Activity() {
    private lateinit var pv: PageView
    private lateinit var pageView: PagedView
    private var media: MediaPageView? = null
    private lateinit var prefs: SharedPreferences
    private lateinit var id: String
    private lateinit var panel: ReaderPanel
    private var size = 18f
    private var dark = false
    private var warm = 0f
    private var animOn = true
    private lateinit var lines: BookText
    private lateinit var session: ReadingSession
    private var resumed = false
    private var loader: Thread? = null
    private var contentsLoader: Thread? = null
    private var contents: List<Head>? = null
    private val handler = Handler(Looper.getMainLooper())
    private val checkpoint = object : Runnable {
        override fun run() {
            saveProgress()
            if (panel.visibility == View.VISIBLE) updateInfo()
            handler.postDelayed(this, 5000)
        }
    }

    private fun applyBright(b: Float) {
        val lp = window.attributes
        lp.screenBrightness = b
        window.attributes = lp
    }

    private fun saveProgress() {
        val document = media
        if (document == null) session.save(lines.toSaved(pv.savedPara(), pv.savedOffset()), pv.percent())
        else session.save(ReadingPosition(document.index, 0), mediaPercent(document.index, document.count))
    }

    private fun mediaPercent(index: Int, count: Int) =
        if (count == 1) 100 else (100L * index / (count - 1)).toInt()

    private fun startSession() {
        session.resume()
        handler.postDelayed(checkpoint, 5000)
    }

    private fun updateInfo() {
        val pi = media?.let { intArrayOf(it.index + 1, it.count) } ?: pv.pageInfo()
        val pages = if (pi == null) getString(R.string.reader_counting)
        else getString(R.string.reader_pages, pi[0], pi[1], pi[1] - pi[0])
        panel.setInfo(getString(R.string.reader_stats, pages, Ui.fmt(this, session.timeForBook),
            Ui.fmt(this, session.timeForAll)))
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        id = intent.getStringExtra("id") ?: run { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        prefs = getSharedPreferences("r", 0)
        size = prefs.getFloat("size", 18f)
        dark = prefs.getBoolean("dark", false)
        warm = prefs.getFloat("warm", 0f)
        animOn = prefs.getBoolean("anim", true)
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            setText(R.string.opening_book)
        })
        val format = BookFormat.fromExtension(intent.getStringExtra("format").orEmpty())
        val book = Store.file(this, id, format)
        loader = Thread {
            if (format != BookFormat.TEXT) {
                val document = try {
                    MediaPages.open(book, format)
                } catch (_: Exception) {
                    null
                }
                runOnUiThread {
                    when {
                        isFinishing || isDestroyed -> document?.close()
                        document == null || document.count == 0 -> {
                            document?.close()
                            openFailed()
                        }
                        else -> {
                            session = ReadingSession(prefs, id)
                            val view = MediaPageView(this, document, session.position.paragraph)
                            view.onRenderError = {
                                Toast.makeText(this, R.string.reader_page_failed, Toast.LENGTH_SHORT).show()
                            }
                            media = view
                            showReader(view)
                            readerOpened()
                        }
                    }
                }
                return@Thread
            }
            val text = try {
                BookText(book)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text.isNullOrEmpty()) {
                    openFailed()
                } else {
                    lines = text
                    session = ReadingSession(prefs, id)
                    showBook()
                    readerOpened()
                }
            }
        }.also { it.start() }
    }

    private fun openFailed() {
        Toast.makeText(this, R.string.book_open_failed, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun readerOpened() {
        session.opened()
        if (resumed) startSession()
    }

    private fun showBook() {
        pv = PageView(this, lines)
        pv.animEnabled = animOn
        pv.setStyle(size, dark, warm)
        val position = lines.toDisplay(session.position)
        pv.setPosition(position.paragraph, position.offset)
        pv.onCounted = {
            if (panel.visibility == View.VISIBLE) updateInfo()
        }
        showReader(pv)
    }

    private fun showReader(view: PagedView) {
        pageView = view
        view.keepScreenOn = true
        view.vertical = prefs.getBoolean("vertical", false)
        view.onTurn = {
            saveProgress()
            if (panel.visibility == View.VISIBLE) updateInfo()
        }
        applyColors()
        applyBright(prefs.getFloat("bright", -1f))

        val textMode = media == null
        panel = ReaderPanel(
            this, animOn, prefs.getFloat("bright", -1f), warm.takeIf { textMode },
            resize = if (textMode) ::resizeText else null,
            toggleTheme = {
                dark = !dark
                prefs.edit().putBoolean("dark", dark).apply()
                applyColors()
            },
            toggleAnimation = if (textMode) ::toggleTextAnimation else null,
            vertical = view.vertical,
            toggleDirection = {
                view.vertical = !view.vertical
                prefs.edit().putBoolean("vertical", view.vertical).apply()
                view.vertical
            },
            contentsLabel = if (textMode) R.string.contents else R.string.reader_go_to_page,
            contents = ::openToc,
            marks = ::openMarks,
            addMark = ::addMark,
            setBrightness = { value ->
                applyBright(value)
                prefs.edit().putFloat("bright", value).apply()
            },
            setWarmth = { value ->
                warm = value
                prefs.edit().putFloat("warm", warm).apply()
                applyColors()
            }
        )

        view.onCenterTap = {
            if (panel.visibility == View.GONE) {
                updateInfo()
                if (textMode) pv.ensureCount()
                panel.visibility = View.VISIBLE
            } else {
                panel.visibility = View.GONE
            }
        }

        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }

    private fun resizeText(delta: Float) {
        size = (size + delta).coerceIn(12f, 36f)
        prefs.edit().putFloat("size", size).apply()
        pv.setStyle(size, dark, warm)
        updateInfo()
        pv.ensureCount()
    }

    private fun toggleTextAnimation(): Boolean {
        animOn = !animOn
        prefs.edit().putBoolean("anim", animOn).apply()
        pv.animEnabled = animOn
        return animOn
    }

    private fun applyColors() {
        val document = media
        val background = if (document == null) {
            pv.setColors(dark, warm)
            pv.bgColor()
        } else {
            val color = Ui.Pal(this, dark).bg
            document.setBackgroundColor(color)
            color
        }
        Ui.bars(this, background, dark)
    }

    private fun hidePanel() {
        panel.visibility = View.GONE
    }

    private fun openToc() {
        media?.let { document ->
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText((document.index + 1).toString())
                selectAll()
            }
            val dialog = AlertDialog.Builder(this).setTitle(R.string.reader_go_to_page)
                .setView(input).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null).show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val number = input.text.toString().toIntOrNull()
                if (number == null || number !in 1..document.count) {
                    input.error = getString(R.string.reader_page_range, document.count)
                } else {
                    document.goTo(number - 1)
                    dialog.dismiss()
                    hidePanel()
                }
            }
            return
        }
        contents?.let { showToc(it); return }
        if (contentsLoader != null) return
        contentsLoader = Thread {
            val heads = Toc.build(lines)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                contentsLoader = null
                contents = heads
                if (resumed) showToc(heads)
            }
        }.also { it.start() }
    }

    private fun showToc(heads: List<Head>) {
        NavUi.showToc(this, Ui.Pal(this, dark), heads, pv.currentPara()) { p ->
            pv.goTo(p, 0)
            hidePanel()
        }
    }

    private fun markMeta(m: Mark): String {
        media?.let {
            val index = m.p.coerceIn(0, it.count - 1)
            return getString(R.string.mark_position, index + 1, mediaPercent(index, it.count))
        }
        val position = lines.toDisplay(ReadingPosition(m.p, m.o))
        val pg = pv.pageOf(position.paragraph, position.offset)
        val pi = pv.pageInfo()
        val pct = if (pg > 0 && pi != null && pi[1] > 1) ((pg - 1) * 100 / (pi[1] - 1)).coerceIn(0, 100)
        else (position.paragraph * 100L / maxOf(1, lines.size)).toInt()
        return if (pg > 0) getString(R.string.mark_position, pg, pct) else getString(R.string.progress_percent, pct)
    }

    private fun openMarks() {
        val document = media
        if (document == null) pv.ensureCount()
        val list = Marks.load(prefs, id)
        NavUi.showMarks(this, Ui.Pal(this, dark), list, { markMeta(it) }, { m ->
            if (document == null) {
                val position = lines.toDisplay(ReadingPosition(m.p, m.o))
                pv.goTo(position.paragraph, position.offset)
            } else document.goTo(m.p.coerceIn(0, document.count - 1))
            hidePanel()
        }, { Marks.save(prefs, id, it) })
    }

    private fun addMark() {
        val document = media
        val display = document?.let { ReadingPosition(it.index, 0) }
            ?: ReadingPosition(pv.savedPara(), pv.savedOffset())
        val (p, o) = if (document == null) lines.toSaved(display.paragraph, display.offset) else display
        val list = Marks.load(prefs, id)
        if (list.any { it.p == p && it.o == o }) {
            Toast.makeText(this, R.string.mark_duplicate, Toast.LENGTH_SHORT).show()
            return
        }
        NavUi.askNewMark(this) { name ->
            val snip = if (document == null) pv.snippetAt(display.paragraph, display.offset, 90) else ""
            val cur = Marks.load(prefs, id)
            cur.add(Mark(p, o, name, snip))
            Marks.save(prefs, id, cur)
            Toast.makeText(this, R.string.mark_added, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (!::pageView.isInitialized) return super.onKeyDown(code, e)
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { pageView.next(); return true }
        if (code == KeyEvent.KEYCODE_VOLUME_UP) { pageView.prev(); return true }
        return super.onKeyDown(code, e)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (::session.isInitialized) startSession()
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(checkpoint)
        if (::session.isInitialized) {
            session.pause()
            saveProgress()
        }
        super.onPause()
    }

    override fun onDestroy() {
        loader?.interrupt()
        contentsLoader?.interrupt()
        media?.close()
        super.onDestroy()
    }
}
