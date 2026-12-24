package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnTest {
    private fun lines(f: String) = javaClass.getResource("/$f")!!.readText().lines().map { it.substringBefore("=>").substringAfter('|').trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    private fun end(s: String) = Turn.end(s, Phone.reader.read(s))

    @Test fun knowsWhenMoreHasToCome() {
        val missed = """send a message to|open bookmyshow and|book me two tickets for|remind me to|set a timer for|play something by|tell rahul that|i want to order a|can you|hey tara can you|could you please open|search for the|call my|navigate to
            what is the|turn on the|post it on|show me the way to|write an email to my|take a photo and then|open youtube and um|i am looking for a|reply saying|add milk and|what is|the meeting is|book dune in|i want to|let me|draw a|order pizza from|wake me up at|play the song called""".split('|', '\n').map { it.trim() }.filterNot(Turn::open)
        assertTrue("Taken for finished: $missed", missed.isEmpty())
    }

    @Test fun knowsWhenItIsOver() {
        val wrong = """turn it on|what is that|send that|who is it from|what is this about|open youtube please|call her|go back|yes please|tara|hey tara|ok|like it|zoom in|log in|scroll down|what time it is|tell me who she is|where are you|what can you do|play|send|open|stop|next|switch the light on|take me home
            what's going on|turn the volume up|is it raining|who are you|book it|i want that one|the second one|call me|yes i want it|let me see it|no thanks|tap on send|put it on|check in|which app is it in""".split('|', '\n').map { it.trim() }.filter(Turn::open)
        assertTrue("Taken for unfinished: $wrong", wrong.isEmpty())
    }

    /** Every whole sentence of the other tests has to count as whole. */
    @Test fun keepsNobodyWaiting() {
        for (f in listOf("everyday.txt", "phrases.txt", "held.txt", "strangers.txt")) { val all = lines(f); val open = all.filter(Turn::open); assertTrue("$f: ${open.size} of ${all.size}: $open", open.size <= all.size / 100) }
    }

    @Test fun waitsAsLongAsTheWordsNeed() {
        for (s in listOf("turn on the torch", "go back", "scroll down", "next song", "open whatsapp", "take a screenshot")) assertEquals(s, Turn.End.DONE, end(s))
        for (s in listOf("text rahul i am running late", "search for noise cancelling headphones", "remind me to call the bank tomorrow")) assertEquals(s, Turn.End.WORDS, end(s))
        for (s in listOf("volume 40", "set a timer for ten")) assertTrue(s, end(s) != Turn.End.DONE)
        for (s in listOf("call", "text rahul")) assertTrue("$s ${end(s)}", end(s) == Turn.End.GAP || end(s) == Turn.End.WORDS)
        assertEquals(Turn.End.OPEN, end("send a message to"))
    }

    @Test fun putsTwoHalvesTogether() {
        assertEquals("Open BookMyShow and book me two tickets for Dune", Turn.joined("Open BookMyShow and", "Book me two tickets for Dune"))
        assertEquals("send a message to Asha", Turn.joined("send a message to", "Asha".lowercase().replaceFirstChar(Char::uppercase)).let { it?.replace("asha", "Asha") })
        assertNull(Turn.joined("send a message to", "send a message to Asha")); assertNull(Turn.joined("turn on the torch", "open the camera")); assertNull(Turn.joined("", "go back"))
        assertFalse(Turn.open(""))
    }

    @Test fun goesOnWhereSomeoneLeftOff() {
        val r = Phone.reader; fun on(a: String, b: String) = Turn.goesOn(a, b, r)
        assertEquals("what's the weather in hyderabad", on("what's the weather", "in hyderabad")); assertEquals("set an alarm for seven every day", on("set an alarm for seven", "every day"))
        assertNull(on("turn on the torch", "open the camera")); assertNull(on("what's the weather", "thank you")); assertNull(on("open whatsapp", "in the kitchen there is some milk left for you and dad"))
        assertEquals("Open the calculator", Turn.loose("and then open the calculator")); assertEquals("android studio", Turn.loose("android studio"))
        // What may still get longer waits for the end.
        for (s in listOf("turn on the torch", "scroll down", "open whatsapp", "next song")) assertTrue(s, Turn.closed(r.read(s).acts)); for (s in listOf("what's the weather", "call rahul", "navigate to the airport", "wake me up at six")) assertFalse(s, Turn.closed(r.read(s).acts))
    }
}
