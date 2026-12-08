package com.simple.reader

import android.os.Build
import android.annotation.TargetApi
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

internal class ImportLimitException : java.io.IOException()

internal const val MIB = 1024L * 1024
internal const val MAX_ARCHIVE_ENTRIES = 10000
internal const val MAX_ARCHIVE_BYTES = 256 * MIB
internal const val MAX_ENTRY_BYTES = 64 * MIB
internal const val MAX_XML_BYTES = 16 * MIB

/** Counts bytes even when ZipInputStream drains a skipped entry. */
internal class ArchiveInput : ZipInputStream {
    private val entryLimit: Long
    private var entries = 0
    private var entryBytes = 0L
    private var totalBytes = 0L

    constructor(source: InputStream, entryLimit: Long = MAX_ENTRY_BYTES) :
        super(BufferedInputStream(source, 65536)) {
        this.entryLimit = entryLimit
    }

    @TargetApi(24)
    private constructor(source: InputStream, charset: java.nio.charset.Charset) :
        super(BufferedInputStream(source, 65536), charset) {
        entryLimit = MAX_ENTRY_BYTES
    }

    companion object {
        fun forBook(source: InputStream): ArchiveInput =
            if (Build.VERSION.SDK_INT >= 24) ArchiveInput(source, Charsets.ISO_8859_1)
            else ArchiveInput(source)
    }

    override fun getNextEntry(): ZipEntry? {
        val entry = super.getNextEntry() ?: return null
        entryBytes = 0
        if (++entries > MAX_ARCHIVE_ENTRIES || entry.size > entryLimit) throw ImportLimitException()
        return entry
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = super.read(buffer, offset, length)
        if (count > 0) {
            entryBytes += count
            totalBytes += count
            if (entryBytes > entryLimit || totalBytes > MAX_ARCHIVE_BYTES) throw ImportLimitException()
        }
        return count
    }
}

internal fun InputStream.readLimited(limit: Long): ByteArray =
    ByteArrayOutputStream().also { copyTo(BoundedOutput(it, limit), 65536) }.toByteArray()

internal class BoundedInput(source: InputStream, private val limit: Long) : FilterInputStream(source) {
    private var seen = 0L

    private fun account(count: Int) {
        seen += count
        if (seen > limit) throw ImportLimitException()
    }

    override fun read(): Int {
        val value = `in`.read()
        if (value >= 0) account(1)
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = `in`.read(buffer, offset, length)
        if (count > 0) account(count)
        return count
    }
}

internal class BoundedOutput(
    output: OutputStream,
    private val limit: Long,
    private val directory: File? = null
) : FilterOutputStream(output) {
    private var written = 0L
    private var nextSpaceCheck = 0L

    private fun reserve(count: Int) {
        written += count
        if (written > limit) throw ImportLimitException()
        if (directory != null && written > nextSpaceCheck) {
            if (directory.usableSpace < 16 * MIB + count) throw ImportLimitException()
            nextSpaceCheck = written + MIB
        }
    }

    override fun write(value: Int) {
        reserve(1)
        out.write(value)
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        reserve(length)
        out.write(buffer, offset, length)
    }
}
