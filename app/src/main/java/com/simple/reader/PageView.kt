package com.simple.reader

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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

class PageView(ctx: Context, private val lines: List<String>) : View(ctx) {
    private class Pos(val p: Int, val l: Int)
    private class Seg(val lay: StaticLayout, val l0: Int, val l1: Int, val y: Float)

    var onCenterTap: (() -> Unit)? = null
    var onTurn: (() -> Unit)? = null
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
        it.shader = LinearGradient(0f, 0f, shadowW, 0f, 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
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
    private var bg = Color.WHITE
    private var downX = 0f

    init {
        hPaint.typeface = Typeface.DEFAULT_BOLD
        fPaint.textAlign = Paint.Align.RIGHT
    }

    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    fun bgColor() = bg

    fun percent(): Int = if (n == 0) 0 else if (nextP >= n) 100 else curP * 100 / n

    fun setStyle(sizeSp: Float, dark: Boolean) {
        finishAnim()
        val off = currentOffset()
        val p = curP
        paint.textSize = sp(sizeSp)
        hPaint.textSize = sp(sizeSp + 3f)
        fPaint.textSize = sp(12f)
        val fg = Color.parseColor(if (dark) "#BDBDBD" else "#222222")
        bg = Color.parseColor(if (dark) "#121212" else "#FAF6EE")
        bgPaint.color = bg
        paint.color = fg
        hPaint.color = fg
        fPaint.color = Color.parseColor(if (dark) "#777777" else "#999999")
        cache.evictAll()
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

    private fun currentOffset(): Int {
        if (n == 0 || segs.isEmpty()) return pendOff
        return layoutFor(curP).getLineStart(curL)
    }

    private fun applyPending() {
        history.clear()
        val p = pendP.coerceIn(0, n - 1)
        val l = layoutFor(p).getLineForOffset(pendOff.coerceAtLeast(0))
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
        if (n > 0) applyPending()
    }

    private fun isHead(p: Int) = lines[p].startsWith("#")

    private fun layoutFor(p: Int): StaticLayout {
        cache.get(p)?.let { return it }
        val s = lines[p]
        val lay = if (s.startsWith("#"))
            StaticLayout(s.substring(1), hPaint, tw, Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false)
        else
            StaticLayout("\u2003\u2003" + s, paint, tw, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0f, false)
        cache.put(p, lay)
        return lay
    }

    private fun gap(p: Int) = if (isHead(p)) paint.textSize * 0.9f else paint.textSize * 0.3f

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
            c.drawText("${percent()}%", (width - padX).toFloat(), height - 8 * d, fPaint)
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
            else onCenterTap?.invoke()
        }
        return true
    }
}
