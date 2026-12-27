package dev.tara.engine

/** Prints everything she could take the sentences in a file for, the likeliest first. For looking at by hand. */
object Mean {
    fun show(a: Act): String = when (a) { is Act.Job -> "work in ${a.app ?: "the open app"}: “${a.goal}”" + (if (a.or != null) " (or ${show(a.or!!)})" else ""); is Act.Search -> "search ${a.site.label} for “${a.query}”"; is Act.Play -> "play “${a.query}” on ${a.site?.label ?: "the music app"}"; is Act.Open -> "open ${a.app}${if (a.id == null) " (nobody knows it)" else ""}"; is Act.Game -> "the game ${a.name}${a.id?.let { " in $it" } ?: ""}"; else -> a.toString().take(70) }
    @JvmStatic fun main(a: Array<String>) {
        val m = Meanings(Phone.lexicon, Phone.reader, Weave(Phone.lexicon, Phone.reader))
        java.io.File(a[0]).readLines().filter { it.isNotBlank() }.forEach { s -> val r = Phone.reader.read(s); println("$s\n   first: ${r.gap?.ask ?: r.acts.joinToString(" + ", transform = ::show)}"); m.of(s, listOf(r.acts)).take(5).forEachIndexed { i, x -> println("   ${i + 2}. ${x.acts.joinToString(" + ", transform = ::show)}") } }
    }
}
