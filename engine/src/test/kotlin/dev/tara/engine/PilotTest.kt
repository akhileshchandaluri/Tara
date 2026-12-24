package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The steps she takes in apps without asking anyone, on pages like those of the big ticket and food apps. */
class PilotTest {
    private val now = Phone.now // a Tuesday, 22 December 2026, 2:30 pm

    /** A page from rows of "role|text|left,top,right,bottom", with * for chosen and = for a slider's place. */
    private fun page(vararg rows: String, app: String = "com.tickets", scrolls: Boolean = true): Scene {
        val nodes = arrayListOf(Node(0, -1, Role.LIST, box = Box(0, 0, 1080, 2400), scrollable = scrolls))
        for (r in rows) { val (role, text, box) = r.split('|'); val b = box.split(',').map { it.toInt() }; val kind = Role.valueOf(role.trimEnd('*').uppercase()); val slide = text.startsWith("=")
            nodes += Node(nodes.size, 0, kind, if (slide || text.startsWith("~")) "" else text, if (text.startsWith("~")) text.drop(1) else "", "", Box(b[0], b[1], b[2], b[3]), clickable = kind in setOf(Role.BUTTON, Role.TAB, Role.ITEM, Role.OPTION), editable = kind == Role.FIELD, selected = role.endsWith("*"), value = if (slide) (text.drop(1).toInt() - 1) / 9f else null, steps = if (slide) 10 else 0) }
        return Scene(app, nodes)
    }
    private fun pilot(goal: String, app: String = "BookMyShow") = Pilot(goal, app, now)
    private fun Pilot.taps(s: Scene): String? = next(s).let { m -> when (val w = m?.wish) { is Wish.Tap -> s.name(s.nodes[w.at!!]).replace('\n', ' '); is Wish.Type -> "type ${w.text}"; is Wish.Slide -> "slide ${w.to}"; is Wish.Seats -> "seats ${w.n}"; is Wish.Find -> "find ${w.label}"; is Wish.Done -> "done: ${w.text}"; null -> null; else -> w.toString() } }

    @Test fun takesApartWhatIsWanted() {
        fun w(s: String, app: String = "BookMyShow") = Wants.of(s, app, now)
        w("book 2 tickets for dune at amb kapali 2 pm show").let { assertEquals("dune", it.thing); assertEquals("amb kapali", it.place); assertEquals(LocalTime.of(14, 0), it.time); assertEquals(2, it.count) }
        w("book me a dune ticket at amb cinemas kapali if there is a show at 2pm").let { assertEquals("dune", it.thing); assertEquals("amb cinemas kapali", it.place); assertEquals(LocalTime.of(14, 0), it.time); assertEquals(1, it.count) }
        w("get three tickets for pushpa tomorrow evening in telugu").let { assertEquals("pushpa", it.thing); assertEquals(LocalDate.of(2026, 12, 23), it.date); assertNotNull(it.part); assertEquals(3, it.count); assertEquals(listOf("telugu"), it.extras) }
        w("dune in imax at prasads on saturday 6:45 pm two seats").let { assertEquals("dune", it.thing); assertEquals("prasads", it.place); assertEquals(LocalTime.of(18, 45), it.time); assertEquals(LocalDate.of(2026, 12, 26), it.date); assertEquals(2, it.count); assertEquals(listOf("imax"), it.extras) }
        w("order a paneer roll", "Swiggy").let { assertEquals("paneer roll", it.thing); assertNull(it.place) }
        w("swiggy se masala dosa mangwa do", "Swiggy").let { assertEquals("masala dosa", it.thing) }
        w("order 2 masala dosas", "Swiggy").let { assertEquals("masala dosas", it.thing); assertEquals(2, it.count) }
        for (s in listOf("book the cheapest ticket for dune", "order a pizza under 300 rupees", "book the nearest theatre for dune", "order something good")) assertTrue(s, w(s).judged)
    }

