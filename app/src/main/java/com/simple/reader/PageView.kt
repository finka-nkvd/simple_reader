package com.simple.reader

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

internal class PageView(ctx: Context, private val lines: BookText) : View(ctx) {
    private class Pos(val p: Int, val l: Int)
    private class Seg(val lay: StaticLayout, val l0: Int, val l1: Int, val y: Float)

    var onCenterTap: (() -> Unit)? = null
    var onTurn: (() -> Unit)? = null
    var onCounted: (() -> Unit)? = null
    var animEnabled = true

    private val n = lines.size
    private val d = resources.displayMetrics.density
    private val padX = (18 * d).toInt()
    private val padTop = (14 * d).toInt()
    private val padBottom = (30 * d).toInt()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint()
    private val shadowW = 18 * d
    private val shadowPaint = Paint().also {
        it.shader = LinearGradient(0f, 0f, shadowW, 0f, Ui.color(context, R.color.page_shadow), Ui.color(context, android.R.color.transparent), Shader.TileMode.CLAMP)
    }
    private val cache = LruCache<Int, StaticLayout>(40)
    private val history = ArrayList<Pos>()
    private var segs: List<Seg> = emptyList()
    private var oldSegs: List<Seg> = emptyList()
    private var anim: ValueAnimator? = null
    private var animT = 1f
    private var animDir = 0
    private var curP = 0
    private var curL = 0
    private var nextP = 0
    private var nextL = 0
    private var tw = 0
    private var th = 0
    private var pendP = 0
    private var pendOff = 0
    private var bg = Ui.color(context, R.color.page_light_bg)
    private var downX = 0f

    @Volatile
    private var countGen = 0
    private var countingGen = -1
    private var pageStarts: LongArray? = null

    init {
        hPaint.typeface = Typeface.DEFAULT_BOLD
        fPaint.textAlign = Paint.Align.RIGHT
    }

    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private fun key(p: Int, l: Int): Long = (p.toLong() shl 20) or l.toLong()

    fun bgColor() = bg

    /** Прочитано, %: по страницам (0 на первой, 100 на последней), пока страницы не посчитаны — по доле текста. */
    fun percent(): Int {
        if (n == 0) return 0
        if (nextP >= n) return 100
        val pi = pageInfo()
        if (pi != null && pi[1] > 1) return ((pi[0] - 1) * 100 / (pi[1] - 1)).coerceIn(0, 99)
        if (segs.isEmpty() || tw <= 0) return (curP * 100L / n).toInt().coerceIn(0, 99)
        val lc = maxOf(1, layoutFor(curP).lineCount)
        return ((curP + curL.toFloat() / lc) * 100f / n).toInt().coerceIn(0, 99)
    }

    /** Цвета: dark — тёмная тема, warm 0..1 — насколько «тёплая» (жёлтая) подсветка для глаз. */
    fun setColors(dark: Boolean, warm: Float) {
        val ev = ArgbEvaluator()
        fun mix(a: Int, b: Int): Int =
            ev.evaluate(warm, Ui.color(context, a), Ui.color(context, b)) as Int
        bg = if (dark) mix(R.color.page_dark_bg, R.color.page_dark_warm_bg) else mix(R.color.page_light_bg, R.color.page_light_warm_bg)
        val fg = if (dark) mix(R.color.page_dark_text, R.color.page_dark_warm_text) else mix(R.color.page_light_text, R.color.page_light_warm_text)
        bgPaint.color = bg
        paint.color = fg
        hPaint.color = fg
        fPaint.color = if (dark) mix(R.color.page_dark_footer, R.color.page_dark_warm_footer) else mix(R.color.page_light_footer, R.color.page_light_warm_footer)
        invalidate()
    }

    fun setStyle(sizeSp: Float, dark: Boolean, warm: Float) {
        finishAnim()
        val off = currentOffset()
        val p = curP
        paint.textSize = sp(sizeSp)
        hPaint.textSize = sp(sizeSp + 3f)
        fPaint.textSize = sp(12f)
        setColors(dark, warm)
        cache.evictAll()
        countGen++
        pageStarts = null
        setPosition(p, off)
        invalidate()
    }

    fun setPosition(p: Int, off: Int) {
        pendP = p
        pendOff = off
        if (tw > 0 && th > 0 && n > 0) applyPending()
    }

    fun savedPara() = if (segs.isEmpty()) pendP else curP
    fun savedOffset() = currentOffset()

    /** Абзац, с которого начинается текущая страница. */
    fun currentPara() = if (segs.isEmpty()) pendP else curP

    /** Переход к абзацу p и смещению символа off (история «назад» сбрасывается). */
    fun goTo(p: Int, off: Int) {
        if (n == 0) return
        finishAnim()
        setPosition(p, off)
        onTurn?.invoke()
    }

