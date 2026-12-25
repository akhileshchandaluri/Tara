package dev.tara.engine

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsuallyTest {
    private val now = LocalDateTime.of(2026, 12, 25, 8, 30)
    private fun did(t: String, days: Long, hour: Int) = Deed(t, listOf(Act.Job(t, "Swiggy", "in.swiggy")), now.minusDays(days).withHour(hour))
    private val log = listOf(did("order masala dosa from Udupi Garden on Swiggy", 2, 8), did("order masala dosa from Udupi Garden on Swiggy", 5, 9), did("order chicken biryani from Paradise", 1, 20), did("order chicken biryani from Paradise", 3, 21), did("order chicken biryani from Paradise", 6, 20), did("book a cab to the office", 1, 9), did("book two tickets for Dune", 9, 18))

    @Test fun ordersWhatTheyAlwaysHave() {
        fun f(s: String, at: LocalDateTime = now) = Usually.find(s, log, at)
        assertEquals("order masala dosa from Udupi Garden on Swiggy", f("order my usual breakfast")); assertEquals("order chicken biryani from Paradise", f("order my usual dinner")); assertEquals("order masala dosa from Udupi Garden on Swiggy", f("order the usual"))
        assertEquals("order chicken biryani from Paradise", f("order my usual", now.withHour(20))); assertEquals("book a cab to the office", f("book my usual cab")); assertNull(Usually.find("order my usual breakfast", emptyList(), now)); assertNull(f("order my usual pizza"))
        for (s in listOf("order my usual breakfast", "get me the usual", "book my usual cab", "order the same as always")) assertTrue(s, Usually.asked(s)); for (s in listOf("open my favourite app", "what's my usual breakfast", "order a pizza", "play my favourite songs")) assertTrue(s, !Usually.asked(s))
    }
    @Test fun canBeTold() { assertEquals("my usual breakfast" to "masala dosa from Udupi Garden on Swiggy", Usually.told("My usual breakfast is masala dosa from Udupi Garden on Swiggy.")); assertNull(Usually.told("my usual bus is late")); assertNull(Usually.told("order my usual breakfast")) }

    private fun tap(l: String) = Act.Touch(SkillStep(Does.TAP, "in.college", l, Mark(text = l))); private fun type(t: String) = Act.Touch(SkillStep(Does.TYPE, "in.college", "Search", text = t))
    /** Shown once for physics, it works for every subject. */
    @Test fun findsTheBlankInWhatItWasShown() {
        val r = Routine.taught(Routine("r1", "Check the attendance of Physics", listOf(tap("Attendance"), tap("Physics")))); assertEquals("Check the attendance of {item}", r.say); assertEquals("Physics", r.sample); assertTrue(r.takesItem)
        assertEquals("Chemistry", (r.with("Chemistry")!![1] as Act.Touch).step.label); assertEquals("Attendance", (r.with("Chemistry")!![0] as Act.Touch).step.label)
        val o = Routine.taught(Routine("r2", "Order a pizza from Dominos", listOf(type("pizza"), tap("Margherita pizza")))); assertEquals("Order a {item} from Dominos", o.say); assertEquals("burger", (o.with("burger")!![0] as Act.Touch).step.text)
        val n = Routine.taught(Routine("r3", "Check my attendance", listOf(tap("Attendance")))); assertNull(n.say); assertTrue(!n.takesItem)
        val reader = Reader(Lexicon(Phone.lexicon.apps, Phone.lexicon.people, listOf(r, o)), { now })
        fun run(s: String) = reader.read(s).acts.single() as Act.Run
        assertEquals("Computer Networks", run("check the attendance of Computer Networks").item); assertEquals("r1", run("check the attendance of physics").routine); assertEquals("physics", run("check the attendance of physics").item); assertEquals("burger", run("order a burger from dominos").item)
    }
    @Test fun understandsWhatWasMeant() {
        fun m(a: String, b: String) = Slips.meant(a, b) { Phone.reader.read(it).let { r -> r.known && r.gap == null && r.acts.none { x -> x is Act.Search } } }
        assertEquals("Open the college portal", m("no, I meant the college portal", "open my attendance")); assertEquals("Turn on the torch", m("no I meant turn on the torch", "turn on the light")); assertNull(m("I want a pizza", "open my attendance")); assertNull(m("open the calculator", "open my attendance"))
    }
}
