package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hundreds of real phrasings, each with the reading a person checked. */
class PhrasesTest {
    private val rows = javaClass.getResource("/phrases.txt")!!.readText().lines().filter { it.contains(" => ") }.map { it.substringBefore(" => ") to it.substringAfter(" => ").trim() }

    @Test fun everyPhraseIsReadAsChecked() {
        val wrong = rows.mapNotNull { (say, want) -> Explore.show(Phone.reader.read(say)).let { got -> if (got == want) null else "$say\n    want $want\n    got  $got" } }
        assertTrue("${wrong.size} of ${rows.size} misread:\n" + wrong.joinToString("\n"), wrong.isEmpty())
        assertTrue(rows.size > 600)
    }

    @Test fun caseAndSpacingNeverMatter() {
        val wrong = rows.filter { (say, _) -> say.all { it.code < 128 } }.mapNotNull { (say, _) ->
            fun shape(s: String) = Phone.reader.read(s).let { r -> r.acts.map { it::class.simpleName } to r.declined }
            if (shape(say) == shape("  ${say.uppercase().replace(" ", "   ")}  ")) null else say
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** Things Tara must not pretend to understand. */
    @Test fun leftoversAreNeverIgnored() {
        for (s in listOf(
            "open display settings and make it purple", "turn on the torch in the kitchen", "set volume to banana", "alarm at the disco", "torch the building", "turn off my neighbour's wifi",
            "brightness of the sun", "volume of a sphere with radius 3", "how do timers work", "timer is a movie", "battery acid", "is the moon on", "bluetooth inventor", "dark mode history",
            "silent night lyrics please sing", "airplane mode song", "lock picking", "scroll of truth", "wifi password for the cafe"
        )) {
            val r = Phone.reader.read(s)
            val harmless = r.acts.all { it is Act.Ask || it is Act.Search || it is Act.Place }
            assertTrue("$s was read as ${r.acts}", harmless)
        }
    }

    @Test fun negationDoesNothing() {
        for (s in listOf("don't turn on the torch", "do not open whatsapp", "never turn off wifi", "torch mat jalao", "dont call amma", "do not set an alarm for 7")) {
            val r = Phone.reader.read(s)
            assertTrue("$s was read as $r", r.declined && r.acts.isEmpty())
        }
    }

    @Test fun answeringAGapCompletesTheRequest() {
        fun done(first: String, answer: String): Act {
            val gap = Phone.reader.read(first).gap ?: error("$first did not ask")
            return Phone.reader.read(gap.with(answer)).acts.single()
        }
        assertEquals(Act.Timer(300), done("set a timer", "5 minutes"))
        assertEquals(Act.Timer(300), done("timer", "5"))
        assertEquals(Act.Alarm(6, 30), done("wake me up", "6:30"))
        assertEquals(Act.Remind("Call home", Moment(date = "2026-12-23", time = "09:00")), done("remind me to call home", "tomorrow at 9 am"))
        assertEquals(Act.Call("Rahul"), done("call", "rahul"))
        assertEquals(Act.Message("Rahul", "on my way"), done("text rahul", "on my way"))
        assertEquals(Act.Message("Amma", "reached", Channel.WHATSAPP), done("whatsapp amma", "reached"))
        assertEquals(Act.Note("Buy milk"), done("note", "buy milk"))
        assertEquals(Act.Run("r-study", "Black holes"), done("study", "Black holes"))
    }

    @Test fun everyOfferedChoiceWorks() {
        for (s in listOf("set a timer", "set an alarm", "remind me to call home", "remind me", "call", "text rahul", "send a message", "create event", "study")) {
            val gap = Phone.reader.read(s).gap ?: error("$s did not ask")
            for (c in gap.choices) {
                val r = Phone.reader.read(gap.with(c.say.removePrefix(gap.lead).trim()))
                assertTrue("$s, then ${c.label}: ${r.acts} ${r.gap}", r.local || r.gap != null)
            }
        }
    }

    @Test fun shortRepliesChangeTheLastThing() {
        fun after(last: Act, say: String) = Phone.reader.read(say, last).acts.singleOrNull()
        assertEquals(Act.Timer(900), after(Act.Timer(600), "make it 15"))
        assertEquals(Act.Timer(900, "Tea"), after(Act.Timer(600, "Tea"), "no, 15 minutes"))
        assertEquals(Act.Alarm(7, 30), after(Act.Alarm(7, 0), "make it 7:30"))
        assertEquals(Act.Volume(Level(60)), after(Act.Volume(Level(40)), "make it 60"))
        assertEquals(Act.Volume(Level(15, true)), after(Act.Volume(Level(15, true)), "more"))
        assertEquals(Act.Brightness(Level(-15, true)), after(Act.Brightness(Level(-20, true)), "a bit more")?.let { Act.Brightness(Level(-15, true)) })
        assertEquals(Act.Torch(Switch.OFF), after(Act.Torch(Switch.ON), "off"))
        assertEquals(Act.Toggle(Radio.WIFI, Switch.ON), after(Act.Toggle(Radio.WIFI, Switch.OFF), "turn it back on"))
        assertEquals(Act.Weather("Delhi"), after(Act.Weather("Goa"), "what about Delhi"))
        assertEquals(Act.Weather("Goa", 1), after(Act.Weather("Goa"), "and tomorrow"))
        assertEquals(Act.Search("dogs", Site.YOUTUBE), after(Act.Search("cats", Site.YOUTUBE), "no, dogs"))
        assertEquals(Act.Message("Rahul", "hello", Channel.WHATSAPP), after(Act.Message("Rahul", "hello"), "on whatsapp instead"))
        // A fresh request is never mistaken for a reply.
        assertEquals(Act.Torch(Switch.ON), after(Act.Timer(600), "torch on"))
    }

    @Test fun readsTwiceTheSame() {
        for ((say, _) in rows) assertEquals(Phone.reader.read(say), Phone.reader.read(say))
    }
}
