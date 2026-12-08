package com.simple.reader

import android.content.SharedPreferences
import android.os.SystemClock
import java.util.concurrent.Executors

internal class ReadingSession(private val prefs: SharedPreferences, private val id: String) {
    private var startedAt: Long? = null
    private var elapsed = 0L
    private var queued = 0L
    private val bookTime = prefs.getLong("t_$id", 0)
    private val totalTime = prefs.getLong("t_all", 0)

    val position get() = ReadingPosition(prefs.getInt("p_$id", 0), prefs.getInt("o_$id", 0))
    val timeForBook get() = bookTime + duration()
    val timeForAll get() = totalTime + duration()

    fun resume() {
        if (startedAt == null) startedAt = SystemClock.elapsedRealtime()
    }

    fun pause() {
        elapsed = duration()
        startedAt = null
    }

    fun opened() {
        prefs.edit().putLong("lo_$id", System.currentTimeMillis()).apply()
    }

    fun save(position: ReadingPosition, percent: Int) {
        val now = duration()
        val delta = now - queued
        queued = now
        writes.execute {
            prefs.edit()
                .putInt("p_$id", position.paragraph)
                .putInt("o_$id", position.offset)
                .putInt("pct_$id", percent)
                .putLong("t_$id", prefs.getLong("t_$id", 0) + delta)
                .putLong("t_all", prefs.getLong("t_all", 0) + delta)
                .commit()
        }
    }

    private fun duration() = elapsed + (startedAt?.let { SystemClock.elapsedRealtime() - it } ?: 0L)

    private companion object {
        val writes = Executors.newSingleThreadExecutor()
    }
}
