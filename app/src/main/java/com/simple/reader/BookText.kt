package com.simple.reader

import android.util.LruCache
import java.io.BufferedInputStream
import java.io.File

internal data class ReadingPosition(val paragraph: Int, val offset: Int)

/** UTF-8 book text with a sparse file index and a bounded cache of decoded paragraphs. */
internal class BookText(private val file: File) : AbstractList<String>() {
    private data class Split(val paragraph: Int, val first: Int, val offsets: List<Int>) {
        val last get() = first + offsets.lastIndex
    }

    private val blocks = ArrayList<Long>()
    private val splits = ArrayList<Split>()
    private val cache = LruCache<Int, List<String>>(4)
    override val size: Int

    init {
        var index = 0
        var paragraph = 0
        var offset = 0L
        var offsets: ArrayList<Int>? = null
        var chars = 0
        file.inputStream().buffered(65536).use { input ->
            val chunk = Chunk()
            while (chunk.read(input)) {
                if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
                if (index % BLOCK_SIZE == 0) blocks.add(offset)
                offset += chunk.consumed
                if (chunk.continues || offsets != null) {
                    val starts = offsets ?: arrayListOf<Int>().also { offsets = it }
                    val text = chunk.text()
                    starts.add(chars)
                    chars += if (starts.size != 1) text.length
                    else if (text.startsWith('#')) text.trimStart('#').length else text.length + 2
                    if (!chunk.continues) {
                        splits.add(Split(paragraph, index - starts.lastIndex, starts))
                        offsets = null
                        chars = 0
                    }
                }
                if (!chunk.continues) paragraph++
                index++
            }
        }
        size = index
    }

    override fun get(index: Int): String {
        if (index !in indices) throw IndexOutOfBoundsException(index.toString())
        val block = index / BLOCK_SIZE
        val values = cache.get(block) ?: loadBlock(block).also { cache.put(block, it) }
        return values[index % BLOCK_SIZE]
    }

    private fun loadBlock(block: Int): List<String> = file.inputStream().use { source ->
        source.channel.position(blocks[block])
        val input = source.buffered(65536)
        val chunk = Chunk()
        List(minOf(BLOCK_SIZE, size - block * BLOCK_SIZE)) {
            check(chunk.read(input))
            chunk.text()
        }
    }

    fun isContinuation(index: Int): Boolean =
        splitAt(index)?.let { index > it.first && index <= it.last } ?: false

    private fun splitAt(index: Int): Split? {
        val result = splits.binarySearchBy(index) { it.first }
        return splits.getOrNull(if (result >= 0) result else -result - 2)
    }

    fun toSaved(index: Int, offset: Int): ReadingPosition {
        val split = splitAt(index) ?: return ReadingPosition(index, offset)
        return if (index <= split.last) ReadingPosition(split.paragraph, split.offsets[index - split.first] + offset)
        else ReadingPosition(split.paragraph + index - split.last, offset)
    }

    fun toDisplay(position: ReadingPosition): ReadingPosition {
        val result = splits.binarySearchBy(position.paragraph) { it.paragraph }
        if (result >= 0) {
            val split = splits[result]
            val found = split.offsets.binarySearch(position.offset)
            val part = if (found >= 0) found else (-found - 2).coerceAtLeast(0)
            return ReadingPosition(split.first + part, position.offset - split.offsets[part])
        }
        val previous = splits.getOrNull(-result - 2) ?: return position
        return ReadingPosition(previous.last + position.paragraph - previous.paragraph, position.offset)
    }

    private class Chunk {
        private val bytes = ByteArray(8192 + 4)
        private var length = 0
        var consumed = 0
            private set
        var continues = false
            private set

        fun text() = String(bytes, 0, length, Charsets.UTF_8)

        fun read(input: BufferedInputStream): Boolean {
            length = 0
            consumed = 0
            continues = false
            while (true) {
                val value = input.read()
                if (value == -1) return length != 0
                consumed++
                if (value == 13 || value == 10) {
                    if (value == 13) {
                        input.mark(1)
                        if (input.read() == 10) consumed++ else input.reset()
                    }
                    return true
                }
                bytes[length++] = value.toByte()
                if (length >= 8192) {
                    input.mark(1)
                    val next = input.read()
                    input.reset()
                    if (next >= 0 && next != 10 && next != 13 &&
                        (next !in 128..191 || length == bytes.size)) {
                        continues = true
                        return true
                    }
                }
            }
        }
    }

    private companion object {
        const val BLOCK_SIZE = 32
    }
}
