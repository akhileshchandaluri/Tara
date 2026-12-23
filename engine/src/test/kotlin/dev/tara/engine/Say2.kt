package dev.tara.engine

import java.io.File

/** Like [Say1], but on a phone with the apps of a file, and every sentence follows the one before. Not part of the tests. */
object Say2 {
    @JvmStatic fun main(a: Array<String>) {
        val apps = File(a[1]).readLines().filter { "=" in it }.map { it.split('=').let { (l, i) -> AppName(l.trim(), i.trim()) } }
        val r = Reader(Lexicon.of(apps, Phone.people, emptyList()), { Phone.now }); var last: Act? = null
        for (x in File(a[0]).readLines().filter { it.isNotBlank() }) { val alone = r.read(x); val g = r.read(x, last); println("  $x -> ${if (g.gap != null) "asks: ${g.gap!!.ask}" else g.acts.joinToString().take(150)}${if (g.sure) "" else "  (unsure)"}${if (alone.acts != g.acts) "   [alone: ${alone.acts.joinToString().take(80)}]" else ""}"); last = g.acts.lastOrNull() ?: last }
    }
}
