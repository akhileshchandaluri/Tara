package dev.tara.engine

/** Shows what the model in the app and the rules make of sentences, one per line on the way in. Not part of the tests. */
object Peek { @JvmStatic fun main(a: Array<String>) { val w = Weave(Phone.lexicon, Phone.reader); generateSequence(::readLine).filter { it.isNotBlank() }.forEach { l -> val hand = l.startsWith("+"); val s = l.removePrefix("+").trim(); val r = Phone.reader.read(s); println("$s\n   ${w.parts(s).joinToString(" | ")}\n   rules ${r.acts}\n   now   ${w.read(s, r, hand)?.acts}") } } }