    private val home = page("text|It All Starts Here|40,80,700,140", "button|Hyderabad|40,150,300,200", "field|~Search for movies and events|40,220,1000,300", "item|The Lighthouse Keeper|40,400,520,900", "item|Dune: Part Three|560,400,1040,900", "item|Kite Season|40,950,520,1450", "tab|Home|0,2250,360,2400", "tab|Buzz|360,2250,720,2400", "tab|Profile|720,2250,1080,2400")
    private val film = page("button|~Back|0,60,120,180", "text|Dune: Part Three|140,80,900,160", "text|2h 46m, UA13+, Sci-fi|40,900,900,960", "text|A family and a desert.|40,1000,1000,1100", "button|Book tickets|40,2200,1040,2330")
    private val times = page("button|~Back|0,60,120,180", "text|Dune: Part Three|140,80,900,160", "button*|Tue\n22\nDec|20,200,200,360", "button|Wed\n23\nDec|210,200,390,360", "button|Thu\n24\nDec|400,200,580,360", "button|Fri\n25\nDec|590,200,770,360",
        "text|Prasads Multiplex: Hyderabad|40,420,900,480", "text|Cancellation available|40,490,600,530", "button|10:30 AM|40,560,300,660", "button|02:00 PM|320,560,580,660",
        "text|AMB Cinemas: Kompally|40,720,900,780", "text|M-Ticket|40,790,300,830", "button|11:15 AM|40,860,300,960", "button|02:00 PM|320,860,580,960", "button|09:30 PM|600,860,860,960")

    @Test fun aWholeBookingWithoutAskingAnyone() {
        val p = pilot("book 2 tickets for dune at amb cinemas kompally 2 pm show"); assertTrue(p.able)
        assertEquals("Dune: Part Three", p.taps(home)); p.came(true)
        assertEquals("Book tickets", p.taps(film)); p.came(true)
        val at = p.next(times)!!.wish as Wish.Tap; assertEquals("the show at AMB, and not the one at Prasads", 860, times.nodes[at.at!!].box.top); p.came(true)
        val many = page("text|How many seats?|40,1200,700,1260", *(1..10).map { "button|$it|${it * 95},1300,${it * 95 + 80},1380" }.toTypedArray(), "button|Select seats|40,2200,1040,2330")
        assertEquals("2", p.taps(many)); p.came(true)
        assertEquals("Select seats", p.taps(many)); p.came(true)
        val hall = page(*(0 until 40).map { i -> "button|~Seat ${"ABCD"[i / 10]}${i % 10 + 1}, available, ₹300|${i % 10 * 100},${400 + i / 10 * 100},${i % 10 * 100 + 80},${480 + i / 10 * 100}" }.toTypedArray(), scrolls = false)
        assertEquals("seats 2", p.taps(hall)); p.came(true); p.seated("C5, C6")
        val pay = page("text|Dune: Part Three|40,80,900,160", "text|C5, C6|40,200,400,260", "button|Pay ₹600|40,2200,1040,2330")
        val end = p.taps(pay)!!; assertTrue(end, end.startsWith("done: 2 tickets for Dune: Part Three at AMB Cinemas: Kompally") && "02:00 PM" in end && "C5, C6" in end && "Pay ₹600" in end)
    }

    @Test fun theDayComesBeforeTheTime() {
        val p = pilot("book 2 tickets for dune tomorrow at amb 9:30 pm"); p.taps(home); p.came(true); p.taps(film); p.came(true)
        assertEquals("Wed 23 Dec", p.taps(times)); p.came(true)
        assertEquals("09:30 PM", p.taps(times))
        val today = pilot("book 2 tickets for dune today at amb 9:30 pm"); today.taps(home); today.came(true); today.taps(film); today.came(true); assertEquals("chosen already", "09:30 PM", today.taps(times))
    }

