package com.simple.reader

import android.content.SharedPreferences

internal object LibrarySort {
    /** Возвращает отсортированную копию; сами книги и их id не меняются. Книги без даты/автора идут в конце. */
    fun sorted(src: List<Book>, prefs: SharedPreferences): List<Book> {
        val mode = prefs.getInt("sort", 2)
        val coll = java.text.Collator.getInstance(java.util.Locale("ru"))
        coll.strength = java.text.Collator.PRIMARY
        fun key(s: String) = s.trim().trimStart { !it.isLetterOrDigit() }.lowercase()
        val byTitle = Comparator<Book> { a, b -> coll.compare(key(a.title), key(b.title)) }
        fun opened(b: Book) = prefs.getLong("lo_" + b.id, 0L)
        val cmp: Comparator<Book> = when (mode) {
            0 -> byTitle
            1 -> Comparator<Book> { a, b ->
                val ka = key(a.author)
                val kb = key(b.author)
                if (ka.isEmpty() != kb.isEmpty()) { if (ka.isEmpty()) 1 else -1 }
                else if (ka.isEmpty()) 0
                else coll.compare(ka, kb)
            }.then(byTitle)
            2 -> Comparator<Book> { a, b -> b.added.compareTo(a.added) }
            3 -> Comparator<Book> { a, b -> a.added.compareTo(b.added) }
            4 -> Comparator<Book> { a, b ->
                val x = opened(a)
                val y = opened(b)
                if ((x == 0L) != (y == 0L)) { if (x == 0L) 1 else -1 } else y.compareTo(x)
            }
            else -> Comparator<Book> { a, b ->
                val x = opened(a)
                val y = opened(b)
                if ((x == 0L) != (y == 0L)) { if (x == 0L) 1 else -1 } else x.compareTo(y)
            }
        }
        return src.sortedWith(cmp)
    }
}
