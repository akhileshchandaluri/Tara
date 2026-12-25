package dev.tara.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything on these screenshots is made up. */
class ShoeboxTest {
    private val now = LocalDateTime.of(2026, 12, 25, 16, 0); private val zone = ZoneId.of("Asia/Kolkata")
    private fun shot(id: Long, day: LocalDate, text: String) = Snapped(id, day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), text)
    private val box = listOf(
        shot(1, LocalDate.of(2026, 11, 12), "Student portal\nName: Kiran Dev\nRegistration No: 1GV22CS041\nSemester 5\nDownload hall ticket"),
        shot(2, LocalDate.of(2026, 11, 20), "Lenovo IdeaPad Slim 5\nIntel Core i5, 16 GB RAM, 512 GB SSD\n₹58,990\nAdd to cart\nBuy now"),
        shot(3, LocalDate.of(2026, 12, 2), "Cafe Mango\nNetwork: Mango_Guest\nPassword: sunny-tuesday\nEnjoy your coffee"),
        shot(4, LocalDate.of(2026, 12, 20), "Lemon rice\nIngredients\n2 cups rice\n1 tbsp oil\n1 tsp mustard seeds"),
        shot(5, LocalDate.of(2026, 12, 24), "Music\nNow playing\nRain on the roof"),
        shot(6, LocalDate.of(2026, 10, 3), "Acer Aspire 7\nRyzen 5, 8 GB RAM\n₹47,490\nAdd to cart"))
    private fun find(s: String) = Shoebox.rank(Shoebox.asked(s, now)!!, box, zone).map { it.first.id }

    @Test fun findsThePictureByItsWords() {
        assertEquals(1L, find("find the screenshot with my registration number").first()); assertEquals(3L, find("show me the screenshot with the wifi password").first()); assertEquals(4L, find("where is the screenshot of the lemon rice recipe").first())
        assertEquals("Registration No: 1GV22CS041", Shoebox.piece(Shoebox.asked("find the screenshot with my registration number", now)!!, box[0]))
    }
    /** Nobody reads "laptop" on the picture of a laptop. And there were two, but only one last month. */
    @Test fun knowsWhatBelongsTogetherAndWhen() {
        assertEquals(2L, find("find that screenshot of the laptop I wanted to buy last month").first()); assertEquals(setOf(2L, 6L), find("find the screenshot of a laptop").toSet()); assertEquals(listOf(5L), find("open the screenshot from yesterday"))
        assertTrue(find("find the screenshot of the flight to goa").isEmpty())
    }
    @Test fun leavesOtherWishesAlone() {
        for (s in listOf("take a screenshot", "take a screenshot of this", "send the last screenshot to Mom", "show my photos", "open the gallery", "delete this screenshot", "find my phone", "show me the picture")) assertNull(s, Shoebox.asked(s, now))
        assertEquals(listOf("boarding", "pass"), Shoebox.asked("show me my boarding pass screenshot", now)!!.words); for (s in listOf("show me my last screenshot", "open the latest screenshot", "show my screenshots")) assertNull(s, Shoebox.asked(s, now))
        assertNotNull(Shoebox.asked("find the photo that says no parking", now)); assertEquals(2, Shoebox.asked("open screenshot number 2 with wifi password", now)!!.nth)
    }
}
