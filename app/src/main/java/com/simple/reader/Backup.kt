package com.simple.reader

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Резервная копия: один zip (книги, обложки, индекс, прогресс, закладки, настройки) в месте, которое выбирает пользователь. */
object Backup {
    private val nameRe = Regex("^\\d+\\.(txt|jpg|pdf|img)$")
    private val bookTypes = mapOf("p" to "i", "o" to "i", "pct" to "i", "t" to "l", "lo" to "l", "bm" to "s")
    private val settingTypes = mapOf("size" to "f", "warm" to "f", "bright" to "f", "dark" to "b",
        "anim" to "b", "sort" to "i", "t_all" to "l", "vertical" to "b")
    private const val INDEX_LIMIT = 2 * MIB
    private const val PREFS_LIMIT = 4 * MIB

    fun export(c: Context, uri: Uri) {
        val books = Store.list(c)
        val index = Store.toJson(books).toByteArray(Charsets.UTF_8)
        val files = books.flatMap { listOf(Store.file(c, it.id, it.format), Store.cover(c, it.id)).filter(File::isFile) }
        val preferences = JSONArray()
        for ((key, value) in c.getSharedPreferences("r", 0).all) {
            val type = when (value) {
                is Int -> "i"
                is Long -> "l"
                is Float -> "f"
                is Boolean -> "b"
                is String -> "s"
                else -> continue
            }
            preferences.put(JSONObject().put("k", key).put("t", type).put("v", value))
        }
        val saved = preferences.toString().toByteArray(Charsets.UTF_8)
        if (index.size > INDEX_LIMIT || saved.size > PREFS_LIMIT || files.size + 2 > MAX_ARCHIVE_ENTRIES ||
            files.any { it.length() > MAX_ENTRY_BYTES } ||
            files.sumOf { it.length() } + index.size + saved.size > MAX_ARCHIVE_BYTES
        ) throw ImportLimitException()
        val out = c.contentResolver.openOutputStream(uri)
            ?: throw IllegalArgumentException(c.getString(R.string.file_create_failed))
        ZipOutputStream(BufferedOutputStream(out, 65536)).use { z ->
            z.putNextEntry(ZipEntry("index.json"))
            z.write(index)
            z.closeEntry()
            for (file in files) {
                z.putNextEntry(ZipEntry(file.name))
                FileInputStream(file).use { it.copyTo(z, 65536) }
                z.closeEntry()
            }
            z.putNextEntry(ZipEntry("prefs.json"))
            z.write(saved)
            z.closeEntry()
        }
    }

    /** Добавляет книги из копии к библиотеке (уже имеющиеся не трогает). Возвращает число добавленных. */
    fun restore(c: Context, uri: Uri): Int {
        val stage = File(c.cacheDir, "restore_${java.util.UUID.randomUUID()}")
        check(stage.mkdir())
        try {
            val existing = Store.list(c).map { it.id }.toHashSet()
            val ins = c.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException(c.getString(R.string.file_open_failed))
            val names = HashSet<String>()
            var index: ByteArray? = null
            var preferences: ByteArray? = null
            ArchiveInput(ins).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    when {
                        name == "index.json" && names.add(name) -> index = zip.readLimited(INDEX_LIMIT)
                        name == "prefs.json" && names.add(name) -> preferences = zip.readLimited(PREFS_LIMIT)
                        nameRe.matches(name) && name.substringBefore('.') !in existing && names.add(name) -> {
                            BoundedOutput(FileOutputStream(File(stage, name)), MAX_ENTRY_BYTES, stage)
                                .use { zip.copyTo(it, 65536) }
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            val bytes = index ?: throw IllegalArgumentException(c.getString(R.string.invalid_backup))
            val books = Store.parse(bytes.toString(Charsets.UTF_8))
                .filter { "${it.id}.${it.format.extension}" in names }
                .distinctBy { it.id }
            val saved = preferences?.let { JSONArray(it.toString(Charsets.UTF_8)) } ?: JSONArray()
            return synchronized(Store) {
                val before = Store.list(c)
                val have = before.map { it.id }.toHashSet()
                val add = books.filterNot { it.id in have }
                val ids = add.map { it.id }.toHashSet()
                val editor = c.getSharedPreferences("r", 0).edit()
                for (i in 0 until saved.length()) {
                    val value = saved.getJSONObject(i)
                    val key = value.getString("k")
                    val type = if (key.substringAfter('_') in ids) bookTypes[key.substringBefore('_')]
                    else if (before.isEmpty()) settingTypes[key] else null
                    if (type != value.getString("t")) continue
                    when (type) {
                        "i" -> editor.putInt(key, value.getInt("v"))
                        "l" -> editor.putLong(key, value.getLong("v"))
                        "f" -> editor.putFloat(key, value.getDouble("v").toFloat())
                        "b" -> editor.putBoolean(key, value.getBoolean("v"))
                        "s" -> editor.putString(key, value.getString("v"))
                    }
                }
                val published = ArrayList<File>()
                try {
                    for (book in add) {
                        for (target in listOf(Store.file(c, book.id, book.format), Store.cover(c, book.id))) {
                            val source = File(stage, target.name)
                            if (!source.exists()) continue
                            if (target.exists() || !source.renameTo(target)) throw java.io.IOException(target.name)
                            published.add(target)
                        }
                    }
                    Store.merge(c, add)
                } catch (e: Exception) {
                    published.forEach { it.delete() }
                    throw e
                }
                editor.apply()
                add.size
            }
        } finally {
            stage.deleteRecursively()
        }
    }
}