    @Test fun whatIsntPlainIsLeftToSomebodyWhoThinks() {
        val p = pilot("book 2 tickets for dune at amb 5 pm"); p.taps(home); p.came(true); p.taps(film); p.came(true)
        // There is no show at five. She doesn't guess, and asks which of the three it is to be.
        val five = p.next(times)!!.wish as Wish.Choose; assertTrue(five.ask, "No 5:00 pm show at AMB" in five.ask); assertEquals(listOf("11:15 AM", "02:00 PM", "09:30 PM"), five.of.map { it.second })
        val q = pilot("book 2 tickets for dune at asian 2 pm"); q.taps(home); q.came(true); q.taps(film); q.came(true); assertEquals("find asian", q.taps(times)); q.came(false)
        val other = q.next(times)!!.wish as Wish.Choose; assertTrue(other.ask, "Asian isn’t here" in other.ask)
        val none = pilot("book 2 tickets for dune at amb"); none.taps(home); none.came(true); none.taps(film); none.came(true); assertTrue("no time was named", "Which show" in (none.next(times)!!.wish as Wish.Choose).ask)
        assertNull("which of the two?", pilot("book 2 tickets for dune").taps(page("item|Dune: Part Two|40,400,520,900", "item|Dune: Part Three|560,400,1040,900")))
        assertTrue(!pilot("book the cheapest ticket for dune").able); assertTrue(!pilot("like the first post").able)
    }

    @Test fun languageAndFormat() {
        val s = page("text|Dune: Part Three|40,80,900,160", "text|Select language and format|40,300,900,360", "text|ENGLISH|40,400,400,450", "button|2D|40,470,300,560", "button|IMAX 2D|320,470,580,560", "text|HINDI|40,600,400,650", "button|2D|40,670,300,760")
        val p = pilot("book 2 tickets for dune in hindi 2d"); p.taps(home); p.came(true); val at = p.next(s)!!.wish as Wish.Tap; assertEquals("2D under Hindi", 670, s.nodes[at.at!!].box.top)
        val q = pilot("book 2 tickets for dune in imax"); q.taps(home); q.came(true); assertEquals("IMAX 2D", q.taps(s))
        val r = pilot("book 2 tickets for dune"); r.taps(home); r.came(true); val any = r.next(s)!!.wish as Wish.Tap; assertEquals("the plain one that stands first", Box(40, 470, 300, 560), s.nodes[any.at!!].box)
    }

    @Test fun aHallThatIsOnlyAPicture() {
        val p = pilot("book 2 tickets for dune at amb kompally 2 pm"); p.taps(home); p.came(true); p.taps(film); p.came(true); p.taps(times); p.came(true)
        p.taps(page("text|How many seats?|40,1200,700,1260", *(1..6).map { "button|$it|${it * 95},1300,${it * 95 + 80},1380" }.toTypedArray())); p.came(true)
        assertEquals("seats 2", p.taps(page("text|AMB Cinemas: Kompally, 02:00 PM|40,115,1000,194", scrolls = false)))
        assertNull("an empty page before anything was chosen is only slow", pilot("book 2 tickets for dune").taps(page("text|Dune: Part Three|40,115,1000,194", scrolls = false)))
    }

    @Test fun neverPays() {
        val p = pilot("order a paneer roll", "Swiggy"); val shop = page("field|~Search for dishes|40,200,1000,280", "text|Masala Dosa|40,400,600,460", "button|ADD|820,400,1040,480", "text|Paneer Roll|40,600,600,660", "text|₹180|40,670,200,710", "button|ADD|820,600,1040,680", app = "in.food")
        val at = p.next(shop)!!.wish as Wish.Tap; assertEquals("the one beside the roll", 600, shop.nodes[at.at!!].box.top); p.came(true)
        assertEquals("View cart (1)", p.taps(page("text|Paneer Roll|40,600,600,660", "button|View cart (1)|40,2200,1040,2330", app = "in.food"))); p.came(true)
        val till = page("text|Your cart|40,80,600,160", "text|Paneer Roll x 1|40,300,600,360", "button|Proceed to pay|40,2200,1040,2330", app = "in.food")
        assertTrue(p.taps(till)!!.startsWith("done: ")); for (s in listOf("Pay now", "Place order", "Buy now", "Book now")) { val q = pilot("order a paneer roll", "Swiggy"); val m = q.next(page("text|Paneer Roll|40,300,600,360", "button|$s|40,2200,1040,2330", app = "in.food")); assertTrue(s, m == null || m.wish !is Wish.Tap) }
    }

