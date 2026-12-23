package dev.tara.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SpeedTest {
    private val rows = javaClass.getResource("/phrases.txt")!!.readText().lines().filter { it.contains(" => ") }.map { it.substringBefore(" => ") }

    /** The reading appears while the person types, so it has to beat one 120 Hz frame with room to spare. */
    @Test fun readsFasterThanAFrame() {
        repeat(3) { rows.forEach { Phone.reader.read(it) } }
        val took = rows.map { s -> val a = System.nanoTime(); Phone.reader.read(s); (System.nanoTime() - a) / 1e6 to s }.sortedBy { it.first }
        val p50 = took[took.size / 2].first
        val p95 = took[took.size * 95 / 100].first
        println("Reading ${rows.size} phrases: median %.2f ms, p95 %.2f ms, worst %.2f ms (%s)".format(p50, p95, took.last().first, took.last().second))
        assertTrue("p95 is $p95 ms", p95 < 8)
    }

    @Test fun longAndStrangeTextStaysQuick() {
        val r = Random(7)
        val words = rows.flatMap { it.split(' ') }
        val texts = List(60) { List(r.nextInt(30, 180)) { words[r.nextInt(words.size)] }.joinToString(" ") } +
            listOf("remind me to ".repeat(80), "and ".repeat(200), "at 5 pm ".repeat(100), "call amma and ".repeat(60), "((((".repeat(200), "1 ".repeat(500), "a".repeat(1200), "text rahul " + "hello there my friend, ".repeat(45), "\u0000\u200b\uFFFF")
        for (s in texts) {
            val a = System.nanoTime()
            Phone.reader.read(s)
            val ms = (System.nanoTime() - a) / 1e6
            assertTrue("%.0f ms for %s".format(ms, s.take(60)), ms < 400)
        }
    }

    @Test fun randomTextNeverCrashes() {
        val r = Random(11)
        val pieces = rows.flatMap { it.split(' ') } + listOf("₹", "%", "\"", "'", "’", "।", "🙂", "\n", "\t", "٣", "½", "²", "@", "#", "{item}", "null", "-", "--", "''", ".", "..", ":", "1:2:3:4", "99999999999999999999", "0", "-1", "1e9", "NaN")
        repeat(4000) {
            val s = List(r.nextInt(1, 9)) { pieces[r.nextInt(pieces.size)] }.joinToString(if (r.nextInt(8) == 0) "" else " ")
            try { val got = Phone.reader.read(s, if (r.nextBoolean()) Act.Timer(60) else null); got.acts.forEach { Say.plan(it, Phone.now); Say.line(it) } }
            catch (e: Throwable) { throw AssertionError("Crashed on \"$s\"", e) }
        }
    }
}
