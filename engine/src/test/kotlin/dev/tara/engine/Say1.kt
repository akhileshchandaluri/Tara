package dev.tara.engine

import java.io.File

/** Prints what each line of a file would do with the app in front that the last line starting with @ names. Not part of the tests. */
object Say1 {
    @JvmStatic fun main(a: Array<String>) {
        var f: Front? = Front("YouTube", "com.google.android.youtube")
        for (x in File(a[0]).readLines().filter { it.isNotBlank() }) {
            if (x.startsWith("@")) { f = x.drop(1).split('|').takeIf { it.size == 2 }?.let { Front(it[0], it[1]) }; println(x); continue }
            val g = Phone.reader.read(x); val h = g.acts.map { r -> f?.let { Here.fit(r, x, it) } ?: r }
            val m = h.any { it is Act.Job && it.or == null }
            if (m && a.size > 1) continue
            println("  ${if (m) "MODEL " else ""}$x -> ${(if (g.gap != null) "asks: ${g.gap.ask}" else h.joinToString()).take(170)}${if (g.sure) "" else "  (unsure)"}")
        }
    }
}
