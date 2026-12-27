package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlipsTest {
    @Test fun leavesOrdinaryWordsAndNumbersAlone() {
        // "No, fifty" is about this one timer, and not about every fifteen from now on.
        assertNull(Slips.between("set a timer for fifteen minutes", "set a timer for fifty minutes")); assertEquals("set a timer for fifteen minutes", Slips.mend("set a timer for fifteen minutes", listOf(Slip("fifteen", "fifty"))))
        val s = Slips.between("play chest", "play chess")!!; assertEquals("play", s.after); assertEquals("play chest", Slips.mend("play chest", listOf(s)))
        val twice = listOf(s.copy(times = 2)); assertEquals("play chess", Slips.mend("play chest", twice)); assertEquals("tell me a chest", Slips.mend("tell me a chest", twice))
    }

    @Test fun learnsFromASecondTry() {
        assertEquals(Slip("bavana", "Bhavana"), Slips.between("call bavana", "call Bhavana")); assertEquals(Slip("book my shoe", "BookMyShow"), Slips.between("open book my shoe", "open BookMyShow"))
        assertEquals("carthick", Slips.between("tell Carthick I am here", "tell Karthik I am here")!!.heard)
        // A change of mind teaches nothing, and neither do two words that are both real.
        assertNull(Slips.between("open the gallery", "open the camera")); assertNull(Slips.between("turn it on", "turn it off")); assertNull(Slips.between("open chrome", "open chrome")); assertNull(Slips.between("call mom", "what time is it"))
    }

    @Test fun putsRightWhatItHasLearned() {
        val s = listOf(Slip("bavana", "Bhavana"), Slip("book my shoe", "BookMyShow"))
        assertEquals("Call Bhavana now", Slips.mend("Call Bavana now", s)); assertEquals("open BookMyShow and book dune", Slips.mend("open book my shoe and book dune", s)); assertEquals("open my book", Slips.mend("open my book", s))
    }

    @Test fun understandsACorrection() {
        assertEquals("call Bhavana", Slips.told("No, I said Bhavana", "call Bavani")); assertEquals("send a message to Karthik saying hi", Slips.told("i meant Karthik", "send a message to Carthy saying hi")); assertEquals("open Swiggy", Slips.told("no i said open Swiggy", "open sweetie").toString().replaceFirstChar(Char::lowercase))
        assertEquals("call Bhavani", Slips.told("no I meant Bhavani not Bhavana", "call Bhavana")); assertEquals("book dune at AMB Cinemas", Slips.told("not PVR, AMB Cinemas", "book dune at PVR"))
        assertEquals("Call Rohit", Slips.told("No, I said Rohit", "Call Rahal", listOf("Rahal")))
        for (s in listOf("no thanks", "no", "it's raining", "I said hello to him yesterday", "open spotify")) assertNull(s, Slips.told(s, "call Rahul"))
    }

    @Test fun knowsWhatPeopleInIndiaSay() {
        val was = Say.indian; Say.indian = true; val l = Likely(Places.known.associateWith { .35f }); Say.indian = was; assertTrue(Places.known.size > 550)
        for ((a, b) in listOf("book an uber to Cormangalle" to "Koramangala", "order one mazala doza" to "masala dosa", "play Casaria" to "Kesariya", "order panir butter mazala" to "paneer butter masala", "message Prianca" to "Priyanka", "navigate to indaranager" to "Indiranagar", "open book my show" to "BookMyShow")) assertTrue("$a -> ${l.write(a, ::common)}", l.write(a, ::common).endsWith(b))
        for (s in listOf("open the door", "set a timer for ten minutes", "what is the weather like today", "order corn and milk", "the party is at nine", "turn on the light", "play some music", "how much does it cost", "I love you", "book a table for two")) assertEquals(s, l.write(s, ::common))
    }
    @Test fun findsPeopleWithShortNames() {
        val l = Likely(mapOf("Rahul" to .7f, "Rohit Verma" to .7f, "Rohit" to .65f, "Neha" to .7f, "Mahesh" to .7f))
        assertEquals("Call Rahul", l.write("Call Rahal", ::common)); assertEquals("message Rohit hi", l.write("message Roht hi", ::common)); assertEquals("tell Mahesh", l.write("tell mahish", ::common))
        for (s in listOf("open the mail", "the road ahead", "call a taxi", "read the news")) assertEquals(s, l.write(s, ::common))
    }
    private fun common(w: String) = Sense.own!!.common(w)
}
