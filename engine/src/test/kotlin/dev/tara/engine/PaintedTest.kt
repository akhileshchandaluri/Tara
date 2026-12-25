package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaintedTest {
    private fun spots(w: Int, h: Int, vararg at: Box) = FloatArray(w * h) { i -> if (at.any { i % w in it.left until it.right && i / w in it.top until it.bottom }) .9f else .02f }

    @Test fun findsLinesOfWriting() {
        val l = Painting.lines(spots(200, 120, Box(20, 10, 90, 18), Box(20, 40, 160, 48), Box(5, 80, 7, 82)), 200, 120)
        assertEquals(2, l.size); assertTrue("$l", l[0].left in 10..19 && l[0].right in 91..100 && l[0].top in 2..9 && l[0].bottom in 19..26); assertTrue(l[1].top > 30)
    }

    @Test fun readsLetterByLetter() {
        val letters = listOf("D", "u", "n", "e", " "); fun row(k: Int) = FloatArray(6) { if (it == k) .95f else .01f }
        val y = listOf(1, 1, 0, 2, 3, 3, 0, 3, 4).flatMap { row(it).toList() }.toFloatArray(); val (t, sure) = Painting.words(y, 0, 9, 6, letters)
        assertEquals("Dunne", t); assertEquals(.95f, sure, .001f); assertEquals("", Painting.words(row(0), 0, 1, 6, letters).first)
    }

    @Test fun putsWhatItReadOntoThePage() {
        // An app that keeps its page to itself: one big layer without a word, and a bar with two buttons.
        val s = Scene("in.food", listOf(Node(0, -1, Role.OTHER, box = Box(0, 0, 1080, 2400)), Node(1, 0, Role.OTHER, box = Box(0, 100, 1080, 2200)), Node(2, 0, Role.BUTTON, hint = "Back", box = Box(0, 40, 120, 160), clickable = true)))
        assertTrue(s.blank); val lines = listOf(Painted("Masala Dosa", Box(60, 600, 420, 660), .97f), Painted("ADD", Box(860, 640, 980, 700), .99f), Painted("Back", Box(20, 80, 100, 120), .99f), Painted("x#", Box(10, 900, 40, 930), .3f))
        val t = s.with(lines); assertEquals(5, t.nodes.size)
        val n = (t.find("masala dosa") as Found.One).node; assertTrue(n.painted && !n.clickable); assertEquals(n, t.touchable(n)); assertEquals("ADD", t.name((t.find("add") as Found.One).node))
        // A page with words of its own needs no picture.
        val full = Scene("a.b", List(14) { Node(it, if (it == 0) -1 else 0, if (it == 0) Role.OTHER else Role.TEXT, if (it == 0) "" else "Line number $it", box = if (it == 0) Box(0, 0, 1080, 2400) else Box(40, 100 * it, 900, 100 * it + 60)) }); assertFalse(full.blank)
    }

    /** Reading a picture takes a second, so it is only done where Android has nothing to say. */
    @Test fun readsPicturesOnlyWhereItHasTo() {
        fun n(i: Int, r: Role, t: String, y: Int, x: Int = 60, able: Boolean = false) = Node(i, -1, r, t, box = Box(x, y, x + 240, y + 80), clickable = able)
        // Four tabs at the bottom, and nothing about the page above them.
        assertTrue(Scene("in.food", listOf("Home", "Food", "Dineout", "Account").mapIndexed { i, t -> n(i, Role.TAB, t, 2240, 20 + i * 260, true) }).blank)
        // A small page is a page.
        assertTrue(!Scene("in.show", listOf(n(0, Role.TEXT, "Dune: Part Three", 200), n(1, Role.TEXT, "English, 2h 46m", 320), n(2, Role.TEXT, "In cinemas", 900), n(3, Role.BUTTON, "Book tickets", 2100, able = true))).blank)
    }

    @Test fun knowsWhichButtonBelongsToAName() {
        fun row(i: Int, name: String, price: String, y: Int) = listOf(Node(i, 0, Role.TEXT, name, box = Box(60, y, 420, y + 60)), Node(i + 1, 0, Role.TEXT, price, box = Box(60, y + 70, 160, y + 110)), Node(i + 2, 0, Role.BUTTON, "ADD", box = Box(820, y + 20, 1000, y + 110), clickable = true))
        val s = Scene("in.food", listOf(Node(0, -1, Role.OTHER, box = Box(0, 0, 1080, 2400))) + row(1, "Masala Dosa", "₹95", 400) + row(4, "Idli Vada", "₹70", 600) + row(7, "Filter Coffee", "₹40", 800) + Node(10, 0, Role.BUTTON, "View cart", box = Box(60, 2200, 1020, 2320), clickable = true))
        fun b(goal: String, name: String) = Here.button(goal, s, (s.find(name) as Found.One).node)
        assertEquals(3, b("add masala dosa", "Masala Dosa")!!.at); assertEquals(6, b("add idli vada to my cart", "Idli Vada")!!.at); assertEquals(9, b("order filter coffee", "Filter Coffee")!!.at)
        // Nothing to add here: only the name was asked for, or it is the button already.
        assertEquals(null, b("open idli vada", "Idli Vada")); assertEquals(null, b("view cart", "View cart"))
    }

    @Test fun copiesAPageInOrder() {
        val l = listOf(Painted("Rs 95", Box(700, 102, 800, 140), 1f), Painted("Masala Dosa", Box(50, 100, 400, 142), 1f), Painted("Menu", Box(50, 20, 200, 70), 1f), Painted("Coffee", Box(50, 180, 250, 220), 1f))
        assertEquals("Menu\nMasala Dosa Rs 95\nCoffee", Painting.page(l))
        for (s in listOf("copy the text from this picture", "what does this poster say", "extract text from this screenshot", "copy all the text in this photo", "scan this receipt", "what is written here")) assertEquals(s, listOf(Act.Letters), Phone.reader.read(s).acts)
        assertTrue(Phone.reader.read("read this screen").acts.single() is Act.ReadScreen); assertTrue(Phone.reader.read("copy hello").acts.none { it is Act.Letters })
    }

    @Test fun opensWhatIsNamed() {
        val s = Scene("in.food", listOf(Node(0, -1, Role.OTHER, box = Box(0, 0, 1080, 2400)), Node(1, 0, Role.OTHER, box = Box(0, 0, 1080, 2400)))).with(listOf(Painted("What would you like to eat?", Box(50, 200, 800, 250), .99f), Painted("Udupi Garden", Box(80, 400, 400, 450), .99f), Painted("South Indian, Coffee", Box(80, 470, 430, 510), .98f), Painted("24 mins", Box(860, 400, 1000, 440), .99f),
            Painted("Paradise Biryani", Box(80, 680, 460, 730), .99f), Painted("Biryani, Kebabs", Box(80, 750, 380, 790), .98f), Painted("38 mins", Box(860, 680, 1000, 720), .99f)))
        assertEquals("Paradise Biryani", s.name((s.find("paradise biryani") as Found.One).node)); assertEquals("paradise biryani", Here.direct("open paradise biryani", s, true)); assertEquals("udupi garden", Here.direct("open udupi garden", s, true))
    }
}