    @Test fun aStepThatLedNowhereIsntRepeated() { val p = pilot("book 2 tickets for dune"); assertNotNull(p.taps(home)); p.came(false); assertNull(p.taps(home)) }

    @Test fun looksForWhatIsntThere() {
        val p = pilot("order a paneer roll", "Swiggy"); val front = page("field|~Search for food|40,200,1000,280", "item|Offers for you|40,400,1040,700", app = "in.food"); assertEquals("type paneer roll", p.taps(front))
        val q = pilot("order a paneer roll", "Swiggy"); assertEquals("Search", q.taps(page("button|~Search|900,60,1040,160", "item|Offers for you|40,400,1040,700", app = "in.food")))
    }
    @Test fun aSliderForHowMany() { val p = pilot("book 3 tickets for dune"); p.taps(home); p.came(true); val s = page("text|Dune: Part Three|40,80,900,160", "slider|=2|40,1300,1040,1400", "button|Select Seats|40,2200,1040,2330"); assertEquals("slide 3", p.taps(s)); p.came(true); assertEquals("Select Seats", p.taps(s)) }

    /** What is said in the middle of a booking changes it, and nothing of what was said before is forgotten. */
    @Test fun aChangeKeepsTheRest() {
        val now = java.time.LocalDateTime.of(2026, 12, 24, 10, 0); val first = Wants.of("book two tickets for dune at amb for the 2 pm show", "Show Time", now)
        fun then(said: String) = Wants.change(said, "Show Time", now, first)
        val three = then("book three tickets instead")!!
        assertEquals("dune", three.thing); assertEquals(3, three.count); assertEquals(first.time, three.time); assertEquals(first.place, three.place)
        assertEquals(4, then("actually make it four tickets")!!.count); assertEquals("dune", then("no, four tickets")!!.thing)
        val later = then("make it the 7 pm show")!!
        assertEquals("dune", later.thing); assertEquals(java.time.LocalTime.of(19, 0), later.time); assertEquals(2, later.count)
        assertTrue("a change alone is enough to go on with", Pilot("make it the 7 pm show", "Show Time", now, later).able)
        // Another film, with the same cinema, time and number.
        val other = then("actually make it interstellar")!!; assertEquals("interstellar", other.thing); assertEquals(2, other.count); assertEquals(first.place, other.place); assertEquals(first.time, other.time)
        for (s in listOf("book one ticket for interstellar", "what's the weather", "like this post", "go back", "book the cheapest one instead")) assertNull(s, then(s))
        for (s in listOf("the 9 30 show", "9:30 instead", "make it the 930 show", "actually the 9 30 pm show")) assertTrue(s, then(s)!!.time.let { it == java.time.LocalTime.of(9, 30) || it == java.time.LocalTime.of(21, 30) })
        // The hall is set to two, and three are wanted: that number comes first.
        val hall = page("button|2 Tickets|40,60,1000,160", *(1..14).map { "button|~Row F, Seat $it, Price 300|${40 + it * 60},400,${95 + it * 60},455" }.toTypedArray())
        val went = Pilot("book two tickets for dune at amb for the 2 pm show", "Show Time", now); went.taps(home); went.came(true); went.taps(film); went.came(true); went.taps(times); went.came(true)
        val ask = page("text|AMB Cinemas: Kompally, 02:00 PM|40,60,900,120", "text|How many seats?|40,200,900,260", *(1..10).map { "button${if (it == 3) "*" else ""}|$it|${it * 90},300,${it * 90 + 70},370" }.toTypedArray(), "button|Select Seats|40,2200,1040,2330")
        assertEquals("the film was settled long ago", "Select Seats", Pilot("", "Show Time", now, three, went).taps(ask))
        assertEquals("2 Tickets", Pilot("", "Show Time", now, three).taps(hall)); assertEquals("seats 2", Pilot("", "Show Time", now, first).taps(hall))
        // Half past nine, without saying which: there is only one in the evening.
        val p = Pilot("", "Show Time", now, then("the 9 30 show")); p.taps(home); p.came(true); p.taps(film); p.came(true); assertEquals("09:30 PM", p.taps(times))
    }

