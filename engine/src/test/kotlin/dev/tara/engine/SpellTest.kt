package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpellTest {
    @Test fun losesWhatANamePromisedWhenItBreaksOff() {
        val l = Likely(mapOf("bhavana rao" to 1f, "bhav" to 1f)); fun sum(s: String): Float { var t = l.start; for (c in s) t = l.step(t, c); return l.total(t) }
        assertEquals(10f, sum(" bhavana rao"), .001f); assertEquals(4f, sum(" bhav"), .001f); assertEquals(0f, sum(" bhavani"), .001f); assertEquals(0f, sum(" bhavana"), .001f); assertEquals(8f, sum(" bhav bhav"), .001f); assertEquals(0f, sum(" xbhav"), .001f)
    }

    @Test fun writesNamesTheWayTheyAreWritten() {
        for ((a, b) in listOf("Karthik" to "Carthick", "Bhavana" to "bevana", "Masala" to "mazala", "Kapali" to "capali", "Rohit" to "rohate", "Kesariya" to "casaria", "Swiggy" to "swigi", "Koramangala" to "cormangalle")) assertEquals("$a $b", Likely.bones(a), Likely.bones(b))
        val l = Likely(mapOf("Bhavana" to 1f, "Karthik" to .7f, "AMB Cinemas: Kapali" to 1f, "Masala Dosa" to 1f, "Kiran" to .7f)); fun w(s: String) = l.write(s) { it in setOf("corn", "open", "order", "tell", "and", "a", "at") }
        assertEquals("tell Bhavana I will be late", w("tell Bavana I will be late")); assertEquals("message Karthik.", w("message Carthick.")); assertEquals("a ticket at AMB Cinemas: Kapali", w("a ticket at A MB cinemas Capali")); assertEquals("order Masala Dosa now", w("order mazala doza now"))
        // What is written right stays as it was said, and ordinary words aren't bent into names.
        assertEquals("tell bhavana hi", w("tell bhavana hi")); assertEquals("order corn", w("order corn")); assertEquals("open the box", w("open the box"))
    }

    @Test fun knowsHowPeopleTalkToAPhone() {
        val h = Usual.own!!; assertTrue(h.gain("on", "the", "torch") > h.gain("on", "the", "church") + 3); assertTrue(h.gain("", Usual.BEGIN, "turn") > h.gain("", Usual.BEGIN, "ten")); assertEquals(0f, h.gain("a", "b", "xylophonist"), 0f)
    }

    @Test fun drawsTheSamePictureHoweverTheSoundArrives() {
        val r = java.util.Random(3); val s = ShortArray(16_000) { (Math.sin(it * .07) * 9000 + r.nextGaussian() * 500).toInt().toShort() }
        val whole = Mel().also { it.add(s) }.picture(0, 110); val m = Mel(); var i = 0; while (i < s.size) { val n = minOf(320, s.size - i); m.add(s.copyOfRange(i, i + n)); i += n; if (i % 4800 == 0) m.picture(0, 100) }
        val parts = m.picture(0, 110); assertEquals(whole.size, parts.size); for (k in whole.indices) assertEquals("$k", whole[k], parts[k], 1e-4f)
        // Beyond the end it is silent.
        assertEquals(-15.94f, parts[109 * 80], .01f)
    }
}
