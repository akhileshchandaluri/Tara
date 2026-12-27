package dev.tara.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What becomes of a sentence when somebody says a word of it once more. The mistakes are real: every sentence was spoken and heard, and so was the word that came
 * after it, in the same voice. Either the sentence had been heard wrong, and the word is the one that was meant. Or it had been heard well, and the word is there
 * already. Or the word is a stranger's, out of another sentence. For measuring on a computer: Mending EAR_FOLDER [dump|show] [step=4 from=0]
 */
object Mending {
    private val KINDS = listOf("let pass", "right", "wrong", "asks well", "asks in vain")
    private fun half(h: Short): Float { val b = h.toInt(); val e = b shr 10 and 31; val m = b and 1023; val v = if (e == 0) m / 16777216f else java.lang.Float.intBitsToFloat((e + 112 shl 23) or (m shl 13)); return if (b < 0) -v else v }
    private fun words(s: String) = Names.plain(s.replace("'", "").replace('-', ' ')).split(' ').filter { it.isNotEmpty() }
    private fun one(s: String) = words(s).joinToString("")
    private val joint = Joint.own!!; private val known = Places.known.associateWith { .35f } + Phone.apps.associate { it.label to .7f } + Phone.people.associate { it.name to .7f }
    /** One recording, as her ear has it. */
    private class Heard(f: File, screen: List<String>) {
        private val t: Int; private val h: FloatArray; private val s: Spell; val all: List<Guess>
        init { val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN); t = b.getInt(); h = FloatArray(t * joint.wide) { half(b.getShort()) }; s = Spell(joint, Likely(known + screen.associateWith { 1f }), Usual.own); s.hear(h, t); all = s.guesses(12) }
        fun fits(l: List<String>): List<Float?> = l.map { q -> s.check(h, t, listOf(q)).firstOrNull()?.score }
    }

    @JvmStatic fun main(a: Array<String>) {
        val ear = File(a[0]); val step = a.firstOrNull { it.startsWith("step=") }?.substringAfter('=')?.toInt() ?: 1; val from = a.firstOrNull { it.startsWith("from=") }?.substringAfter('=')?.toInt() ?: 0; val dump = "dump" in a; val show = "show" in a
        val n = java.util.TreeMap<String, IntArray>(); var ms = 0L; var many = 0; var c = 0
        for (set in listOf("set", "set2")) {
            val says = File(ear, "$set/says.txt").readLines().filter { it.isNotBlank() }; val files = File(ear, "$set/inner0").listFiles()!!.sortedBy { it.name }; val again = File(ear, "again").listFiles()!!.filter { it.name.startsWith(set + "_") || it.name.startsWith(set + "same_") }.sortedBy { it.name }
            for (w in again) {
                if (c++ % step != from) continue; val k = w.name.substringAfter('_').toInt(); val f = files[k]; val line = says[f.name.take(3).toInt()]; val said = line.substringBefore(" =>"); val screen = line.substringAfter("=>").split('|').map { it.trim() }.filter { it.isNotEmpty() }
                val old = Heard(f, screen); val best = Overheard.best(old.all.take(7), Phone.reader, null, screen); val want = Phone.reader.read(said).acts.map(Mend::key); val wish = Mend.Wish(best, old.all.map { it.text }.filter { Names.plain(it) != Names.plain(best) }, listOf(Phone.reader.read(best).acts))
                fun right(t: String) = one(t) == one(said) || Phone.reader.read(t).acts.map(Mend::key) == want
                for (stranger in listOf(false, true)) {
                    val g = if (stranger) again[(again.indexOf(w) * 7 + 13) % again.size] else w; if (stranger && (g.name.substringAfter('_') == w.name.substringAfter('_'))) continue
                    val new = Heard(g, screen); val now = new.all.map { it.text }.distinctBy { Names.plain(it) }.filter { words(it).isNotEmpty() }.take(6); if (now.isEmpty()) continue
                    val what = if (stranger) "stranger" else if (!right(best)) "heard wrong" else if (Mend.guessed(wish)) "heard well, but guessed" else "heard well, and sure"; val sound = Mend.Sound(old::fits, new::fits)
                    if (dump) {
                        val l = Mend.tries(now, wish).let { x -> x.filter { !it.same }.take(16) + x.filter { it.same } }; if (l.isEmpty()) continue; for (t in l) t.sense = Mend.sense(Phone.reader.read(t.text)); Mend.listen(l, now, sound); val b4 = Mend.sense(Phone.reader.read(best)); val own = Mend.sense(Phone.reader.read(now[0]))
                        for (t in l) println("#$set${w.name}${if (stranger) "s" else ""}\t$what\t${if (!stranger && right(t.text)) 1 else 0}\t${t.each().joinToString("\t") { "%.3f".format(java.util.Locale.ROOT, it) }}\t$b4\t$own\t${words(now[0]).size}\t${now[0]}\t$best\t${t.word}\t${t.text}")
                        continue
                    }
                    val at = System.nanoTime(); val x = Mend.of(now, wish, 3000, { Phone.reader.read(it) }, sound, knows = Phone.lexicon::knows); ms += System.nanoTime() - at; many++; val q = n.getOrPut(what) { IntArray(KINDS.size) }
                    val k = if (stranger) (if (x == null) 0 else if (x is Mend.Said.Unsure) 4 else 2) else when (x) { null -> if (right(now[0])) 1 else 0; is Mend.Said.Again -> if (right(x.text)) 1 else 2; is Mend.Said.Unsure -> if (x.texts.any(::right)) 3 else 4; else -> 4 }; q[k]++
                    if (show) println("$what, ${KINDS[k]}: “$said”  heard “$best”  then “${now[0]}”  ->  $x")
                }
            }
        }
        if (!dump) { n.forEach { (k, q) -> println("= $k\t${q.joinToString("\t")}") }; println("${"%.1f".format(ms / 1e6 / maxOf(1, many))} ms each") }
    }
}
