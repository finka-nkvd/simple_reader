package com.simple.reader

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Резервная копия: один zip (книги, обложки, индекс, прогресс, закладки, настройки) в месте, которое выбирает пользователь. */
object Backup {
    private val nameRe = Regex("^\\d+\\.(txt|jpg)$")
    private val bookKeys = setOf("p", "o", "pct", "t", "lo", "bm")

    fun export(c: Context, uri: Uri) {
        val out = c.contentResolver.openOutputStream(uri) ?: throw IllegalArgumentException("не удалось создать файл")
        val books = Store.list(c)
        ZipOutputStream(BufferedOutputStream(out, 65536)).use { z ->
            z.putNextEntry(ZipEntry("index.json"))
            z.write(Store.toJson(books).toByteArray(Charsets.UTF_8))
            z.closeEntry()
            for (b in books) {
                for (f in listOf(Store.file(c, b.id), Store.cover(c, b.id))) {
                    if (!f.exists()) continue
                    z.putNextEntry(ZipEntry(f.name))
                    FileInputStream(f).use { it.copyTo(z, 65536) }
                    z.closeEntry()
                }
            }
            val a = JSONArray()
            for ((k, v) in c.getSharedPreferences("r", 0).all) {
                val t = when (v) {
                    is Int -> "i"
                    is Long -> "l"
                    is Float -> "f"
                    is Boolean -> "b"
                    is String -> "s"
                    else -> continue
                }
                a.put(JSONObject().put("k", k).put("t", t).put("v", v))
            }
            z.putNextEntry(ZipEntry("prefs.json"))
            z.write(a.toString().toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
    }

    /** Добавляет книги из копии к библиотеке (уже имеющиеся не трогает). Возвращает число добавленных. */
    fun restore(c: Context, uri: Uri): Int {
        val prefs = c.getSharedPreferences("r", 0)
        val before = Store.list(c)
        val have = before.map { it.id }.toHashSet()
        var idx: ByteArray? = null
        var pj: ByteArray? = null
        val written = ArrayList<String>()
        val ins = c.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("не удалось открыть файл")
        ZipInputStream(BufferedInputStream(ins, 65536)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val nm = e.name
                if (nm == "index.json") idx = z.readBytes()
                else if (nm == "prefs.json") pj = z.readBytes()
                else if (nameRe.matches(nm) && nm.substringBefore('.') !in have) {
                    FileOutputStream(File(c.filesDir, nm)).use { z.copyTo(it, 65536) }
                    written.add(nm)
                }
                e = z.nextEntry
            }
        }
        val ix = idx
        if (ix == null) {
            for (nm in written) File(c.filesDir, nm).delete()
            throw IllegalArgumentException("это не копия simple reader")
        }
        val add = Store.parse(String(ix, Charsets.UTF_8)).filter { it.id !in have && "${it.id}.txt" in written }
        val ids = add.map { it.id }.toHashSet()
        for (nm in written) if (nm.substringBefore('.') !in ids) File(c.filesDir, nm).delete()
        Store.merge(c, add)
        val p = pj
        if (p != null) {
            val first = before.isEmpty()
            val ed = prefs.edit()
            val a = JSONArray(String(p, Charsets.UTF_8))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val k = o.getString("k")
                val ok = first || (k.substringBefore('_') in bookKeys && k.substringAfter('_') in ids)
                if (!ok) continue
                when (o.getString("t")) {
                    "i" -> ed.putInt(k, o.getInt("v"))
                    "l" -> ed.putLong(k, o.getLong("v"))
                    "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                    "b" -> ed.putBoolean(k, o.getBoolean("v"))
                    "s" -> ed.putString(k, o.getString("v"))
                }
            }
            ed.apply()
        }
        return add.size
    }
}
