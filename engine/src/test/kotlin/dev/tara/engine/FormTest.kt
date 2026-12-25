package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormTest {
    private fun many(n: Int, ok: Boolean, ms: Int, at: Long = 1000) = (1..n).fold(Form()) { f, i -> f.after(ok, ms, at + i) }
    @Test fun keepsTheOrderUntilThereIsAReason() {
        val r = listOf("a", "b", "c"); assertEquals(r, Form.order(r, emptyMap(), 0)); assertEquals(r, Form.order(r, mapOf("a" to many(8, true, 900), "b" to many(8, true, 700)), 2000))
        assertEquals(listOf("b", "a", "c"), Form.order(r, mapOf("a" to many(8, true, 2000), "b" to many(8, true, 700)), 2000)); assertEquals(listOf("b", "c", "a"), Form.order(r, mapOf("a" to many(4, false, 0)), 2000))
        // After a while everyone gets another chance.
        assertEquals(r, Form.order(r, mapOf("a" to many(4, false, 0)), 2000 + 30 * 60_000L)); assertEquals(r, Form.order(r, mapOf("a" to many(8, true, 2000), "b" to many(8, true, 700)), 2000 + 7 * 3_600_000L))
    }
    @Test fun waitsAsLongAsItUsuallyTakes() { assertEquals(4500, Form.patience(null, 4500)); assertEquals(1840, Form.patience(many(6, true, 700), 4500)); assertEquals(1300, Form.patience(many(6, true, 200), 4500)); assertEquals(4500, Form.patience(many(6, true, 5000), 4500)) }
    @Test fun countsHonestly() {
        val rows = List(8) { Tally.Row(0, true, false, 100 + it, false, it % 2 == 0, null, 0, null) } + List(4) { Tally.Row(0, it > 0, false, 4000, true, true, "Show Time", 6, if (it == 0) "No show at 2 pm" else null) } + Tally.Row(0, false, true, 0, false, false, null, 0, "One thing first")
        val t = Tally.of(rows); assertEquals(13, t.all); assertEquals(11, t.worked); assertEquals(1, t.waited); assertEquals(91, t.share); assertEquals(104, t.quick); assertEquals(4000, t.inside); assertEquals("Show Time", t.apps.single().name); assertEquals("No show at 2 pm" to 1, t.trouble.single()); assertTrue(t.taps == 34)
        assertNull(Tally.of(emptyList()).quick); assertEquals(100, Tally.of(emptyList()).share)
    }
}
