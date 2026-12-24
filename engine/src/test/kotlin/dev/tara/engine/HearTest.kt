package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class HearTest {
    private val r = java.util.Random(5)
    /** Something with the rhythm of a voice: a buzzing tone with overtones that swells about four times a second. */
    private fun voice(ms: Int, loud: Double) = ShortArray(16 * ms) { i -> val t = i / 16000.0; val swell = .35 + .65 * Math.abs(sin(PI * 4 * t)); ((1..9).sumOf { k -> sin(2 * PI * 140 * k * t) / k } / 2.2 * swell * loud * 32767).toInt().coerceIn(-32768, 32767).toShort() }
    private fun room(ms: Int, loud: Double) = ShortArray(16 * ms) { (r.nextGaussian() * loud * 32767).toInt().coerceIn(-32768, 32767).toShort() }
    private fun mix(a: ShortArray, loud: Double) = ShortArray(a.size) { (a[it] + r.nextGaussian() * loud * 32767).toInt().coerceIn(-32768, 32767).toShort() }

    private fun run(g: SpeechGate, s: ShortArray): List<Pair<Int, SpeechGate.Heard>> = (0 until s.size / g.frame).map { i -> i * 20 to g.hear(s.copyOfRange(i * g.frame, (i + 1) * g.frame)) }.filter { it.second != SpeechGate.Heard.QUIET && it.second != SpeechGate.Heard.GOES_ON }

    @Test fun hearsWhenSomeoneTalksAndWhenTheyStop() {
        for ((loud, hiss) in listOf(.25 to .001, .08 to .002, .03 to .001, .3 to .015, .12 to .01)) {
            val g = SpeechGate(); val e = run(g, room(1500, hiss) + mix(voice(1200, loud), hiss) + room(1500, hiss))
            assertEquals("loud $loud in $hiss: $e", listOf(SpeechGate.Heard.STARTS, SpeechGate.Heard.PAUSES, SpeechGate.Heard.ENDS), e.map { it.second })
            assertTrue("starts at ${e[0].first}", e[0].first in 1500..1720); assertTrue("ends at ${e[2].first}", e[2].first in 3200..3500)
        }
    }

    @Test fun keepsWhatCameJustBefore() {
        val g = SpeechGate(); val s = room(1000, .001) + voice(600, .2)
        var at = -1; for (i in 0 until s.size / g.frame) if (g.hear(s.copyOfRange(i * g.frame, (i + 1) * g.frame)) == SpeechGate.Heard.STARTS) { at = i; break }
        assertTrue(at > 0); assertTrue("${g.before.size}", g.before.size >= 16 * 400)
    }

    @Test fun staysQuietInANoisyRoom() {
        for (hiss in listOf(.0005, .004, .02)) { val g = SpeechGate(); assertTrue("$hiss", run(g, room(6000, hiss)).isEmpty()) }
        // A fan that starts is a new kind of quiet, not someone talking.
        val g = SpeechGate(); val e = run(g, room(2000, .0008) + room(8000, .01)); assertTrue("$e", e.count { it.second == SpeechGate.Heard.STARTS } == 0)
    }

    @Test fun bridgesTheGapsInsideASentence() {
        val g = SpeechGate(); val e = run(g, room(800, .001) + voice(500, .2) + room(350, .001) + voice(700, .2) + room(900, .001))
        assertEquals("$e", 1, e.count { it.second == SpeechGate.Heard.STARTS }); assertEquals(1, e.count { it.second == SpeechGate.Heard.ENDS })
    }

    private fun judge(s: String, at: Overheard.Scene = Overheard.Scene()) = Overheard.judge(s, Phone.reader, null, at)

    @Test fun knowsWhenItIsMeant() {
        assertEquals(Overheard.For.Her("Turn on the torch", true), judge("Hey Tara, turn on the torch"))
        assertEquals(Overheard.For.Her("Order me a pizza", true), judge("tara order me a pizza"))
        assertEquals(Overheard.For.Her("Play chess for me", true), judge("Okay Tara play chess for me"))
        assertEquals("turn on the torch", (judge("turn on the torch, Tara") as Overheard.For.Her).text.lowercase())
        assertEquals("", (judge("Tara?") as Overheard.For.Her).text)
        // Her name is misheard in many ways. It still counts when a request follows.
        for (s in listOf("Terra turn on the torch", "tera open whatsapp", "hey dara set a timer for 5 minutes")) assertTrue(s, judge(s) is Overheard.For.Her)
        for (s in listOf("turn on the torch", "set a timer for ten minutes", "what time is it", "open whatsapp", "stop", "pause", "volume 40", "torch jalao")) assertTrue(s, judge(s) is Overheard.For.Her)
        for (s in listOf("why do leaves change colour in autumn", "order me a pizza with extra cheese", "can you check whether the last train is still running")) assertTrue(s, judge(s) is Overheard.For.Perhaps)
    }

    @Test fun leavesOtherTalkAlone() {
        for (s in listOf("yeah I know", "so then he said to me", "tera naam kya hai bhai", "hmm", "mummy khana ready hai", "I think we should leave around six", "that was a great match yesterday", "open the door", "no no the other one", "thank you so much")) assertEquals(s, Overheard.For.Others, judge(s))
        val film = Overheard.Scene(noisy = true)
        for (s in listOf("I will never forgive you for this", "we have to get out of here", "nobody knows what really happened")) assertEquals(s, Overheard.For.Others, judge(s, film))
        // Something playing must not make her deaf. People ask for things in the middle of a video all the time.
        for (s in listOf("pause", "next song", "volume down", "stop", "tara what time is it", "turn on the torch", "open whatsapp", "scroll down", "what time is it")) assertTrue(s, judge(s, film) is Overheard.For.Her)
        val strict = Overheard.Scene(strict = true)
        assertEquals(Overheard.For.Others, judge("turn on the torch", strict)); assertTrue(judge("tara turn on the torch", strict) is Overheard.For.Her); assertTrue(judge("stop", strict) is Overheard.For.Her)
        // Right after she spoke, short replies are for her too.
        assertTrue(judge("and in Mysuru", Overheard.Scene(talking = true)) is Overheard.For.Perhaps)
    }

    @Test fun understandsYesAndNo() {
        for (s in listOf("yes", "Yeah.", "yes please", "send it", "Okay", "haan", "theek hai", "go ahead", "yes do it", "Tara, yes")) assertEquals(s, true, Overheard.yes(s))
        for (s in listOf("no", "No, don't", "not now", "nahi", "cancel", "don't send it", "leave it", "no thanks")) assertEquals(s, false, Overheard.yes(s))
        for (s in listOf("make it shorter", "what does it say", "yes but change the time", "Rahul Verma", "tomorrow")) assertNull(s, Overheard.yes(s))
    }

    @Test fun understandsWhichOne() {
        val o = listOf("Rahul Sharma", "Rahul Verma", "Rahul from work")
        assertEquals(1, Overheard.choice("the second one", o)); assertEquals(0, Overheard.choice("first", o)); assertEquals(2, Overheard.choice("the last one", o)); assertEquals(2, Overheard.choice("number three", o))
        assertEquals(1, Overheard.choice("Verma", o)); assertEquals(2, Overheard.choice("from work", o)); assertNull(Overheard.choice("rahul", o)); assertNull(Overheard.choice("the blue whale", o))
        // Times are meant as times, whichever way they are said, and still by their place.
        val t = listOf("11:15 AM ", "02:00 PM ", "09:30 PM ")
        for ((s, i) in listOf("the 9 30 one" to 2, "9:30 pm" to 2, "2 pm" to 1, "at 2" to 1, "2 o'clock" to 1, "11 15" to 0, "the 9 one" to 2, "half past 9" to 2, "the night show" to 2, "the morning one" to 0, "the afternoon show please" to 1, "the first one" to 0, "the third one" to 2, "the last show" to 2, "the earliest" to 0)) assertEquals(s, i, Overheard.choice(s, t))
        for (s in listOf("7 pm", "9:30 am", "the evening one", "call mom")) assertNull(s, Overheard.choice(s, t))
    }

    /** Said without her name, in a quiet room. These can't be meant for anyone else. */
    @Test fun takesPlainCommandsWithoutHerName() {
        val missed = listOf("cancel the timer", "stop the timer", "cancel the alarm", "pause the timer", "how much time is left", "wake me at 7", "what time is it", "turn off the torch", "torch off", "silent mode", "mute", "next song", "open whatsapp", "go back", "go home", "scroll down",
            "take a screenshot", "read my notifications", "call mom", "play some music", "how much battery is left", "turn on bluetooth", "set the brightness to half", "remind me at 5 to call home", "add milk to the shopping list", "what's on my calendar today", "what's 18 percent of 2450", "lock the phone",
            "undo that", "summarise this", "play this game", "draw a cat", "show numbers", "weather today").filter { Overheard.judge(it, Phone.reader, null, Overheard.Scene()) !is Overheard.For.Her }
        assertTrue("Not taken: $missed", missed.isEmpty())
    }

    /** With numbers on the screen, a number is all it takes. Otherwise it is just someone counting. */
    @Test fun takesABareNumberOnlyWhileNumbersAreShown() {
        val shown = Overheard.Scene(numbers = true)
        for (s in listOf("tap 4", "four", "Number 4", "press four", "4")) assertEquals(s, Overheard.For.Her("Tap 4", false), judge(s, shown))
        for (s in listOf("tap 4", "four", "4")) assertTrue(s, judge(s) !is Overheard.For.Her)
        assertTrue(judge("yes", shown) !is Overheard.For.Her)
    }
}
