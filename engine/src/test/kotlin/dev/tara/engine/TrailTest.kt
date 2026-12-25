package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrailTest {
    private fun page(vararg t: String) = Scene("in.show", t.mapIndexed { i, x -> Node(i, -1, Role.BUTTON, x, box = Box(40, 200 + i * 90, 900, 280 + i * 90), clickable = true) })
    private val film = page("Dune: Part Three", "English, 2h 46m", "Book tickets", "Trailers", "Reviews"); private val kind = page("English 2D", "English 3D", "Hindi 2D")
    private val times = page("AMB Cinemas Kapali: Bengaluru", "10:30 AM", "02:00 PM", "PVR: Orion Mall", "01:20 PM"); private val many = page("How many seats?", "1", "2", "3", "4", "Select Seats")
    private val hall = page(*(1..14).map { "Row A Seat $it available" }.toTypedArray()); private val pages = listOf(film, kind, times, many, hall)

    @Test fun findsThePageThatIsMeant() {
        fun f(s: String) = Trail.find(Trail.asked(s)!!, pages, hall)
        assertEquals(2, f("go back to where we were choosing theatres")); assertEquals(2, f("actually, go back to where we chose the cinema")); assertEquals(2, f("take me back to choosing the show")); assertEquals(1, f("go back to the 3D page")); assertNull(f("go back to choosing the restaurant"))
        assertEquals(4, Trail.find("seats", pages, null))
    }
    @Test fun leavesOtherWaysBackAlone() { for (s in listOf("go back", "go back home", "go to the home screen", "open the seats", "book two tickets", "go to settings", "back")) assertNull(s, Trail.asked(s)) }
}
