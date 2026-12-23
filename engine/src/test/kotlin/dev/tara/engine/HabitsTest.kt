package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class HabitsTest {
    private val now = Phone.now
    private val dnd = listOf<Act>(Act.Quiet(Switch.ON))
    private fun night(day: Long, minute: Int) = now.toLocalDate().minusDays(day).atTime(22, minute)

    @Test fun noticesTheSameThingAtTheSameTime() {
        val log = listOf(1L to 5, 2L to 12, 3L to 0, 4L to 20, 6L to 8).map { (d, m) -> Deed("dnd on", dnd, night(d, m)) }
        val h = Habits.find(log, now).single() as Habit.AtTime
        assertEquals("22:10", h.time)
        assertEquals(5, h.seen)
        assertEquals(dnd, h.acts)
    }

    @Test fun staysQuietWithoutARealPattern() {
        assertTrue(Habits.find(listOf(1L, 2, 3).map { Deed("dnd on", dnd, night(it, 5)) }, now).isEmpty())
        assertTrue(Habits.find((1L..6).map { Deed("dnd on", dnd, now.minusDays(it).withHour((it * 3).toInt())) }, now).isEmpty())
        assertTrue(Habits.find((1L..6).map { Deed("call amma", listOf(Act.Call("Amma")), night(it, 5)) }, now).isEmpty())
        assertTrue(Habits.find(List(6) { Deed("dnd on", dnd, night(1, it)) }, now).isEmpty())
        assertTrue(Habits.find((30L..40).map { Deed("dnd on", dnd, night(it, 5)) }, now).isEmpty())
    }

    @Test fun knowsWorkdaysFromWeekends() {
        val log = (1L..14).map { now.minusDays(it) }.filter { it.dayOfWeek.value <= 5 }.take(6).map { Deed("dnd off", listOf(Act.Quiet(Switch.OFF)), it.withHour(7).withMinute(1)) }
        assertEquals(Times.WORK, (Habits.find(log, now).single() as Habit.AtTime).days)
    }

    @Test fun doesNotSuggestWhatIsAlreadyAutomatic() {
        val log = (1L..5).map { Deed("dnd on", dnd, night(it, 5)) }
        assertTrue(Habits.find(log, now, listOf(Routine("a", "Night", dnd, Trigger.At("22:00")))).isEmpty())
    }

    @Test fun noticesThingsDoneTogether() {
        val a = listOf<Act>(Act.Open("Spotify", "s")); val b = listOf<Act>(Act.Volume(Level(40)))
        val log = listOf(1L to 9, 3L to 13, 8L to 18).flatMap { (d, h) -> val t: LocalDateTime = now.minusDays(d).withHour(h); listOf(Deed("open spotify", a, t), Deed("volume 40", b, t.plusSeconds(20))) }
        val h = Habits.find(log, now).single() as Habit.Together
        assertEquals(a + b, h.acts)
    }

    @Test fun finishesWhatIsBeingTyped() {
        val s = Suggest(Phone.lexicon, listOf(Deed("Torch on", listOf(Act.Torch(Switch.ON)), now.minusHours(3))))
        assertTrue(s.complete("call pri").first() == "call Priya Sharma")
        assertTrue("${s.complete("open spo")}", s.complete("open spo").first() == "open Spotify")
        assertTrue(s.complete("tor").first() == "Torch on")
        assertTrue("${s.complete("tim")}", s.complete("tim").any { it.startsWith("Timer for") })
        assertTrue("${s.complete("stu")}", s.complete("stu").any { it == "Study Astronomy" })
        assertTrue(s.complete("").isEmpty())
        assertTrue(s.complete("zzzz").isEmpty())
        for (lead in listOf("t", "to", "wh", "p", "se", "add", "remind me", "turn on")) assertTrue(lead, s.complete(lead).size in 1..4)
        // Whatever is offered has to be something Tara can really do.
        for (lead in "abcdefghijklmnopqrstuvwxyz".map { "$it" } + listOf("tu", "ti", "vo", "br", "wi", "bl", "re", "sh", "op", "ca")) for (x in s.complete(lead, 8)) {
            val r = Phone.reader.read(x)
            assertTrue("$x is offered but reads as ${r.acts}", r.local || r.gap != null)
        }
    }

    @Test fun startsWithWhatThisHourUsuallyNeeds() {
        val log = (1L..6).map { Deed("Read my notifications", listOf(Act.Inbox(InboxOp.READ)), now.minusDays(it)) } + (1L..2).map { Deed("Torch on", listOf(Act.Torch(Switch.ON)), now.minusDays(it).withHour(23)) }
        assertEquals("Read my notifications", Suggest(Phone.lexicon, log).likely(now).first())
        for (h in 0..23) {
            val l = Suggest(Phone.lexicon).likely(now.withHour(h))
            assertEquals(4, l.size)
            for (x in l) assertTrue("$x reads as ${Phone.reader.read(x).acts}", Phone.reader.read(x).local)
        }
    }

    @Test fun everyIdeaWorks() {
        for (x in Suggest.IDEAS) { val r = Phone.reader.read(x); assertTrue("$x reads as ${r.acts}", r.local || r.gap != null) }
    }
}
