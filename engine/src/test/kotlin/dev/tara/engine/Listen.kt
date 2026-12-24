package dev.tara.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Makes words of what the speech model heard in recordings, and counts how many are right and how often she would do the
 * right thing. For measuring on a computer: Listen folder tokens.txt [pull] [show]
 */
object Listen {
    class Said(val text: String, val screen: List<String>)
    private val digits = "zero one two three four five six seven eight nine ten eleven twelve".split(' ').withIndex().associate { it.value to "${it.index}" }
    private fun words(s: String) = Names.plain(s.replace("'", "").replace('-', ' ')).split(' ').filter { it.isNotEmpty() }.map { digits[it] ?: it }
    fun wrong(ref: String, hyp: String): Pair<Int, Int> {
        // "Book my show" and "BookMyShow" are the same thing said.
        val r = words(ref); val h = words(hyp); if (r.joinToString("") == h.joinToString("")) return 0 to r.size
        var d = IntArray(h.size + 1) { it }; for (i in 1..r.size) { val p = d; d = IntArray(h.size + 1); d[0] = i; for (j in 1..h.size) d[j] = minOf(p[j] + 1, d[j - 1] + 1, p[j - 1] + if (r[i - 1] == h[j - 1]) 0 else 1) }
        return d[h.size] to r.size
    }
    /** What she would do for a sentence, so far as the wording doesn't matter. */
    fun does(s: String) = Phone.reader.read(s).let { r -> r.gap?.ask ?: r.acts.joinToString { if (it is Act.Ask || it is Act.Job) Names.plain(it.toString()).replace(" ", "") else Names.plain(it.toString()).replace(" ", "") } }

    @JvmStatic fun main(a: Array<String>) {
        val dir = File(a[0]); val o = a.drop(1).associate { it.substringBefore('=') to it.substringAfter('=') }; val pull = o["pull"]?.toFloat() ?: Spell.PULL; val lean = o["lean"]?.toFloat() ?: Spell.LEAN; val width = o["width"]?.toInt() ?: 8; val show = o["show"]; val step = o["step"]?.toInt() ?: 1
        val says = File(dir, "says.txt").readLines().filter { it.isNotBlank() }.map { l -> Said(l.substringBefore(" =>"), l.substringAfter("=>").split('|').map { it.trim() }.filter { it.isNotEmpty() }) }
        val joint = Joint.own!!; val reader = Phone.reader; val total = java.util.TreeMap<String, IntArray>(); var time = 0L; var n = 0
        // Always known: her owner's apps and people.
        val known = Places.known.associateWith { .35f } + Phone.apps.associate { it.label to .7f } + Phone.people.associate { it.name to .7f }
        val second = File(dir, "other.tsv").takeIf { it.exists() }?.readLines()?.associate { it.substringBefore('\t') to it.substringAfter('\t') }.orEmpty()
        val ears = (o["ears"] ?: "0").split(',')
        for (f in File(dir, "inner${ears[0]}").listFiles()!!.sortedBy { it.name }) {
            val i = f.name.take(3).toInt(); if (i % step != 0) continue; val cond = f.name.substringAfterLast('.'); val at = System.nanoTime()
            val names = if (pull > 0) Likely(known + says[i].screen.associateWith { 1f }) else Likely.NOTHING
            val all = ears.map { e -> val b = ByteBuffer.wrap(File(dir, "inner$e/${f.name}").readBytes()).order(ByteOrder.LITTLE_ENDIAN); val t = b.getInt(); val h = FloatArray(t * joint.wide) { half(b.getShort()) }; val s = Spell(joint, names, if (lean > 0) Usual.own else null, width, pull, lean); s.hear(h, t); s.guesses(12).let { g -> val x = second[f.name]; if (o["best"] != "2" || x == null || g.any { Names.plain(it.text) == Names.plain(x) }) g else (g + s.check(h, t, listOf(x))).sortedByDescending { it.score } } }
            val g = Spell.agree(all).take(7); time += System.nanoTime() - at; n++
            val best = if (o["best"] != null) Overheard.best(g, reader, null, says[i].screen, if (o["best"] == "2") listOfNotNull(second[f.name]) else emptyList()) else g.first().text; val (e, w) = wrong(says[i].text, best); val same = does(says[i].text) == does(best)
            val q = total.getOrPut(cond) { IntArray(6) }; q[0] += e; q[1] += w; if (e == 0) q[2]++; if (same) q[3]++; q[4]++; if (g.any { wrong(says[i].text, it.text).first == 0 }) q[5]++
            if (e > 0 && cond == show) println("${if (same) "  " else "x "}${says[i].text}  ->  ${g.take(3).joinToString(" | ") { it.text }}")
        }
        println("pull $pull lean $lean width $width: " + total.entries.joinToString("; ") { (c, q) -> "%s %.1f%% wrong, %d perfect (%d among the guesses), %d right thing of %d".format(java.util.Locale.ROOT, c, 100.0 * q[0] / q[1], q[2], q[5], q[3], q[4]) } + "; %.0f ms each".format(java.util.Locale.ROOT, time / 1e6 / n))
    }
    private fun half(s: Short): Float { val b = s.toInt() and 0xffff; val e = b shr 10 and 31; val m = b and 1023; val v = if (e == 0) m / 1024f * Math.scalb(1f, -14) else (1 + m / 1024f) * Math.scalb(1f, e - 15); return if (b shr 15 == 1) -v else v }
}