    /** Номер страницы для позиции (абзац, смещение) или 0, если подсчёт ещё не завершён. */
    fun pageOf(p: Int, off: Int): Int {
        val st = pageStarts ?: return 0
        if (st.isEmpty() || p < 0 || p >= n || tw <= 0) return 0
        val k = key(p, layoutFor(p).getLineForOffset(off.coerceAtLeast(0)))
        var lo = 0
        var hi = st.size - 1
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (st[mid] <= k) {
                ans = mid
                lo = mid + 1
            } else hi = mid - 1
        }
        return ans + 1
    }

    /** Короткий фрагмент текста, начиная с позиции (абзац, смещение). */
    fun snippetAt(p: Int, off: Int, max: Int): String {
        if (p < 0 || p >= n || tw <= 0) return ""
        val t = layoutFor(p).text
        val sb = StringBuilder()
        sb.append(t.subSequence(off.coerceIn(0, t.length), t.length).toString().trim())
        var q = p + 1
        while (sb.length < max && q < n) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(lines[q].trimStart('#').trim())
            q++
        }
        return if (sb.length > max) sb.substring(0, max).trimEnd() + "…" else sb.toString()
    }

    private fun currentOffset(): Int {
        if (n == 0 || segs.isEmpty()) return pendOff
        return layoutFor(curP).getLineStart(curL)
    }

    private fun applyPending() {
        history.clear()
        val p = pendP.coerceIn(0, n - 1)
        val layout = layoutFor(p)
        val l = layout.getLineForOffset(pendOff.coerceIn(0, layout.text.length))
        layoutPage(p, l)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        finishAnim()
        if (n > 0 && segs.isNotEmpty()) {
            pendOff = currentOffset()
            pendP = curP
        }
        tw = w - 2 * padX
        th = h - padTop - padBottom
        if (tw <= 0 || th <= 0) return
        cache.evictAll()
        countGen++
        pageStarts = null
        if (n > 0) applyPending()
    }

    private fun isHead(p: Int) = !lines.isContinuation(p) && lines[p].startsWith("#")

    private fun layoutFor(p: Int): StaticLayout {
        cache.get(p)?.let { return it }
        val s = lines[p]
        val lay = if (isHead(p))
            StaticLayout(s.trimStart('#'), hPaint, tw, Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false)
        else
            StaticLayout(if (lines.isContinuation(p)) s else "\u2003\u2003" + s,
                paint, tw, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0f, false)
        cache.put(p, lay)
        return lay
    }

    private fun gap(p: Int) = when {
        lines.isContinuation(p) -> 0f
        isHead(p) -> paint.textSize * 0.9f
        else -> paint.textSize * 0.3f
    }

    private fun layoutPage(sp: Int, sl: Int) {
        curP = sp
        curL = sl
        val out = ArrayList<Seg>()
        var para = sp
        var line = sl
        var y = 0f
        var np = n
        var nl = 0
        while (para < n) {
            val lay = layoutFor(para)
            if (line == 0 && y > 0f) y += gap(para)
            val top = lay.getLineTop(line)
            var l = line
            while (l < lay.lineCount && y + (lay.getLineBottom(l) - top) <= th) l++
            if (l == line && out.isEmpty()) l = line + 1
            if (l > line) {
                out.add(Seg(lay, line, l, y))
                y += (lay.getLineBottom(l - 1) - top)
            }
            if (l < lay.lineCount) {
                np = para
                nl = l
                break
            }
            para++
            line = 0
        }
        segs = out
        nextP = np
        nextL = nl
    }

    private fun backward(sp: Int, sl: Int): Pos {
        var p = sp
        var l = sl
        var y = 0f
        while (true) {
            var q = p
            var k = l - 1
            var g = 0f
            if (k < 0) {
                q = p - 1
                if (q < 0) break
                k = layoutFor(q).lineCount - 1
                g = gap(p)
            }
            val lay = layoutFor(q)
            val h = (lay.getLineBottom(k) - lay.getLineTop(k)).toFloat()
            if (y + g + h > th) {
                if (p == sp && l == sl) {
                    p = q
                    l = k
                }
                break
            }
            y += g + h
            p = q
            l = k
        }
        return Pos(p, l)
    }

    /** [номер страницы, всего страниц] или null, если подсчёт ещё не завершён. */
    fun pageInfo(): IntArray? {
        val st = pageStarts ?: return null
        if (st.isEmpty() || segs.isEmpty()) return null
        val k = key(curP, curL)
        var lo = 0
        var hi = st.size - 1
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (st[mid] <= k) {
                ans = mid
                lo = mid + 1
            } else hi = mid - 1
        }
        return intArrayOf(ans + 1, st.size)
    }

    /** Запускает подсчёт страниц в фоне (один раз для текущих размеров и шрифта). */
    fun ensureCount() {
        if (n == 0 || tw <= 0 || th <= 0 || pageStarts != null || countingGen == countGen) return
        val gen = countGen
        countingGen = gen
        val w = tw
        val h = th
        val ts = paint.textSize
        val hs = hPaint.textSize
        val t = Thread {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
            p.textSize = ts
            val hp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            hp.typeface = Typeface.DEFAULT_BOLD
            hp.textSize = hs
            var starts = LongArray(1024)
            var count = 1
            var para = 0
            var line = 0
            var y = 0f
            var lay: StaticLayout? = null
            var layPara = -1
            var cancelled = false
            while (para < n) {
                if (gen != countGen) {
                    cancelled = true
                    break
                }
                val continuation = lines.isContinuation(para)
                val isH = isHead(para)
                if (layPara != para) {
                    val s = lines[para]
                    lay = if (isH)
                        StaticLayout(s.trimStart('#'), hp, w, Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false)
                    else
                        StaticLayout(if (continuation) s else "\u2003\u2003" + s,
                            p, w, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0f, false)
                    layPara = para
                }
                val ly = lay!!
                if (!continuation && line == 0 && y > 0f) y += if (isH) ts * 0.9f else ts * 0.3f
                val top = ly.getLineTop(line)
                var l = line
                while (l < ly.lineCount && y + (ly.getLineBottom(l) - top) <= h) l++
                if (l == line && y == 0f) l = line + 1
                if (l > line) y += (ly.getLineBottom(l - 1) - top)
                if (l < ly.lineCount) {
                    if (count == starts.size) starts = starts.copyOf(starts.size * 2)
                    starts[count++] = key(para, l)
                    y = 0f
                    line = l
                } else {
                    para++
                    line = 0
                }
            }
            if (!cancelled) {
                val arr = starts.copyOf(count)
                post {
                    if (gen == countGen) {
                        pageStarts = arr
                        onCounted?.invoke()
                    }
                }
            }
        }
        t.priority = Thread.MIN_PRIORITY
        t.start()
    }

    override fun onDetachedFromWindow() {
        countGen++
        finishAnim()
        super.onDetachedFromWindow()
    }

    private fun finishAnim() {
        anim?.let { if (it.isRunning) it.end() }
        animDir = 0
        oldSegs = emptyList()
    }

    private fun startAnim(old: List<Seg>, dir: Int) {
        if (!animEnabled || width == 0) {
            invalidate()
            return
        }
        oldSegs = old
        animDir = dir
        animT = 0f
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 240
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { v ->
            animT = v.animatedValue as Float
            if (animT >= 1f) {
                animDir = 0
                oldSegs = emptyList()
            }
            invalidate()
        }
        anim = a
        a.start()
    }

    fun next() {
        if (n == 0 || nextP >= n) return
        finishAnim()
        val old = segs
        history.add(Pos(curP, curL))
        if (history.size > 300) history.removeAt(0)
        layoutPage(nextP, nextL)
        startAnim(old, 1)
        onTurn?.invoke()
    }

    fun prev() {
        if (n == 0) return
        finishAnim()
        val pos: Pos
        if (history.isNotEmpty()) {
            pos = history.removeAt(history.size - 1)
        } else {
            if (curP == 0 && curL == 0) return
            pos = backward(curP, curL)
        }
        val old = segs
        layoutPage(pos.p, pos.l)
        startAnim(old, -1)
        onTurn?.invoke()
    }

    private fun drawSegs(c: Canvas, list: List<Seg>) {
        for (s in list) {
            val top = s.lay.getLineTop(s.l0)
            c.save()
            c.translate(padX.toFloat(), padTop + s.y - top)
            c.clipRect(0f, top.toFloat(), tw.toFloat(), s.lay.getLineBottom(s.l1 - 1).toFloat())
            s.lay.draw(c)
            c.restore()
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(bg)
        if (animDir == 0) {
            drawSegs(c, segs)
        } else {
            val w = width.toFloat()
            val under: List<Seg>
            val top: List<Seg>
            val x: Float
            if (animDir > 0) {
                under = segs
                top = oldSegs
                x = -w * animT
            } else {
                under = oldSegs
                top = segs
                x = -w * (1f - animT)
            }
            drawSegs(c, under)
            c.save()
            c.translate(x, 0f)
            c.drawRect(0f, 0f, w, height.toFloat(), bgPaint)
            drawSegs(c, top)
            c.translate(w, 0f)
            c.drawRect(0f, 0f, shadowW, height.toFloat(), shadowPaint)
            c.restore()
        }
        if (n > 0) {
            c.drawText(context.getString(R.string.progress_percent, percent()),
                (width - padX).toFloat(), height - 8 * d, fPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) {
            downX = e.x
        } else if (e.action == MotionEvent.ACTION_UP) {
            val dx = e.x - downX
            if (abs(dx) > 60 * d) {
                if (dx < 0) next() else prev()
            } else if (e.x < width / 3f) prev()
            else if (e.x > width * 2f / 3f) next()
            else performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onCenterTap?.invoke()
        return true
    }
}