    /** Several things in one order: each as often as it was asked for, and nothing else. */
    @Test fun aWholeShoppingList() {
        fun list(s: String) = Wants.of(s, "Snack Shop", now).basket.joinToString { "${it.n} ${it.name}" }
        assertEquals("2 paneer rolls, 1 cold coffee", list("order two paneer rolls and one cold coffee")); assertEquals("2 paneer rolls, 1 samosa, 3 idli vada", list("in snack shop get me 2 paneer rolls, a samosa and 3 plates of idli vada please"))
        assertEquals("3 masala dosas", list("order 3 masala dosas")); assertEquals("2 filter coffee, 1 gulab jamun", list("do filter coffee aur ek gulab jamun mangwa do").replace("1 filter", "2 filter"))
        for (s in listOf("order a paneer roll", "order a pizza under 300 rupees and a coke", "book two tickets for dune and interstellar", "order a burger and pay with cash", "order the cheapest pizza and a coke", "get a cab and open the door", "order biryani from paradise and a coke")) assertEquals(s, "", list(s))
        fun shop(vararg more: String) = page("text|Snack Shop|40,60,600,120", "field|~Search snacks|40,150,1040,230", *listOf("Paneer roll ₹180", "Masala dosa ₹90", "Cold coffee ₹110", "Filter coffee ₹35").flatMapIndexed { i, n -> listOf("text|$n|40,${300 + i * 140},700,${360 + i * 140}", "button|Add|800,${290 + i * 140},1000,${370 + i * 140}") }.toTypedArray(), *more)
        val p = pilot("order two paneer rolls and one cold coffee", "Snack Shop"); assertTrue(p.able)
        fun add(s: Scene, row: Int) { val w = p.next(s)!!.wish as Wish.Tap; assertEquals(290 + row * 140, s.nodes[w.at!!].box.top); p.came(true) }
        add(shop(), 0); add(shop("button|View cart (1)|40,2200,1040,2300"), 0); add(shop("button|View cart (2)|40,2200,1040,2300"), 2)
        assertEquals("View cart (3)", p.taps(shop("button|View cart (3)|40,2200,1040,2300"))); p.came(true)
        assertEquals("Continue", p.taps(page("text|Your cart|40,60,600,120", "text|Paneer roll x2|40,200,700,260", "text|Cold coffee x1|40,300,700,360", "button|Continue|40,2200,1040,2300"))); p.came(true)
        val end = p.taps(page("text|Checkout|40,60,600,120", "text|To pay ₹470|40,300,700,360", "button|Pay ₹470|40,2200,1040,2300"))!!; assertTrue(end, "2 × Paneer roll" in end && "1 × Cold coffee" in end && "Pay ₹470" in end)
        // After the first one, many apps turn "Add" into a minus and a plus.
        val q = pilot("order 2 masala dosas", "Snack Shop"); val s = shop(); q.next(s); q.came(true)
        val steps = page("text|Snack Shop|40,60,600,120", "text|Masala dosa ₹90|40,440,700,500", "button|-|760,430,820,510", "text|1|840,430,900,510", "button|+|920,430,1000,510", "text|Paneer roll ₹180|40,300,700,360", "button|Add|800,290,1000,370"); assertEquals("+", q.taps(steps))
    }
}
