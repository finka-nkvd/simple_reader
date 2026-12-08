package com.simple.reader

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

class ReaderActivity : Activity() {
    private lateinit var pv: PageView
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
        session.save(lines.toSaved(pv.savedPara(), pv.savedOffset()), pv.percent())
    }

    private fun startSession() {
        session.resume()
        handler.postDelayed(checkpoint, 5000)
    }

    private fun updateInfo() {
        val pi = pv.pageInfo()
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
        val book = Store.file(this, id)
        loader = Thread {
            val text = try {
                BookText(book)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text.isNullOrEmpty()) {
                    Toast.makeText(this, R.string.book_open_failed, Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    lines = text
                    session = ReadingSession(prefs, id)
                    showBook()
                    session.opened()
                    if (resumed) startSession()
                }
            }
        }.also { it.start() }
    }

    private fun showBook() {
        pv = PageView(this, lines)
        pv.keepScreenOn = true
        pv.animEnabled = animOn
        pv.setStyle(size, dark, warm)
        val position = lines.toDisplay(session.position)
        pv.setPosition(position.paragraph, position.offset)
        pv.onTurn = {
            saveProgress()
            if (panel.visibility == View.VISIBLE) updateInfo()
        }
        pv.onCounted = {
            if (panel.visibility == View.VISIBLE) updateInfo()
        }
        Ui.bars(this, pv.bgColor(), dark)
        applyBright(prefs.getFloat("bright", -1f))

        panel = ReaderPanel(
            this, animOn, prefs.getFloat("bright", -1f), warm,
            resize = { delta ->
                size = (size + delta).coerceIn(12f, 36f)
                prefs.edit().putFloat("size", size).apply()
                pv.setStyle(size, dark, warm)
                updateInfo()
                pv.ensureCount()
            },
            toggleTheme = {
                dark = !dark
                prefs.edit().putBoolean("dark", dark).apply()
                applyColors()
            },
            toggleAnimation = {
                animOn = !animOn
                prefs.edit().putBoolean("anim", animOn).apply()
                pv.animEnabled = animOn
                animOn
            },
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

        pv.onCenterTap = {
            if (panel.visibility == View.GONE) {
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

    private fun applyColors() {
        pv.setColors(dark, warm)
        Ui.bars(this, pv.bgColor(), dark)
    }

    private fun hidePanel() {
        panel.visibility = View.GONE
    }

    private fun openToc() {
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
        val position = lines.toDisplay(ReadingPosition(m.p, m.o))
        val pg = pv.pageOf(position.paragraph, position.offset)
        val pi = pv.pageInfo()
        val pct = if (pg > 0 && pi != null && pi[1] > 1) ((pg - 1) * 100 / (pi[1] - 1)).coerceIn(0, 100)
        else (position.paragraph * 100L / maxOf(1, lines.size)).toInt()
        return if (pg > 0) getString(R.string.mark_position, pg, pct) else getString(R.string.progress_percent, pct)
    }

    private fun openMarks() {
        pv.ensureCount()
        val list = Marks.load(prefs, id)
        NavUi.showMarks(this, Ui.Pal(this, dark), list, { markMeta(it) }, { m ->
            val position = lines.toDisplay(ReadingPosition(m.p, m.o))
            pv.goTo(position.paragraph, position.offset)
            hidePanel()
        }, { Marks.save(prefs, id, it) })
    }

    private fun addMark() {
        val display = ReadingPosition(pv.savedPara(), pv.savedOffset())
        val (p, o) = lines.toSaved(display.paragraph, display.offset)
        val list = Marks.load(prefs, id)
        if (list.any { it.p == p && it.o == o }) {
            Toast.makeText(this, R.string.mark_duplicate, Toast.LENGTH_SHORT).show()
            return
        }
        NavUi.askNewMark(this) { name ->
            val snip = pv.snippetAt(display.paragraph, display.offset, 90)
            val cur = Marks.load(prefs, id)
            cur.add(Mark(p, o, name, snip))
            Marks.save(prefs, id, cur)
            Toast.makeText(this, R.string.mark_added, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        if (!::pv.isInitialized) return super.onKeyDown(code, e)
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { pv.next(); return true }
        if (code == KeyEvent.KEYCODE_VOLUME_UP) { pv.prev(); return true }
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
        super.onDestroy()
    }
}
