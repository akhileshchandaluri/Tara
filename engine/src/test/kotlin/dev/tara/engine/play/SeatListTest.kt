package dev.tara.engine.play

import dev.tara.engine.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeatListTest {
    /** A hall as BookMyShow describes it: 24 seats a row, of which [from] pixels are out of sight on the left. */
    private fun hall(from: Int = 0, wide: Int = 1080, booked: Set<String> = emptySet(), mine: Set<String> = emptySet()): List<Place> {
        val out = ArrayList<Place>(); var y = 610
        for ((kind, price, rows) in listOf(Triple("MAJESTIC", "450.00", "R"), Triple("GRAND", "300.00", "GFED"), Triple("CLASSIC", "200.00", "CBA"))) { for (r in rows) { for (n in 1..24) {
            val l = 85 + (n - 1) * 65 - from; val b = Box(maxOf(l, 0), y, minOf(l + 52, wide), y + 52); if (b.right <= 0 || b.left >= wide || b.right <= b.left) continue
            val id = "$r$n"; SeatList.read("Row $r, Seat $n, $kind, Price $price" + (if (id in mine) ". Selected" else if (id in booked) ". Booked" else if (r == 'G' && n > 6) "" else ". Available"), b)?.let(out::add)
        }; y += 65 }; y += 115 }
        return out
    }

    @Test fun readsWhatAppsSayAboutASeat() {
        val b = Box(0, 0, 50, 50)
        assertEquals(Place("G", 5, "GRAND", 300, true, false, b), SeatList.read("Row G, Seat 5, GRAND, Price 300.00. Available", b))
        assertEquals(Place("G", 6, "GRAND", 300, true, false, b), SeatList.read("Row G, Seat 6, GRAND, Price 300.00", b))
        assertEquals(false, SeatList.read("Row R, Seat 1, MAJESTIC, Price 450.00. Booked", b)!!.free)
        assertEquals(true, SeatList.read("Row R, Seat 1, MAJESTIC, Price 450.00. Selected", b)!!.mine)
        assertEquals("A12", SeatList.read("Seat A12, ₹250, available", b)!!.name); assertEquals("7", SeatList.read("Seat 7 sold", b)!!.name)
        for (s in listOf("Select Seats", "How many seats?", "3 Tickets", "Back row", "Seat Layout")) assertNull(s, SeatList.read(s, b))
    }

    @Test fun joinsTheHallFromTwoViews() {
        val a = hall(0); val b = hall(560); assertEquals(560 to 0, SeatList.shift(a, b)); val all = SeatList.join(a, b)
        assertEquals(24 * 8, all.size); val e = all.first { it.name == "F20" }; assertEquals(85 + 19 * 65, e.box.left)
    }

    @Test fun picksWhatWasAskedFor() {
        val all = hall(0, 5000, booked = setOf("F12", "E13", "D3"))
        fun got(n: Int, where: String) = SeatList.pick(all, n, where).joinToString(" ") { it.name }
        assertTrue(got(1, "GRAND middle") in listOf("F13", "E12")); assertEquals("F13 F14", got(2, "row F")); assertEquals("F6 F7", got(2, "F6 F7")); assertEquals("", got(1, "D3"))
        assertTrue(got(2, "cheapest").all { it in "ABC 0123456789" }); assertTrue(got(1, "back").startsWith("R")); assertTrue(got(3, "GRAND front").startsWith("D")); assertTrue(got(1, "classic left").drop(1).toInt() < 6)
        assertEquals("CLASSIC", SeatList.pick(all, 2, "classic, in the middle")[0].kind)
    }

    @Test fun tellsWhatIsFree() {
        val s = SeatList.tell(hall(0, 5000, booked = setOf("R1", "R2", "F12"), mine = setOf("F6")))
        assertTrue(s, "MAJESTIC ₹450 free: R 3-24" in s); assertTrue(s, "F 1-5 7-11 13-24" in s); assertTrue(s, s.endsWith("chosen now: F6"))
    }
}
