package com.simple.reader

import android.content.Context
import android.net.Uri
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.Reader
import java.io.Writer
import java.io.ByteArrayInputStream
import java.io.FileOutputStream

object Formats {
    private val ws = Regex("\\s+")
    private val known = setOf("zip", "fb2", "epub", "txt", "html", "htm", "xhtml", "docx", "md",
        "pdf", "jpg", "jpeg", "png", "webp")
    private val unsupported = setOf("pdf", "doc", "mobi", "azw", "azw3", "djvu", "djv", "rtf", "chm", "prc", "odt")
    private val blockTags = hashSetOf(
        "p", "div", "br", "li", "tr", "table", "ul", "ol", "dd", "dt", "blockquote", "section",
        "article", "header", "footer", "aside", "pre", "hr", "figure", "figcaption", "center",
        "h1", "h2", "h3", "h4", "h5", "h6"
    )

    fun baseName(context: Context, name: String): String {
        var n = name
        while (true) {
            val i = n.lastIndexOf('.')
            if (i <= 0 || n.substring(i + 1).lowercase() !in known) break
            n = n.substring(0, i)
        }
        return if (n.isBlank()) context.getString(R.string.untitled) else n
    }

    fun convert(context: Context, f: File, name: String, w: Writer, cov: File): Pair<String, String> {
        val ext = name.substringAfterLast('.', "").lowercase()
        val head = ByteArray(4)
        FileInputStream(f).use { it.read(head) }
        if (head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()) return convertZip(context, f, w, cov)
        if (head[0] == 0x25.toByte() && head[1] == 0x50.toByte() && head[2] == 0x44.toByte()) {
            throw IllegalArgumentException(context.getString(R.string.unsupported_format, "pdf"))
        }
        if (ext in unsupported) throw IllegalArgumentException(context.getString(R.string.unsupported_format, ext))
        val kind = when (ext) {
            "fb2" -> "fb2"
            "html", "htm", "xhtml" -> "html"
            "txt", "md" -> if (ext == "md") "md" else "txt"
            else -> sniff(f)
        }
        return when (kind) {
            "fb2" -> FileInputStream(f).use { parseFb2(it, w, cov) }
            "html" -> {
                FileInputStream(f).use { input -> openReader(input, true).use { extractHtml(it, w) } }
                Pair("", "")
            }
            else -> txt(f, w, kind == "md")
        }
    }

    private fun sniff(f: File): String {
        val s = FileInputStream(f).use {
            val b = ByteArray(4096)
            val k = it.read(b)
            String(b, 0, maxOf(k, 0), Charsets.ISO_8859_1).lowercase()
        }
        return when {
            s.contains("<fictionbook") -> "fb2"
            s.contains("<html") || s.contains("<!doctype html") || s.contains("<body") -> "html"
            else -> "txt"
        }
    }

    // имена внутри архива читаем как ISO-8859-1 (не падает на любой кодировке),
    // поэтому пути из epub приводим к такому же виду
    private fun iso(s: String) = String(s.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)

