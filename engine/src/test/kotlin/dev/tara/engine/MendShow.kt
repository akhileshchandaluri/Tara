package dev.tara.engine

/** Prints what she makes of two sentences right after each other, "before | now" in each line of a file. For looking at by hand. */
object MendShow { @JvmStatic fun main(a: Array<String>) = java.io.File(a[0]).readLines().filter { '|' in it }.forEach { l -> val (b, n) = l.split('|').map { it.trim() }; val r = Phone.reader; val acts = r.read(b).acts; val s = Mend.of(listOf(n), Mend.Wish(b, emptyList(), listOf(acts)), 2500, { r.read(it) }, knows = Phone.lexicon::knows, typed = true)
    val then = (s as? Mend.Said.Again)?.let { x -> if (x.heard) Meanings(Phone.lexicon, r, Weave(Phone.lexicon, r)).of(x.text, listOf(acts)).firstOrNull()?.acts else r.read(x.text).acts }?.joinToString(" + ", transform = Mean::show)
    println("%-46s %-34s %s".format(b, n, when (s) { null -> "a new wish: " + r.read(n).acts.joinToString(" + ", transform = Mean::show).take(60); Mend.Said.Wrong -> "wrong"; is Mend.Said.Unsure -> "asks: " + s.texts.joinToString(" / "); is Mend.Said.Again -> (if (s.heard) "misunderstood" else "misheard: “${s.text}”") + "  ->  ${then ?: "asks"}" })) } }
