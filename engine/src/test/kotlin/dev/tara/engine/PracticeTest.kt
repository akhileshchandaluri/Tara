package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeTest {
    private fun c(w: String, h: String) = Practice.compare(w, h)

    @Test fun seesWhatCameThrough() {
        assertTrue(c("Set an alarm for six thirty tomorrow morning", "set an alarm for 6:30 tomorrow morning.").right.all { it })
        val r = c("Send a message to Karthik saying I’m on my way", "send a message to Carthick saying I'm on my way"); assertEquals(listOf(4), r.right.withIndex().filter { !it.value }.map { it.index }); assertEquals(listOf(Slip("carthick", "Karthik")), r.slips)
        assertTrue(c("Open BookMyShow and scroll down a little", "open book my show and scroll down a little").right.all { it })
        val s = c("Search for masala dosa near Koramangala", "search for mazala doza near Cora Mangalla"); assertEquals(listOf(Slip("mazala doza", "masala dosa"), Slip("cora mangalla", "Koramangala")), s.slips); assertEquals(3, s.right.count { it })
    }

    @Test fun learnsNothingWrong() {
        // Another word altogether, a word that is missing, and one that everybody uses.
        assertEquals(listOf(Slip("karen", "Kiran")), c("Call Kiran on speaker", "call Karen on speaker").slips)
        assertTrue(c("Call Priyanka on speaker", "call the police on speaker").slips.isEmpty()); assertTrue(c("Call Priyanka on speaker", "call on speaker").slips.isEmpty()); assertTrue(c("Turn the brightness down", "turn the brightness town").slips.isEmpty())
        assertEquals(0, c("Open YouTube", "").right.count { it })
    }

    @Test fun readsOwnNames() {
        val l = Practice.lines(listOf("Swiggy", "Instagram", "X"), listOf("Bhavana Rao", "Dr. Mehta", "Kiran")); assertEquals(8, l.size); assertTrue(l[0].contains("Swiggy")); assertTrue(l[1].contains("Bhavana") && !l[1].contains("Rao")); assertTrue(l[5].contains("Kiran"))
        assertEquals(8, Practice.lines(emptyList(), emptyList()).size)
    }
}
