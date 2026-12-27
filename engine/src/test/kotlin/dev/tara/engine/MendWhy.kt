package dev.tara.engine

/** Shows every place she considers for a word that was said again, and what speaks for it: MendWhy "before" "now". */
object MendWhy { @JvmStatic fun main(a: Array<String>) { for (t in Mend.tries(listOf(a[1]), Mend.Wish(a[0])).take(9)) { t.sense = Mend.sense(Phone.reader.read(t.text)); println("%6.2f  far %.2f usual %.1f more %d into %s small %s odd %s sense %.1f %s  %s".format(t.worth(Mend.LETTERS), t.far, t.usual, t.more, t.into, t.small, t.odd, t.sense, if (t.same) "the same word" else "", t.text)) } } }
