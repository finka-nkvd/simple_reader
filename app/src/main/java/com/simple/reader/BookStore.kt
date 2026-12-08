package com.simple.reader

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

class Book(val id: String, val title: String, val author: String, val added: Long = 0L)

object Store {
    fun file(c: Context, id: String) = File(c.filesDir, "$id.txt")
    fun cover(c: Context, id: String) = File(c.filesDir, "$id.jpg")
    private fun index(c: Context) = File(c.filesDir, "index.json")

    @Synchronized
    fun list(c: Context): MutableList<Book> {
        val out = mutableListOf<Book>()
        try {
            val f = index(c)
            val a = JSONArray(AtomicFile(f).openRead().bufferedReader().use { it.readText() })
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                var added = o.optLong("d", 0L)
                if (added <= 0L) added = file(c, o.getString("id")).lastModified()
                out.add(Book(o.getString("id"), o.getString("t"), o.getString("a"), added))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun toJson(l: List<Book>): String {
        val a = JSONArray()
        for (b in l) a.put(JSONObject().put("id", b.id).put("t", b.title).put("a", b.author).put("d", b.added))
        return a.toString()
    }

    fun parse(s: String): List<Book> {
        val out = mutableListOf<Book>()
        val a = JSONArray(s)
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            out.add(Book(o.getString("id"), o.getString("t"), o.optString("a", ""), o.optLong("d", 0L)))
        }
        return out
    }

    @Synchronized
    fun merge(c: Context, add: List<Book>) {
        val l = list(c)
        val have = l.map { it.id }.toHashSet()
        for (b in add) if (b.id !in have) l.add(b)
        save(c, l)
    }

    @Synchronized
    private fun save(c: Context, l: List<Book>) {
        val indexFile = AtomicFile(index(c))
        val stream = indexFile.startWrite()
        try {
            stream.write(toJson(l).toByteArray(Charsets.UTF_8))
            indexFile.finishWrite(stream)
        } catch (e: Exception) {
            indexFile.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    fun delete(c: Context, id: String) {
        file(c, id).delete()
        cover(c, id).delete()
        save(c, list(c).filter { it.id != id })
    }

    private fun displayName(c: Context, uri: Uri): String {
        try {
            c.contentResolver.query(uri, null, null, null, null)?.use {
                if (it.moveToFirst()) {
                    val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) return it.getString(i) ?: ""
                }
            }
        } catch (e: Exception) {
        }
        return uri.lastPathSegment ?: "book"
    }

    fun import(c: Context, uri: Uri): String? {
        val id = (java.util.UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).toString()
        val stage = File(c.cacheDir, "import_$id")
        val out = File(stage, "$id.txt")
        val cov = File(stage, "$id.jpg")
        val tmp = File(stage, "source")
        try {
            check(stage.mkdir())
            val name = displayName(c, uri)
            val ins = c.contentResolver.openInputStream(uri) ?: return c.getString(R.string.file_open_failed)
            ins.use { i ->
                BoundedOutput(FileOutputStream(tmp), 64 * MIB, c.cacheDir).use { o -> i.copyTo(o, 65536) }
            }
            val output = BoundedOutput(FileOutputStream(out), 64 * MIB, stage)
            val meta = BufferedWriter(OutputStreamWriter(output, Charsets.UTF_8), 65536).use { w ->
                Formats.convert(c, tmp, name, w, cov)
            }
            if (out.length() == 0L) {
                return c.getString(R.string.file_empty)
            }
            val title = if (meta.first.isBlank()) Formats.baseName(c, name) else meta.first
            synchronized(this) {
                val publishedText = file(c, id)
                val publishedCover = cover(c, id)
                check(out.renameTo(publishedText))
                try {
                    if (cov.exists()) check(cov.renameTo(publishedCover))
                    val l = list(c)
                    l.add(0, Book(id, title, meta.second, System.currentTimeMillis()))
                    save(c, l)
                } catch (e: Exception) {
                    publishedText.delete()
                    publishedCover.delete()
                    throw e
                }
            }
            return null
        } catch (e: Exception) {
            return if (e is ImportLimitException) c.getString(R.string.import_limit)
            else e.localizedMessage ?: e.javaClass.simpleName
        } finally {
            stage.deleteRecursively()
        }
    }
}
