package com.simple.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.io.OutputStreamWriter
import java.io.Writer
import java.util.zip.ZipInputStream

class Book(val id: String, val title: String, val author: String)

object Store {
    private val ws = Regex("\\s+")

    fun file(c: Context, id: String) = File(c.filesDir, "$id.txt")
    fun cover(c: Context, id: String) = File(c.filesDir, "$id.jpg")
    private fun index(c: Context) = File(c.filesDir, "index.json")

    @Synchronized
    fun list(c: Context): MutableList<Book> {
        val out = mutableListOf<Book>()
        try {
            val f = index(c)
            if (!f.exists()) return out
            val a = JSONArray(f.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Book(o.getString("id"), o.getString("t"), o.getString("a")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    @Synchronized
    private fun save(c: Context, l: List<Book>) {
        val a = JSONArray()
        for (b in l) a.put(JSONObject().put("id", b.id).put("t", b.title).put("a", b.author))
        index(c).writeText(a.toString())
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
                    if (i >= 0) return it.getString(i).substringBeforeLast('.')
                }
            }
        } catch (e: Exception) {
        }
        return "Без названия"
    }

    fun import(c: Context, uri: Uri): String? {
        val id = System.nanoTime().toString()
        val out = file(c, id)
        try {
            val raw = c.contentResolver.openInputStream(uri) ?: return "не удалось открыть файл"
            val bis = BufferedInputStream(raw, 65536)
            bis.mark(4)
            val isZip = bis.read() == 0x50 && bis.read() == 0x4B
            bis.reset()
            var input: InputStream = bis
            if (isZip) {
                val z = ZipInputStream(bis, Charsets.ISO_8859_1)
                var e = z.nextEntry
                while (e != null && !e.name.lowercase().endsWith(".fb2")) e = z.nextEntry
                if (e == null) {
                    bis.close()
                    return "в архиве нет файла .fb2"
                }
                input = z
            }
            var meta = Pair("", "")
            BufferedWriter(OutputStreamWriter(FileOutputStream(out), "UTF-8"), 65536).use { w ->
                meta = parse(input, w, cover(c, id))
            }
            input.close()
            val title = if (meta.first.isBlank()) displayName(c, uri) else meta.first
            synchronized(this) {
                val l = list(c)
                l.add(0, Book(id, title, meta.second))
                save(c, l)
            }
            return null
        } catch (e: Throwable) {
            out.delete()
            cover(c, id).delete()
            return e.javaClass.simpleName + ": " + e.message
        }
    }

    private fun parse(input: InputStream, w: Writer, coverOut: File): Pair<String, String> {
        val p = XmlPullParserFactory.newInstance().newPullParser()
        p.setInput(openReader(input))
        var title = ""
        var first = ""
        var last = ""
        var author = ""
        var inInfo = false
        var inAuthor = false
        var inBody = false
        var skip = false
        var heading = 0
        var inP = false
        var meta = 0
        var inCover = false
        var coverId = ""
        var binMatch = false
        val bin = StringBuilder()
        val sb = StringBuilder()
        val tb = StringBuilder()
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "title-info" -> inInfo = true
                    "coverpage" -> if (inInfo) inCover = true
                    "image" -> if (inInfo && inCover) {
                        for (i in 0 until p.attributeCount) {
                            if (p.getAttributeName(i).endsWith("href")) {
                                coverId = p.getAttributeValue(i).removePrefix("#")
                            }
                        }
                    }
                    "binary" -> if (coverId.isNotEmpty() && p.getAttributeValue(null, "id") == coverId) {
                        binMatch = true; bin.setLength(0)
                    }
                    "author" -> if (inInfo && author.isEmpty()) {
                        inAuthor = true; first = ""; last = ""
                    }
                    "first-name" -> if (inAuthor) { meta = 2; tb.setLength(0) }
                    "last-name" -> if (inAuthor) { meta = 3; tb.setLength(0) }
                    "book-title" -> if (inInfo) { meta = 1; tb.setLength(0) }
                    "body" -> {
                        inBody = true
                        skip = p.getAttributeValue(null, "name") == "notes"
                    }
                    "title" -> if (inBody) heading++
                    "p", "v", "subtitle", "text-author" -> if (inBody && !skip) {
                        inP = true; sb.setLength(0)
                    }
                }
            } else if (ev == XmlPullParser.TEXT) {
                if (inP) sb.append(p.text) else if (meta != 0) tb.append(p.text) else if (binMatch) bin.append(p.text)
            } else if (ev == XmlPullParser.END_TAG) {
                when (p.name) {
                    "first-name" -> if (meta == 2) { first = tb.toString().trim(); meta = 0 }
                    "last-name" -> if (meta == 3) { last = tb.toString().trim(); meta = 0 }
                    "book-title" -> if (meta == 1) { title = tb.toString().trim(); meta = 0 }
                    "author" -> if (inAuthor) {
                        author = "$first $last".trim(); inAuthor = false
                    }
                    "title-info" -> inInfo = false
                    "coverpage" -> inCover = false
                    "binary" -> if (binMatch) {
                        saveCover(bin, coverOut); binMatch = false; bin.setLength(0)
                    }
                    "title" -> if (inBody && heading > 0) heading--
                    "body" -> { inBody = false; skip = false }
                    "p", "v", "subtitle", "text-author" -> if (inP) {
                        val t = ws.replace(sb, " ").trim()
                        if (t.isNotEmpty()) {
                            if (heading > 0) w.write("#")
                            w.write(t)
                            w.write("\n")
                        }
                        inP = false
                    }
                }
            }
            ev = p.next()
        }
        return Pair(title, author)
    }
}

private fun saveCover(b64: CharSequence, out: File) {
    try {
        val bytes = Base64.decode(b64.toString(), Base64.DEFAULT)
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return
        var sample = 1
        while (o.outWidth / (sample * 2) >= 240) sample *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = sample
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2) ?: return
        val w = 160
        val h = (bmp.height * w / bmp.width).coerceAtLeast(1)
        val sc = Bitmap.createScaledBitmap(bmp, w, h, true)
        FileOutputStream(out).use { sc.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    } catch (e: Throwable) {
        out.delete()
    }
}

object Covers {
    private val cache = LruCache<String, Bitmap>(40)
    fun get(c: Context, id: String): Bitmap? {
        cache.get(id)?.let { return it }
        val f = Store.cover(c, id)
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        cache.put(id, b)
        return b
    }
}

private fun openReader(input: InputStream): Reader {
    val bis = BufferedInputStream(input, 65536)
    bis.mark(65536)
    val head = ByteArray(65536)
    var n = 0
    while (n < head.size) {
        val r = bis.read(head, n, head.size - n)
        if (r < 0) break
        n += r
    }
    bis.reset()
    var bom = 0
    if (n >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) bom = 3
    val decl = String(head, 0, minOf(n, 200), Charsets.ISO_8859_1)
    val m = Regex("encoding\\s*=\\s*[\"']([^\"']+)[\"']").find(decl)
    var cs: Charset = try {
        Charset.forName(m?.groupValues?.get(1) ?: "UTF-8")
    } catch (e: Exception) {
        Charsets.UTF_8
    }
    if (cs == Charsets.UTF_8) {
        val dec = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val res = dec.decode(ByteBuffer.wrap(head, bom, n - bom), CharBuffer.allocate(n + 1), false)
        if (res.isError) cs = Charset.forName("windows-1251")
    }
    if (bom > 0) bis.skip(bom.toLong())
    return InputStreamReader(bis, cs)
}