    private fun convertZip(context: Context, f: File, w: Writer, cov: File): Pair<String, String> {
        var container: ByteArray? = null
        val opfs = HashMap<String, ByteArray>()
        var metadataBytes = 0L
        var book: Pair<String, String>? = null
        ArchiveInput.forBook(FileInputStream(f)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val nm = e.name
                val low = nm.lowercase()
                if (book == null) {
                    when {
                        nm == "word/document.xml" -> book = docx(z, w)
                        low.endsWith(".fb2") -> book = parseFb2(z, w, cov)
                        nm == "META-INF/container.xml" || low.endsWith(".opf") -> {
                            val bytes = z.readLimited(minOf(MIB, 4 * MIB - metadataBytes))
                            metadataBytes += bytes.size
                            if (nm == "META-INF/container.xml") container = bytes else opfs[nm] = bytes
                        }
                    }
                }
                e = z.nextEntry
            }
        }
        book?.let { return it }
        val c = container ?: throw IllegalArgumentException(context.getString(R.string.unsupported_archive))
        return epub(context, f, c, opfs, w, cov)
    }

    private val mdRe = Regex("^(#{1,6})\\s+(.*?)\\s*#*$")
    private val chapA = Regex("^(?:глава|часть|книга|chapter|part|book)\\s+(?:\\d{1,4}|[ivxlc]{1,8}|первая|вторая|третья|четвёртая|четвертая|пятая|шестая|седьмая|восьмая|девятая|десятая|one|two|three|four|five|six|seven|eight|nine|ten)[.:]?$")
    private val chapB = Regex("^(?:глава|часть|книга|chapter|part|book)\\s+(?:\\d{1,4}|[ivxlc]{1,8}|первая|вторая|третья|четвёртая|четвертая|пятая|шестая|седьмая|восьмая|девятая|десятая|one|two|three|four|five|six|seven|eight|nine|ten)\\s*[.:—–-]\\s*\\S.{0,50}$")
    private val chapC = Regex("^(?:пролог|эпилог|предисловие|послесловие|prologue|epilogue|preface|afterword)[.:]?$")

    /** Осторожная проверка: короткая строка вида «Глава 5», «Часть II. Название», «Эпилог». */
    private fun isChapter(t: String): Boolean {
        if (t.length > 70) return false
        val l = t.lowercase()
        return chapA.matches(l) || chapB.matches(l) || chapC.matches(l)
    }

    private fun readTextLine(reader: BufferedReader): String? {
        val line = StringBuilder()
        while (line.length < 8192) {
            when (val c = reader.read()) {
                -1 -> return if (line.isEmpty()) null else line.toString()
                10 -> return line.toString()
                13 -> {
                    reader.mark(1)
                    if (reader.read() != 10) reader.reset()
                    return line.toString()
                }
                else -> line.append(c.toChar())
            }
        }
        reader.mark(2)
        var next = reader.read()
        if (next >= 0 && line.last().isHighSurrogate() && next.toChar().isLowSurrogate()) {
            line.append(next.toChar())
            reader.mark(2)
            next = reader.read()
        }
        if (next == 13) {
            reader.mark(1)
            if (reader.read() != 10) reader.reset()
        } else if (next != 10) reader.reset()
        return line.toString()
    }

    private fun txt(f: File, w: Writer, md: Boolean): Pair<String, String> {
        var blank = 0
        var total = 0
        FileInputStream(f).use { fi ->
            BufferedReader(openReader(fi, false)).use { r ->
                while (total < 3000) {
                    val line = readTextLine(r) ?: break
                    total++
                    if (line.isBlank()) blank++
                }
            }
        }
        val join = total > 0 && blank * 100 / total >= 20
        val sb = StringBuilder()
        fun flush() {
            val t = ws.replace(sb, " ").trim()
            if (t.isNotEmpty()) {
                if (isChapter(t)) w.write("#") else if (t[0] == '#') w.write("\u2003")
                w.write(t)
                w.write("\n")
            }
            sb.setLength(0)
        }
        FileInputStream(f).use { fi ->
            BufferedReader(openReader(fi, false)).use { r ->
                while (true) {
                    val line = readTextLine(r) ?: break
                    val mh = if (md) mdRe.find(line.trim()) else null
                    if (mh != null && mh.groupValues[2].isNotBlank()) {
                        flush()
                        w.write("#".repeat(mh.groupValues[1].length.coerceAtMost(3)))
                        w.write(ws.replace(mh.groupValues[2], " ").trim())
                        w.write("\n")
                    } else if (join) {
                        if (line.isBlank()) flush() else {
                            if (sb.isNotEmpty()) sb.append(' ')
                            sb.append(line)
                            if (sb.length >= 8192) flush()
                        }
                    } else {
                        sb.append(line)
                        flush()
                    }
                }
                flush()
            }
        }
        return Pair("", "")
    }

    private fun xml(input: InputStream): XmlPullParser {
        val p = XmlPullParserFactory.newInstance().newPullParser()
        p.setInput(openReader(input, true))
        return p
    }

    private fun resolve(dir: String, href: String): String {
        val h = Uri.decode(href.substringBefore('#'))
        val parts = ArrayList<String>()
        if (dir.isNotEmpty()) parts.addAll(dir.split('/'))
        for (seg in h.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun epub(
        context: Context, f: File, container: ByteArray, opfs: Map<String, ByteArray>, w: Writer, cov: File
    ): Pair<String, String> {
        var opfPath = ""
        val cp0 = xml(ByteArrayInputStream(container))
        var ev0 = cp0.eventType
        while (ev0 != XmlPullParser.END_DOCUMENT) {
            if (ev0 == XmlPullParser.START_TAG && cp0.name.endsWith("rootfile") && opfPath.isEmpty()) {
                opfPath = cp0.getAttributeValue(null, "full-path") ?: ""
            }
            ev0 = cp0.next()
        }
        val opfBytes = opfs[opfPath] ?: opfs[iso(opfPath)] ?: opfs.values.firstOrNull()
            ?: throw IllegalArgumentException(context.getString(R.string.epub_missing_opf))
        val dir = opfPath.substringBeforeLast('/', "")
        val manifest = HashMap<String, Array<String>>()
        val spine = ArrayList<String>()
        var title = ""
        var author = ""
        var coverId = ""
        val p = xml(ByteArrayInputStream(opfBytes))
        var cur = 0
        val tb = StringBuilder()
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                val nm = p.name
                if (nm == "item") {
                    manifest[p.getAttributeValue(null, "id") ?: ""] = arrayOf(
                        p.getAttributeValue(null, "href") ?: "",
                        p.getAttributeValue(null, "properties") ?: ""
                    )
                } else if (nm == "itemref") {
                    spine.add(p.getAttributeValue(null, "idref") ?: "")
                } else if (nm == "meta" && p.getAttributeValue(null, "name") == "cover") {
                    coverId = p.getAttributeValue(null, "content") ?: ""
                } else if ((nm == "dc:title" || nm == "title") && title.isEmpty()) {
                    cur = 1
                    tb.setLength(0)
                } else if ((nm == "dc:creator" || nm == "creator") && author.isEmpty()) {
                    cur = 2
                    tb.setLength(0)
                }
            } else if (ev == XmlPullParser.TEXT) {
                if (cur != 0) tb.append(p.text)
            } else if (ev == XmlPullParser.END_TAG) {
                val nm = p.name
                if (cur == 1 && (nm == "dc:title" || nm == "title")) {
                    title = tb.toString().trim()
                    cur = 0
                } else if (cur == 2 && (nm == "dc:creator" || nm == "creator")) {
                    author = tb.toString().trim()
                    cur = 0
                }
            }
            ev = p.next()
        }
        var cp: String? = manifest[coverId]?.get(0)
        if (cp == null) {
            for ((_, v) in manifest) {
                if (v[1].contains("cover-image")) {
                    cp = v[0]
                    break
                }
            }
        }
        val coverPath = cp?.let { resolve(dir, it) }
        val encodedCoverPath = coverPath?.let(::iso)
        val order = ArrayList<String>()
        for (idref in spine) {
            val href = manifest[idref]?.get(0) ?: continue
            order.add(resolve(dir, href))
        }
        val want = HashMap<String, String>()
        for (path in order) {
            want[iso(path)] = path
            want[path] = path
        }
        val chapters = HashMap<String, File>()
        try {
            ArchiveInput.forBook(FileInputStream(f)).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    val nm = e.name
                    val path = want[nm]
                    if (path != null && path !in chapters) {
                        val parent = checkNotNull(f.parentFile)
                        val chapter = File.createTempFile("epub_", ".html", parent)
                        chapters[path] = chapter
                        BoundedOutput(FileOutputStream(chapter), 64 * MIB, parent).use { z.copyTo(it, 65536) }
                    } else if (nm == coverPath || nm == encodedCoverPath) {
                        saveCoverBytes(z.readLimited(8 * MIB), cov)
                    }
                    e = z.nextEntry
                }
            }
            for (nm in order) {
                chapters[nm]?.inputStream()?.use { input -> openReader(input, true).use { extractHtml(it, w) } }
            }
        } finally {
            chapters.values.forEach { it.delete() }
        }
        return Pair(title, author)
    }

    private fun docx(z: InputStream, w: Writer): Pair<String, String> {
        val p = xml(BoundedInput(z, MAX_XML_BYTES))
        val sb = StringBuilder()
        var inT = false
        var heading = 0
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "w:p" -> {
                        sb.setLength(0)
                        heading = 0
                    }
                    "w:pStyle" -> {
                        val v = (p.getAttributeValue(null, "w:val") ?: "").lowercase()
                        if (v == "title") heading = 1
                        else if (v.startsWith("heading")) {
                            heading = (v.removePrefix("heading").trim().takeWhile { it.isDigit() }.toIntOrNull() ?: 1).coerceIn(1, 3)
                        }
                    }
                    "w:t" -> inT = true
                    "w:tab", "w:br" -> sb.append(' ')
                }
            } else if (ev == XmlPullParser.TEXT) {
                if (inT) {
                    sb.append(p.text)
                    if (sb.length > 4 * MIB) throw ImportLimitException()
                }
            } else if (ev == XmlPullParser.END_TAG) {
                when (p.name) {
                    "w:t" -> inT = false
                    "w:p" -> {
                        val t = ws.replace(sb, " ").trim()
                        if (t.isNotEmpty()) {
                            if (heading > 0) w.write("#".repeat(heading))
                            w.write(t)
                            w.write("\n")
                        }
                        sb.setLength(0)
                    }
                }
            }
            ev = p.next()
        }
        return Pair("", "")
    }

    private fun decodeEntity(e: String): String? {
        return when (e) {
            "nbsp" -> " "
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "laquo" -> "«"
            "raquo" -> "»"
            "mdash" -> "—"
            "ndash" -> "–"
            "hellip" -> "…"
            "ldquo" -> "“"
            "rdquo" -> "”"
            "lsquo", "rsquo" -> "’"
            "shy" -> ""
            else -> {
                if (e.startsWith("#") && e.length > 1) {
                    val cp = if (e[1] == 'x' || e[1] == 'X') e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                    if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else null
                } else null
            }
        }
    }

    private fun readTag(input: BufferedReader): String? {
        input.mark(3)
        if (input.read() == '!'.code && input.read() == '-'.code && input.read() == '-'.code) {
            var dashes = 0
            while (true) {
                when (input.read()) {
                    -1 -> return null
                    '-'.code -> dashes = minOf(dashes + 1, 2)
                    '>'.code -> if (dashes == 2) return "" else dashes = 0
                    else -> dashes = 0
                }
            }
        }
        input.reset()
        val tag = StringBuilder()
        var quote = 0
        var last = 0
        while (true) {
            val c = input.read()
            if (c == -1) return null
            if (c == '>'.code && quote == 0) break
            if (c == quote) quote = 0
            else if (quote == 0 && (c == '"'.code || c == '\''.code)) quote = c
            if (tag.length < 512) tag.append(c.toChar())
            if (!c.toChar().isWhitespace()) last = c
        }
        if (last == '/'.code && tag.lastOrNull() != '/') tag.append('/')
        return tag.toString()
    }

    private fun readEntity(input: BufferedReader): String? {
        input.mark(10)
        val entity = StringBuilder()
        repeat(10) {
            val c = input.read()
            if (c == ';'.code) {
                val value = decodeEntity(entity.toString())
                if (value != null) return value
            }
            if (c < 0 || !c.toChar().isLetterOrDigit() && c != '#'.code) {
                input.reset()
                return null
            }
            entity.append(c.toChar())
        }
        input.reset()
        return null
    }

    private fun extractHtml(source: Reader, w: Writer) {
        val input = BufferedReader(source)
        val sb = StringBuilder()
        var headLv = 0
        var skip = 0
        fun flush() {
            val t = ws.replace(sb, " ").trim()
            if (t.isNotEmpty()) {
                if (headLv > 0) w.write("#".repeat(headLv))
                w.write(t)
                w.write("\n")
            }
            sb.setLength(0)
        }
        while (true) {
            val next = input.read()
            if (next == -1) break
            val ch = next.toChar()
            if (ch == '<') {
                var tag = readTag(input) ?: break
                if (tag.isEmpty() || tag[0] == '!' || tag[0] == '?') continue
                val closing = tag[0] == '/'
                if (closing) tag = tag.substring(1)
                var k = 0
                while (k < tag.length && !tag[k].isWhitespace() && tag[k] != '/') k++
                val name = tag.substring(0, k).lowercase()
                if (name == "script" || name == "style" || name == "head") {
                    if (closing) {
                        if (skip > 0) skip--
                    } else if (!tag.endsWith("/")) skip++
                    continue
                }
                if (skip == 0 && name in blockTags) {
                    flush()
                    if (name.length == 2 && name[0] == 'h' && name[1] in '1'..'3') headLv = if (closing) 0 else (name[1] - '0')
                }
                continue
            }
            if (skip > 0) continue
            val entity = if (ch == '&') readEntity(input) else null
            if (entity == null) sb.append(ch) else sb.append(entity)
            if (sb.length >= 8192 && !sb.last().isHighSurrogate()) flush()
        }
        flush()
    }
}
