package com.simple.reader

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

internal abstract class PagedView(context: Context) : View(context) {
    var vertical = false
    var onCenterTap: (() -> Unit)? = null
    var onTurn: (() -> Unit)? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var singleTouch = false

    abstract fun next()
    abstract fun prev()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                singleTouch = true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> singleTouch = false
            MotionEvent.ACTION_UP -> if (singleTouch) {
                val dx = event.x - downX
                val dy = event.y - downY
                val movement = if (vertical) dy else dx
                val across = if (vertical) dx else dy
                val tap = if (vertical) event.y else event.x
                val extent = if (vertical) height else width
                when {
                    abs(movement) > slop && abs(movement) > abs(across) ->
                        if (movement < 0) next() else prev()
                    abs(dx) <= slop && abs(dy) <= slop -> when {
                        tap < extent / 3f -> prev()
                        tap > extent * 2f / 3f -> next()
                        else -> performClick()
                    }
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onCenterTap?.invoke()
        return true
    }
}
